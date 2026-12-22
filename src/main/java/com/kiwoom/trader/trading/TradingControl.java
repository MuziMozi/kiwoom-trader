package com.kiwoom.trader.trading;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.kiwoom.trader.client.AccountBalance.Holding;
import com.kiwoom.trader.client.KiwoomAccountClient;
import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.order.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 자동 매매를 멈추고 다시 시작한다. 규칙은 docs/spec/trading-engine.md 에 있다.
 * 잔고를 확인하지 못하면 KiwoomApiException 을 던지고 아무것도 시작하지 않는다.
 */
public class TradingControl {

	private static final Logger log = LoggerFactory.getLogger(TradingControl.class);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final WatchedStockRepository watchedStocks;
	private final OrderService orderService;
	private final KiwoomAccountClient accountClient;
	private final TradingEngine engine;
	private final Positions positions;
	private final Clock clock;
	private String lastError;

	TradingControl(WatchedStockRepository watchedStocks, OrderService orderService, KiwoomAccountClient accountClient,
			TradingEngine engine, Positions positions, Clock clock) {
		this.watchedStocks = watchedStocks;
		this.orderService = orderService;
		this.accountClient = accountClient;
		this.engine = engine;
		this.positions = positions;
		this.clock = clock;
	}

	/** 정지하지 않은 채로 앱을 켰으면 잔고를 확인한 뒤에 매매를 시작한다. */
	@Scheduled(fixedDelay = 5000)
	synchronized void startAfterBalanceCheck() {
		if (engine.isStarted() || orderService.isStopped()) {
			return;
		}
		try {
			pauseMismatched(activeStocks());
			engine.start();
			lastError = null;
		}
		catch (KiwoomApiException e) {
			if (!e.getMessage().equals(lastError)) {
				log.error("잔고를 확인하지 못해 매매를 시작하지 않습니다. 계속 다시 시도합니다: {}", e.getMessage());
				lastError = e.getMessage();
			}
		}
	}

	/** 잠금을 기다리지 않고 바로 멈춘다. */
	public void stopAll() {
		orderService.stop();
	}

	/**
	 * 긴급 정지를 푼다. 바로 나갈 주문 가운데 사용자가 고르지 않은 것이 있으면 풀지 않고 돌려준다.
	 * @param approved 주문하기로 고른 것
	 * @param toPause 주문하지 않고 일시정지할 종목코드
	 */
	public synchronized RestartResult resumeAll(Collection<PendingOrder> approved, Set<String> toPause) {
		if (!orderService.isStopped()) {
			throw new IllegalStateException("긴급 정지 상태가 아닙니다");
		}
		List<String> mismatched = pauseMismatched(activeStocks());
		List<WatchedStock> remaining = activeStocks().stream()
			.filter(stock -> !toPause.contains(stock.getStockCode()))
			.toList();
		List<PendingOrder> unconfirmed = unconfirmed(remaining, approved);
		boolean started = unconfirmed.isEmpty();
		if (started) {
			activeStocks().stream()
				.filter(stock -> toPause.contains(stock.getStockCode()))
				.forEach(stock -> pause(stock, "사용자가 일시정지"));
			engine.reload();
			engine.start();
			orderService.resume();
		}
		return new RestartResult(started, unconfirmed, mismatched, withoutPrice(remaining));
	}

	public synchronized void pause(String stockCode) {
		pause(find(stockCode), "사용자가 일시정지");
		engine.reload();
	}

	/**
	 * 한 종목의 일시정지를 푼다. 긴급 정지 중이면 바로 주문되지 않으므로 묻지 않는다.
	 * @param approved 앞서 돌려받아 사용자가 확인한 주문. 처음에는 비어 있다
	 */
	public synchronized RestartResult unpause(String stockCode, Collection<PendingOrder> approved) {
		WatchedStock stock = find(stockCode);
		if (!stock.isPaused()) {
			throw new IllegalStateException("일시정지한 종목이 아닙니다");
		}
		List<String> mismatched = pauseMismatched(List.of(stock));
		if (!mismatched.isEmpty()) {
			return new RestartResult(false, List.of(), mismatched, List.of());
		}
		List<PendingOrder> unconfirmed = orderService.isStopped() ? List.of() : unconfirmed(List.of(stock), approved);
		boolean started = unconfirmed.isEmpty();
		if (started) {
			stock.unpause();
			watchedStocks.save(stock);
			engine.reload();
		}
		return new RestartResult(started, unconfirmed, List.of(), withoutPrice(List.of(stock)));
	}

	/** 일시정지한 종목의 기록을 키움의 실제 잔고에 맞춘다. 일시정지는 따로 풀어야 한다. */
	public synchronized void acceptActualQuantity(String stockCode) {
		if (!find(stockCode).isPaused() || orderService.hasUnfinishedOrder(stockCode)) {
			throw new IllegalStateException("일시정지했고 끝나지 않은 주문이 없는 종목만 맞출 수 있습니다");
		}
		Actual actual = holdings().getOrDefault(stockCode, Actual.NONE);
		long quantity = actual.quantity();
		if (quantity == positions.read(stockCode).quantity()) {
			return;
		}
		positions.adjust(stockCode, quantity, actual.averagePrice(),
				LocalDateTime.now(clock.withZone(KST)));
		engine.forgetPosition(stockCode);
		log.info("{} 기록을 실제 잔고 {}주에 맞췄습니다", stockCode, quantity);
	}

	private List<WatchedStock> activeStocks() {
		return watchedStocks.findAll().stream().filter(stock -> !stock.isPaused()).toList();
	}

	private WatchedStock find(String stockCode) {
		return watchedStocks.findByStockCode(stockCode)
			.orElseThrow(() -> new IllegalArgumentException("관심종목이 아닙니다: " + stockCode));
	}

	private void pause(WatchedStock stock, String reason) {
		stock.pause(reason);
		watchedStocks.save(stock);
		log.warn("{} 일시정지: {}", stock.getStockCode(), reason);
	}

	/** 끝나지 않은 주문이 있는 종목은 수량이 바뀌는 중이라 비교하지 않는다. 그 종목은 주문이 끝날 때까지 매매하지 않는다. */
	private List<String> pauseMismatched(List<WatchedStock> stocks) {
		List<WatchedStock> comparable = stocks.stream()
			.filter(stock -> !orderService.hasUnfinishedOrder(stock.getStockCode()))
			.toList();
		if (comparable.isEmpty()) {
			return List.of();
		}
		Map<String, Actual> holdings = holdings();
		List<String> mismatched = new ArrayList<>();
		for (WatchedStock stock : comparable) {
			long recorded = positions.read(stock.getStockCode()).quantity();
			long actual = holdings.getOrDefault(stock.getStockCode(), Actual.NONE).quantity();
			if (recorded != actual) {
				pause(stock, "기록은 %d주인데 실제 잔고는 %d주입니다".formatted(recorded, actual));
				mismatched.add(stock.getStockCode());
			}
		}
		if (!mismatched.isEmpty()) {
			engine.reload();
		}
		return mismatched;
	}

	/** 키움에 실제로 있는 수량 */
	private record Actual(long quantity, long averagePrice) {

		private static final Actual NONE = new Actual(0, 0);

		Actual plus(Actual other) {
			long total = quantity + other.quantity;
			return total == 0 ? NONE
					: new Actual(total, (quantity * averagePrice + other.quantity * other.averagePrice) / total);
		}
	}

	/** 같은 종목이 여러 줄로 오면 합친다. */
	private Map<String, Actual> holdings() {
		return accountClient.getBalance()
			.holdings()
			.stream()
			.collect(Collectors.toMap(Holding::stockCode,
					holding -> new Actual(holding.quantity(), holding.averagePurchasePrice()), Actual::plus));
	}

	private List<PendingOrder> unconfirmed(List<WatchedStock> stocks, Collection<PendingOrder> approved) {
		return stocks.stream()
			.flatMap(stock -> engine.pendingOrder(stock).stream())
			.filter(pending -> approved.stream().noneMatch(pending::isSameOrder))
			.toList();
	}

	private List<String> withoutPrice(List<WatchedStock> stocks) {
		return stocks.stream().map(WatchedStock::getStockCode).filter(code -> !engine.hasPrice(code)).toList();
	}
}
