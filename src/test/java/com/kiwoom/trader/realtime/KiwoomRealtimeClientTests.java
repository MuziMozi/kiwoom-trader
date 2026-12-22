package com.kiwoom.trader.realtime;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import com.kiwoom.trader.client.KiwoomTokenProvider;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 내 PC 안에 띄운 가짜 WebSocket 서버로 확인한다. */
class KiwoomRealtimeClientTests {

	private static final String OK = "\"return_code\":0,\"return_msg\":\"\"";

	private final JsonMapper jsonMapper = JsonMapper.builder().build();
	private final KiwoomTokenProvider tokenProvider = mock(KiwoomTokenProvider.class);
	private final FakeServer server = new FakeServer();
	private final RecordingListener listener = new RecordingListener();
	private KiwoomRealtimeClient client;

	@BeforeEach
	void start() throws Exception {
		when(tokenProvider.getToken()).thenReturn("token-1");
		server.setReuseAddr(true);
		server.start();
		assertThat(server.started.await(5, TimeUnit.SECONDS)).isTrue();
		client = client(new KiwoomRealtimeClient.Timing(Duration.ofMillis(50), Duration.ofMillis(200),
				Duration.ofSeconds(30), Duration.ofSeconds(90)));
	}

	@AfterEach
	void stop() throws Exception {
		client.close();
		server.stop(1000);
	}

	@Test
	@DisplayName("로그인한 뒤 종목을 등록하고 체결을 읽는다")
	void logsInRegistersAndReadsTrades() throws Exception {
		logIn("000001");

		server.send(trade("000001", "-10000", "1300", "100020"));

		assertThat(listener.trades.poll(5, TimeUnit.SECONDS)).isEqualTo(
				new TradeTick("000001", LocalDateTime.parse("2026-12-22T10:00:20"), 10_000, 1_300));
	}

	@Test
	@DisplayName("PING을 받은 그대로 돌려보낸다")
	void echoesPing() throws Exception {
		logIn("000001");

		server.send("{\"trnm\":\"PING\", \"x\":1}");

		assertThat(server.received.poll(5, TimeUnit.SECONDS)).isEqualTo("{\"trnm\":\"PING\", \"x\":1}");
	}

	@Test
	@DisplayName("연결이 끊기면 알리고, 다시 접속해 같은 종목을 등록한다")
	void reconnectsAndRegistersAgain() throws Exception {
		logIn("000001");
		listener.interruptions.clear();

		server.current.close();

		assertThat(listener.interruptions.poll(5, TimeUnit.SECONDS)).containsExactly("000001");
		assertThat(next().path("trnm").asString()).isEqualTo("LOGIN");
		server.send("{\"trnm\":\"LOGIN\"," + OK + "}");
		assertThat(items(next())).containsExactly("000001");
	}

	@Test
	@DisplayName("로그인이 거절되면 토큰을 버리고 다시 접속한다")
	void renewsTokenWhenLoginFails() throws Exception {
		client.setStocks(Set.of("000001"));
		assertThat(next().path("token").asString()).isEqualTo("token-1");
		when(tokenProvider.getToken()).thenReturn("token-2");

		server.send("{\"trnm\":\"LOGIN\",\"return_code\":3,\"return_msg\":\"거절\"}");

		assertThat(next().path("token").asString()).isEqualTo("token-2");
		verify(tokenProvider, timeout(1000)).invalidate("token-1");
	}

	@Test
	@DisplayName("토큰을 받다가 예상하지 못한 오류가 나도 다시 접속한다")
	void retriesWhenTokenFails() throws Exception {
		when(tokenProvider.getToken()).thenThrow(new IllegalStateException("test")).thenReturn("token-1");

		client.setStocks(Set.of("000001"));

		assertThat(next().path("trnm").asString()).isEqualTo("LOGIN");
	}

	@Test
	@DisplayName("서버가 조용히 멈추면 끊고 다시 접속한다")
	void reconnectsWhenServerIsSilent() throws Exception {
		client.close();
		client = client(new KiwoomRealtimeClient.Timing(Duration.ofMillis(50), Duration.ofMillis(200),
				Duration.ofMillis(100), Duration.ofMillis(300)));
		server.answerPing = false;
		client.setStocks(Set.of("000001"));

		assertThat(next().path("trnm").asString()).isEqualTo("LOGIN");
		assertThat(next().path("trnm").asString()).isEqualTo("LOGIN");
	}

	@Test
	@DisplayName("종목이 바뀌면 빠진 종목을 먼저 해지하고 새 종목만 등록한다")
	void sendsOnlyChanges() throws Exception {
		logIn("000001", "000002");

		client.setStocks(Set.of("000002", "000003"));

		JsonNode remove = next();
		assertThat(remove.path("trnm").asString()).isEqualTo("REMOVE");
		assertThat(items(remove)).containsExactly("000001");
		JsonNode register = next();
		assertThat(register.path("refresh").asString()).isEqualTo("1");
		assertThat(items(register)).containsExactly("000003");
	}

	@Test
	@DisplayName("읽을 수 없는 체결과 해지한 종목은 건너뛰고 다음 체결을 계속 읽는다")
	void skipsUnreadableTrades() throws Exception {
		logIn("000001");

		server.send("not json");
		server.send(trade("000001", "", "1300", "100020"));
		server.send(trade("000009", "10000", "1300", "100020"));
		server.send(trade("000001", "10000", "1400", "100021"));

		assertThat(listener.trades.poll(5, TimeUnit.SECONDS).cumulativeVolume()).isEqualTo(1_400);
	}

	@Test
	@DisplayName("200종목까지 100개씩 나눠 등록하고, 넘으면 거절한다")
	void splitsAndLimitsStocks() throws Exception {
		client.setStocks(codes(200));
		assertThat(next().path("trnm").asString()).isEqualTo("LOGIN");
		server.send("{\"trnm\":\"LOGIN\"," + OK + "}");

		assertThat(items(next())).hasSize(100);
		assertThat(items(next())).hasSize(100);
		assertThatThrownBy(() -> client.setStocks(codes(201))).isInstanceOf(IllegalArgumentException.class);
	}

	private KiwoomRealtimeClient client(KiwoomRealtimeClient.Timing timing) {
		Clock clock = Clock.fixed(Instant.parse("2026-12-22T01:00:20Z"), ZoneOffset.UTC);
		return new KiwoomRealtimeClient(URI.create("ws://127.0.0.1:" + server.getPort()), tokenProvider,
				new RealtimeMessages(jsonMapper, clock), listener, timing);
	}

	private void logIn(String... stockCodes) throws Exception {
		client.setStocks(List.of(stockCodes));
		JsonNode login = next();
		assertThat(login.path("trnm").asString()).isEqualTo("LOGIN");
		assertThat(login.path("token").asString()).isEqualTo("token-1");
		server.send("{\"trnm\":\"LOGIN\"," + OK + "}");
		JsonNode register = next();
		assertThat(register.path("trnm").asString()).isEqualTo("REG");
		assertThat(register.path("data").path(0).path("type").path(0).asString()).isEqualTo("0B");
		assertThat(items(register)).containsExactlyInAnyOrder(stockCodes);
		server.send("{\"trnm\":\"REG\"," + OK + "}");
	}

	private JsonNode next() throws InterruptedException {
		String message = server.received.poll(5, TimeUnit.SECONDS);
		assertThat(message).as("서버가 받은 메시지").isNotNull();
		return jsonMapper.readTree(message);
	}

	private static List<String> items(JsonNode message) {
		return message.path("data").path(0).path("item").valueStream().map(JsonNode::asString).toList();
	}

	private static List<String> codes(int count) {
		return IntStream.range(0, count).mapToObj("%06d"::formatted).toList();
	}

	private static String trade(String code, String price, String cumulativeVolume, String time) {
		return """
				{"trnm":"REAL","data":[{"type":"0B","name":"주식체결","item":"%s",
				"values":{"20":"%s","10":"%s","15":"+10","13":"%s"}}]}
				""".formatted(code, time, price, cumulativeVolume);
	}

	private static class RecordingListener implements RealtimeListener {

		private final BlockingQueue<TradeTick> trades = new LinkedBlockingQueue<>();
		private final BlockingQueue<Set<String>> interruptions = new LinkedBlockingQueue<>();

		@Override
		public void onTrade(TradeTick tick) {
			trades.add(tick);
		}

		@Override
		public void onInterrupted(Set<String> stockCodes) {
			interruptions.add(stockCodes);
		}
	}

	private static class FakeServer extends WebSocketServer {

		private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
		private final CountDownLatch started = new CountDownLatch(1);
		private volatile WebSocket current;
		private volatile boolean answerPing = true;

		FakeServer() {
			super(new InetSocketAddress("127.0.0.1", 0));
		}

		void send(String text) {
			current.send(text);
		}

		@Override
		public void onOpen(WebSocket connection, ClientHandshake handshake) {
			current = connection;
		}

		@Override
		public void onMessage(WebSocket connection, String message) {
			received.add(message);
		}

		@Override
		public void onWebsocketPing(WebSocket connection, org.java_websocket.framing.Framedata frame) {
			if (answerPing) {
				super.onWebsocketPing(connection, frame);
			}
		}

		@Override
		public void onClose(WebSocket connection, int code, String reason, boolean remote) {
		}

		@Override
		public void onError(WebSocket connection, Exception error) {
		}

		@Override
		public void onStart() {
			started.countDown();
		}
	}
}
