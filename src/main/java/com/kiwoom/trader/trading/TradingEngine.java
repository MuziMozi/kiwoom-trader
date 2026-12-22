package com.kiwoom.trader.trading;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.kiwoom.trader.client.StockInfo;
import com.kiwoom.trader.order.OrderResult;
import com.kiwoom.trader.order.OrderService;
import com.kiwoom.trader.realtime.KiwoomRealtimeClient;
import com.kiwoom.trader.realtime.MinuteTurnoverTracker;
import com.kiwoom.trader.realtime.MinuteTurnoverTracker.LatestTrade;
import com.kiwoom.trader.strategy.Decision;
import com.kiwoom.trader.strategy.Position;
import com.kiwoom.trader.strategy.Quote;
import com.kiwoom.trader.strategy.TradingStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

/** 새 체결이 들어온 종목을 판단하고 주문한다. 주문은 이 클래스의 trade 만 낸다. */
public class TradingEngine {

	private static final Logger log = LoggerFactory.getLogger(TradingEngine.class);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final Duration MAX_TRADE_AGE = Duration.ofMinutes(1);

	private final WatchedStockRepository watchedStocks;
	private final OrderService orderService;
	private final KiwoomRealtimeClient realtimeClient;
	private final MinuteTurnoverTracker tracker;
	private final DailyStockInfo stockInfo;
	private final Optional<TradingStrategy> strategy;
	private final Positions positionReader;
	private final Clock clock;

	private volatile List<WatchedStock> stocks = List.of();
	/** 실제 잔고를 확인하기 전에는 거짓이다. */
	private volatile boolean started;
	/** 끝나지 않은 주문이 없을 때만 담고, 주문을 내면 지운다. 그래야 체결된 뒤에 옛 상태로 판단하지 않는다. */
	private final Map<String, Position> positions = new ConcurrentHashMap<>();
	/** 아래 둘은 trade 를 부르는 스레드에서만 쓴다. */
	private final Map<String, Long> judgedTrades = new HashMap<>();
	private final Map<String, String> lastMessages = new HashMap<>();

	TradingEngine(WatchedStockRepository watchedStocks, OrderService orderService, KiwoomRealtimeClient realtimeClient,
			MinuteTurnoverTracker tracker, DailyStockInfo stockInfo, Optional<TradingStrategy> strategy,
			Positions positionReader, Clock clock) {
		this.watchedStocks = watchedStocks;
		this.orderService = orderService;
		this.realtimeClient = realtimeClient;
		this.tracker = tracker;
		this.stockInfo = stockInfo;
		this.strategy = strategy;
		this.positionReader = positionReader;
		this.clock = clock;
	}

	/** 관심종목이나 설정을 바꾼 뒤에 부른다. */
	@EventListener(ApplicationReadyEvent.class)
	public void reload() {
		stocks = List.copyOf(watchedStocks.findAll());
		realtimeClient.setStocks(stocks.stream().map(WatchedStock::getStockCode).toList());
		log.info("관심종목 {}개를 읽었습니다", stocks.size());
		if (strategy.isEmpty()) {
			log.warn("trading-rules.properties 가 없어 시세만 받고 매매하지 않습니다");
		}
	}

	void start() {
		started = true;
	}

	boolean isStarted() {
		return started;
	}

	void forgetPosition(String stockCode) {
		positions.remove(stockCode);
	}

	boolean hasPrice(String stockCode) {
		return tracker.latestTrade(stockCode).isPresent();
	}

	/** 지금 매매를 시작하면 나갈 주문. 주문하지는 않는다. */
	Optional<PendingOrder> pendingOrder(WatchedStock stock) {
		String stockCode = stock.getStockCode();
		Optional<LatestTrade> trade = tracker.latestTrade(stockCode);
		Optional<StockInfo> info = stockInfo.today(stockCode);
		if (strategy.isEmpty() || trade.isEmpty() || info.isEmpty() || orderService.hasUnfinishedOrder(stockCode)) {
			return Optional.empty();
		}
		Decision decision = decide(stock, trade.get(), info.get(), positionReader.read(stockCode));
		return decision.type() == Decision.Type.WAIT ? Optional.empty()
				: Optional.of(new PendingOrder(stockCode, stock.getName(), decision, trade.get().price()));
	}

	@Scheduled(fixedDelay = 5000)
	void refreshStockInfo() {
		stockInfo.refresh(stocks.stream().map(WatchedStock::getStockCode).toList());
	}

	@Scheduled(fixedDelay = 100)
	void trade() {
		if (!started || strategy.isEmpty() || stocks.isEmpty() || orderService.isStopped()) {
			return;
		}
		for (WatchedStock stock : stocks) {
			try {
				if (!stock.isPaused()) {
					trade(stock);
				}
			}
			catch (RuntimeException e) {
				// 한 종목의 오류로 나머지 종목의 손절까지 멈추면 안 된다
				log.error("{} 판단 중 오류가 났습니다", stock.getStockCode(), e);
			}
		}
	}

	private void trade(WatchedStock stock) {
		String stockCode = stock.getStockCode();
		Optional<LatestTrade> trade = tracker.latestTrade(stockCode);
		Optional<StockInfo> info = stockInfo.today(stockCode);
		if (trade.isEmpty() || info.isEmpty() || isOld(trade.get())
				|| Long.valueOf(trade.get().sequence()).equals(judgedTrades.get(stockCode))
				|| orderService.hasUnfinishedOrder(stockCode)) {
			return;
		}
		judgedTrades.put(stockCode, trade.get().sequence());
		Decision decision = decide(stock, trade.get(), info.get(),
				positions.computeIfAbsent(stockCode, positionReader::read));
		if (decision.type() == Decision.Type.WAIT) {
			return;
		}
		positions.remove(stockCode);
		OrderResult result = orderService.submit(stockCode, decision, trade.get().price());
		if (result.type() == OrderResult.Type.BLOCKED && !result.message().equals(lastMessages.get(stockCode))) {
			log.warn("{} {} {}주를 주문하지 않았습니다: {}", stockCode, decision.type(), decision.quantity(), result.message());
		}
		lastMessages.put(stockCode, result.message());
	}

	/** 긴급 정지를 풀거나 다음 날이 됐을 때 예전 가격으로 주문하지 않게 한다. */
	private boolean isOld(LatestTrade trade) {
		return trade.tradedAt().isBefore(now().minus(MAX_TRADE_AGE));
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock.withZone(KST));
	}

	private Decision decide(WatchedStock stock, LatestTrade trade, StockInfo info, Position position) {
		Quote quote = new Quote(trade.price(), info.previousClose(), info.marketCap(),
				trade.minute().map(minute -> new Quote.Minute(minute.amount(), minute.previousClose())));
		return strategy.orElseThrow()
			.decide(quote, position, stock.buyPlan(), stock.sellPlan(), now().toLocalDate());
	}
}
