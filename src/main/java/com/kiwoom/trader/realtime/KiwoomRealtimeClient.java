package com.kiwoom.trader.realtime;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomTokenProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * 실시간 체결을 받는다. 연결이 끊기면 다시 접속해 같은 종목을 다시 등록한다.
 * 상태는 모두 executor 스레드 하나에서만 읽고 바꾼다.
 */
public class KiwoomRealtimeClient implements AutoCloseable {

	/** 세션 하나에 등록할 수 있는 종목 수 */
	public static final int MAX_STOCKS = 200;

	private static final int STOCKS_PER_REQUEST = 100;
	private static final Logger log = LoggerFactory.getLogger(KiwoomRealtimeClient.class);

	record Timing(Duration firstBackoff, Duration maxBackoff, Duration heartbeat, Duration idleTimeout) {
	}

	private final URI uri;
	private final KiwoomTokenProvider tokenProvider;
	private final RealtimeMessages messages;
	private final RealtimeListener listener;
	private final Timing timing;
	private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
		Thread thread = new Thread(task, "kiwoom-realtime");
		thread.setDaemon(true);
		return thread;
	});

	private Set<String> stocks = Set.of();
	private boolean started;
	/** 연결을 새로 만들 때마다 늘어난다. 이전 연결에서 늦게 온 신호를 구분한다. */
	private int connectionId;
	private WebSocket socket;
	private CompletableFuture<?> lastSend = CompletableFuture.completedFuture(null);
	private String token;
	private boolean loggedIn;
	private long loggedInAt;
	private long lastReceivedAt;
	private Duration backoff;

	KiwoomRealtimeClient(URI uri, KiwoomTokenProvider tokenProvider, RealtimeMessages messages,
			RealtimeListener listener, Timing timing) {
		this.uri = uri;
		this.tokenProvider = tokenProvider;
		this.messages = messages;
		this.listener = listener;
		this.timing = timing;
		this.backoff = timing.firstBackoff();
	}

	/** 체결을 받을 종목을 통째로 바꾼다. 처음 종목을 넣을 때 접속한다. */
	public void setStocks(Collection<String> stockCodes) {
		Set<String> wanted = Set.copyOf(stockCodes);
		if (wanted.size() > MAX_STOCKS) {
			throw new IllegalArgumentException("실시간 종목은 " + MAX_STOCKS + "개까지 등록할 수 있습니다: " + wanted.size());
		}
		run(() -> changeStocks(wanted));
	}

	@Override
	public void close() {
		run(() -> {
			connectionId++;
			if (socket != null) {
				socket.abort();
			}
			executor.shutdownNow();
		});
	}

	private void changeStocks(Set<String> wanted) {
		Set<String> added = new HashSet<>(wanted);
		added.removeAll(stocks);
		Set<String> removed = new HashSet<>(stocks);
		removed.removeAll(wanted);
		stocks = wanted;
		Set<String> changed = new HashSet<>(added);
		changed.addAll(removed);
		if (!changed.isEmpty()) {
			listener.onInterrupted(changed);
		}
		if (!started && !wanted.isEmpty()) {
			started = true;
			executor.scheduleWithFixedDelay(() -> run(this::checkAlive), timing.heartbeat().toMillis(),
					timing.heartbeat().toMillis(), TimeUnit.MILLISECONDS);
			connect();
		}
		else if (loggedIn) {
			// 200개 한도를 넘지 않도록 해지를 먼저 보낸다
			if (!removed.isEmpty()) {
				send(messages.remove(removed));
			}
			register(added);
		}
	}

	private void connect() {
		int id = ++connectionId;
		lastReceivedAt = System.nanoTime();
		try {
			token = tokenProvider.getToken();
		}
		catch (KiwoomApiException e) {
			reconnectLater(id, e.getMessage());
			return;
		}
		catch (RuntimeException e) {
			log.error("토큰을 받는 중 예상하지 못한 오류가 났습니다", e);
			reconnectLater(id, "토큰을 받지 못했습니다");
			return;
		}
		httpClient.newWebSocketBuilder()
			.connectTimeout(Duration.ofSeconds(5))
			.buildAsync(uri, new SocketListener(id))
			.whenComplete((opened, error) -> run(() -> {
				if (error != null) {
					reconnectLater(id, "접속하지 못했습니다");
				}
				else if (id != connectionId) {
					opened.abort();
				}
				else {
					socket = opened;
					lastSend = CompletableFuture.completedFuture(null);
					send(messages.login(token));
				}
			}));
	}

	private void handle(int id, String text) {
		if (id != connectionId) {
			return;
		}
		lastReceivedAt = System.nanoTime();
		JsonNode message;
		try {
			message = messages.parse(text);
		}
		catch (JacksonException e) {
			log.warn("JSON 이 아닌 실시간 메시지를 건너뜁니다");
			return;
		}
		switch (message.path("trnm").asString("")) {
			// 받은 그대로 돌려보내야 연결이 유지된다
			case "PING" -> send(text);
			case "LOGIN" -> onLogin(id, message);
			case "REG", "REMOVE" -> onRegistered(message);
			case "REAL" -> messages.trades(message).stream()
				.filter(tick -> stocks.contains(tick.stockCode()))
				.forEach(listener::onTrade);
			default -> log.debug("처리하지 않는 실시간 메시지입니다");
		}
	}

	private void onLogin(int id, JsonNode message) {
		if (failed(message)) {
			tokenProvider.invalidate(token);
			reconnectLater(id, "로그인 실패: " + message.path("return_msg").asString(""));
			return;
		}
		loggedIn = true;
		loggedInAt = System.nanoTime();
		register(stocks);
	}

	private void onRegistered(JsonNode message) {
		String name = message.path("trnm").asString("");
		if (failed(message)) {
			log.error("실시간 {} 실패: {}", name, message.path("return_msg").asString(""));
		}
		else {
			log.info("실시간 {} 완료: 현재 {}종목", name, stocks.size());
		}
	}

	private static boolean failed(JsonNode message) {
		return message.path("return_code").asInt(-1) != 0;
	}

	private void register(Collection<String> stockCodes) {
		List<String> remaining = new ArrayList<>(stockCodes);
		for (int from = 0; from < remaining.size(); from += STOCKS_PER_REQUEST) {
			send(messages.register(remaining.subList(from, Math.min(from + STOCKS_PER_REQUEST, remaining.size()))));
		}
	}

	/** WebSocket 은 앞의 전송이 끝나야 다음 것을 보낼 수 있어 줄을 세운다. */
	private void send(String text) {
		int id = connectionId;
		WebSocket target = socket;
		lastSend = lastSend.thenCompose(ignored -> target.sendText(text, true));
		lastSend.whenComplete((ignored, error) -> {
			if (error != null) {
				run(() -> reconnectLater(id, "메시지를 보내지 못했습니다"));
			}
		});
	}

	/** 끊긴 것을 알려 주지 않는 연결을 찾아낸다. */
	private void checkAlive() {
		if (socket == null) {
			return;
		}
		if (System.nanoTime() - lastReceivedAt > timing.idleTimeout().toNanos()) {
			reconnectLater(connectionId, "응답이 없습니다");
			return;
		}
		socket.sendPing(ByteBuffer.allocate(0));
	}

	private void reconnectLater(int id, String reason) {
		if (id != connectionId) {
			return;
		}
		connectionId++;
		if (socket != null) {
			socket.abort();
			socket = null;
		}
		// 접속하자마자 끊기는 일이 반복되면 간격을 계속 늘린다
		if (loggedIn && System.nanoTime() - loggedInAt > timing.maxBackoff().toNanos()) {
			backoff = timing.firstBackoff();
		}
		loggedIn = false;
		listener.onInterrupted(stocks);
		log.warn("실시간 연결이 끊겨 {}초 뒤 다시 접속합니다: {}", backoff.toSeconds(), reason);
		executor.schedule(() -> run(this::connect), backoff.toMillis(), TimeUnit.MILLISECONDS);
		Duration doubled = backoff.multipliedBy(2);
		backoff = doubled.compareTo(timing.maxBackoff()) > 0 ? timing.maxBackoff() : doubled;
	}

	private void run(Runnable task) {
		try {
			executor.execute(() -> {
				try {
					task.run();
				}
				catch (RuntimeException e) {
					log.error("실시간 처리 중 오류가 났습니다", e);
				}
			});
		}
		catch (RejectedExecutionException e) {
			log.debug("이미 종료된 실시간 연결입니다");
		}
	}

	private class SocketListener implements WebSocket.Listener {

		private final int id;
		private final StringBuilder buffer = new StringBuilder();

		SocketListener(int id) {
			this.id = id;
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			buffer.append(data);
			if (last) {
				String text = buffer.toString();
				buffer.setLength(0);
				run(() -> handle(id, text));
			}
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
			run(() -> {
				if (id == connectionId) {
					lastReceivedAt = System.nanoTime();
				}
			});
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			run(() -> reconnectLater(id, "서버가 연결을 닫았습니다 (" + statusCode + ")"));
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			run(() -> reconnectLater(id, "연결 오류"));
		}
	}
}
