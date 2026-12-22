package com.kiwoom.trader.trading;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.kiwoom.trader.TestcontainersConfiguration;
import com.kiwoom.trader.client.AccountBalance;
import com.kiwoom.trader.client.AccountBalance.Holding;
import com.kiwoom.trader.client.KiwoomAccountClient;
import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomApiException.Reason;
import com.kiwoom.trader.client.KiwoomOrderClient;
import com.kiwoom.trader.client.KiwoomOrderClient.Fill;
import com.kiwoom.trader.client.KiwoomStockClient;
import com.kiwoom.trader.client.StockInfo;
import com.kiwoom.trader.order.BuyLimits;
import com.kiwoom.trader.order.OrderService;
import com.kiwoom.trader.order.OrderTestSupport;
import com.kiwoom.trader.realtime.KiwoomRealtimeClient;
import com.kiwoom.trader.realtime.MinuteTurnoverTracker;
import com.kiwoom.trader.realtime.TradeTick;
import com.kiwoom.trader.strategy.BuyPlan;
import com.kiwoom.trader.strategy.Decision;
import com.kiwoom.trader.strategy.Phase;
import com.kiwoom.trader.strategy.SellPlan;
import com.kiwoom.trader.strategy.TradingStrategy;
import com.kiwoom.trader.strategy.TradingThresholds;
import com.kiwoom.trader.strategy.TurnoverTiers;
import com.kiwoom.trader.strategy.TurnoverTiers.Tier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 시세부터 주문과 체결까지 이어서 확인한다. 키움은 가짜이고 매매 수치는 임의로 정한 것이다. */
@DataJpaTest
@Import({ TestcontainersConfiguration.class, OrderTestSupport.class })
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TradingEngineTests {

	private static final String STOCK = "000001";

	@Autowired
	private WatchedStockRepository watchedStocks;
	@Autowired
	private PositionAdjustmentRepository adjustments;
	@Autowired
	private OrderTestSupport orderSupport;

	private final KiwoomOrderClient orderClient = mock(KiwoomOrderClient.class);
	private final KiwoomStockClient stockClient = mock(KiwoomStockClient.class);
	private final KiwoomAccountClient accountClient = mock(KiwoomAccountClient.class);
	private final KiwoomRealtimeClient realtimeClient = mock(KiwoomRealtimeClient.class);
	private final TestClock clock = new TestClock(LocalDateTime.of(2026, 12, 22, 10, 0));
	private final MinuteTurnoverTracker tracker = new MinuteTurnoverTracker();
	private OrderService orderService;
	private Positions positions;
	private TradingControl control;
	private TradingEngine engine;
	private int orderCount;
	private long volume;

	@BeforeEach
	void setUp() {
		orderSupport.clear();
		watchedStocks.deleteAll();
		adjustments.deleteAll();
		orderService = orderSupport.service(orderClient, clock);
		positions = new Positions(orderService, adjustments);
		orderService.resume();
		orderService.changeBuyLimits(new BuyLimits(10_000_000, 10_000_000));
		WatchedStock stock = new WatchedStock(STOCK, "테스트종목");
		stock.changeBuyPlan(new BuyPlan(1_000_000, List.of(Phase.first("50"), Phase.next("50", "10"))));
		stock.changeSellPlan(new SellPlan(List.of(Phase.first("50"), Phase.next("50", "10")), new BigDecimal("5"),
				Optional.empty()));
		watchedStocks.save(stock);
		when(stockClient.getStock(STOCK)).thenReturn(new StockInfo(STOCK, "테스트종목", 9_700, 10));
		when(orderClient.buyAtMarket(any(), anyLong())).thenAnswer(call -> "000000" + ++orderCount);
		when(orderClient.sellAtMarket(any(), anyLong())).thenAnswer(call -> "000000" + ++orderCount);
		engine = startEngine();
		control = control(engine);
	}

	@Test
	@DisplayName("명세의 전체 예시대로 사고팔고, 전량 매도한 날에는 다시 사지 않는다")
	void tradesWholeExample() {
		firstBuy();
		verify(orderClient).buyAtMarket(STOCK, 50);
		tick(9_000, 1);
		verify(orderClient, times(1)).buyAtMarket(any(), anyLong());
		fillLast(10_000, 50);

		tick(9_001, 1);
		tick(9_000, 1);
		verify(orderClient).buyAtMarket(STOCK, 55);
		fillLast(9_000, 55);

		tick(12_000, 10);
		verify(orderClient).sellAtMarket(STOCK, 52);
		fillLast(12_000, 52);

		tick(13_200, 1);
		verify(orderClient).sellAtMarket(STOCK, 53);
		fillLast(13_200, 53);

		nextMinute();
		tick(9_900, 1);
		nextMinute();
		tick(10_000, 100);
		verify(orderClient, times(2)).buyAtMarket(any(), anyLong());
	}

	@Test
	@DisplayName("앱을 다시 켜도 체결 기록으로 같은 차수에서 이어 간다")
	void continuesAfterRestart() {
		firstBuy();
		fillLast(10_000, 50);

		engine = startEngine();
		tick(9_000, 1);

		verify(orderClient).buyAtMarket(STOCK, 55);
	}

	@Test
	@DisplayName("긴급 정지로 일부만 체결된 차수는 다시 시작한 뒤 남은 수량만 산다")
	void ordersRemainderAfterEmergencyStop() {
		firstBuy();
		orderService.stop();
		for (int i = 0; i < 3; i++) {
			orderSupport.track(List.of(), List.of(new Fill("0000001", STOCK, 10_000, 20, 0)));
		}
		tick(10_000, 1);
		verify(orderClient, times(1)).buyAtMarket(any(), anyLong());

		orderService.resume();
		tick(10_000, 1);

		verify(orderClient).buyAtMarket(STOCK, 30);
	}

	@Test
	@DisplayName("같은 체결로 두 번 판단하지 않는다")
	void judgesEachTradeOnce() {
		when(orderClient.buyAtMarket(any(), anyLong()))
			.thenThrow(new KiwoomApiException("kt10000", Reason.OTHER, "거부"));
		firstBuy();

		engine.trade();
		engine.trade();
		verify(orderClient, times(1)).buyAtMarket(any(), anyLong());

		tick(10_000, 1);
		verify(orderClient, times(2)).buyAtMarket(any(), anyLong());
	}

	@Test
	@DisplayName("1분이 넘은 체결로는 주문하지 않는다")
	void ignoresOldTrades() {
		orderService.stop();
		firstBuy();
		orderService.resume();
		clock.now = clock.now.plusSeconds(61);

		engine.trade();

		verify(orderClient, never()).buyAtMarket(any(), anyLong());
	}

	@Test
	@DisplayName("오늘의 전일 종가를 받지 못한 종목은 매매하지 않는다")
	void waitsForTodaysInfo() {
		firstBuy();
		fillLast(10_000, 50);
		clock.now = LocalDateTime.of(2026, 12, 23, 9, 1);
		when(stockClient.getStock(STOCK)).thenThrow(new KiwoomApiException("ka10001", Reason.OTHER, "오류"));
		engine.refreshStockInfo();

		tick(9_000, 1);

		verify(orderClient, times(1)).buyAtMarket(any(), anyLong());
	}

	@Test
	@DisplayName("종목 정보는 08:50부터 하루에 한 번만 받는다")
	void refreshesInfoOncePerDay() {
		clock.now = LocalDateTime.of(2026, 12, 23, 8, 49);
		engine.refreshStockInfo();
		verify(stockClient, times(1)).getStock(STOCK);

		clock.now = LocalDateTime.of(2026, 12, 23, 8, 50);
		engine.refreshStockInfo();
		engine.refreshStockInfo();
		verify(stockClient, times(2)).getStock(STOCK);
	}

	@Test
	@DisplayName("매매 기준 파일이 없으면 시세만 등록하고 주문하지 않는다")
	void doesNotTradeWithoutRules() {
		engine = new TradingEngine(watchedStocks, orderService, realtimeClient, tracker,
				new DailyStockInfo(stockClient, clock), Optional.empty(), positions, clock);
		engine.reload();
		engine.start();
		engine.refreshStockInfo();

		firstBuy();

		verify(orderClient, never()).buyAtMarket(any(), anyLong());
		verify(realtimeClient, times(2)).setStocks(List.of(STOCK));
	}

	@Test
	@DisplayName("연결이 끊기면 새 체결이 올 때까지 판단하지 않는다")
	void waitsAfterInterruption() {
		orderService.stop();
		firstBuy();
		tracker.onInterrupted(Set.of(STOCK));
		orderService.resume();

		engine.trade();

		verify(orderClient, never()).buyAtMarket(any(), anyLong());
	}

	@Test
	@DisplayName("긴급 정지를 풀 때 바로 나갈 주문을 먼저 보여 주고, 확인해야 푼다")
	void asksBeforeImmediateOrders() {
		buyFirstPhaseThenStopAndDrop();
		holding(50);

		RestartResult first = control.resumeAll(List.of(), Set.of());
		assertThat(first.started()).isFalse();
		assertThat(first.unconfirmed()).singleElement().satisfies(pending -> {
			assertThat(pending.decision().phase()).isEqualTo(2);
			assertThat(pending.price()).isEqualTo(9_000);
		});
		assertThat(orderService.isStopped()).isTrue();

		assertThat(control.resumeAll(first.unconfirmed(), Set.of()).started()).isTrue();
		tick(8_990, 1);
		verify(orderClient, times(2)).buyAtMarket(any(), anyLong());
	}

	@Test
	@DisplayName("원치 않는 종목은 일시정지하고 나머지만 다시 시작한다")
	void pausesUnwantedStock() {
		buyFirstPhaseThenStopAndDrop();
		holding(50);

		assertThat(control.resumeAll(List.of(), Set.of(STOCK)).started()).isTrue();

		assertThat(orderService.isStopped()).isFalse();
		tick(8_000, 1);
		verify(orderClient, times(1)).buyAtMarket(any(), anyLong());
	}

	@Test
	@DisplayName("확인하는 동안 다른 주문으로 바뀌면 다시 묻는다")
	void asksAgainWhenOrderChanged() {
		WatchedStock stock = watchedStocks.findByStockCode(STOCK).orElseThrow();
		stock.changeSellPlan(new SellPlan(List.of(Phase.first("100")), new BigDecimal("5"),
				Optional.of(new BigDecimal("20"))));
		watchedStocks.save(stock);
		buyFirstPhaseThenStopAndDrop();
		holding(50);
		List<PendingOrder> approved = control.resumeAll(List.of(), Set.of()).unconfirmed();
		tick(7_000, 1);

		RestartResult result = control.resumeAll(approved, Set.of());

		assertThat(result.started()).isFalse();
		assertThat(result.unconfirmed()).extracting(pending -> pending.decision().type())
			.containsExactly(Decision.Type.STOP_LOSS);
	}

	@Test
	@DisplayName("정지 중에 직접 팔았으면 그 종목을 일시정지하고, 잔고에 맞춘 뒤 풀 수 있다")
	void pausesMismatchedStockUntilAdjusted() {
		buyFirstPhaseThenStopAndDrop();
		holding(0);

		RestartResult result = control.resumeAll(List.of(), Set.of());
		assertThat(result.started()).isTrue();
		assertThat(result.mismatched()).containsExactly(STOCK);
		assertThat(watchedStocks.findByStockCode(STOCK).orElseThrow().getPauseReason()).contains("50주", "0주");
		tick(9_000, 1);
		verify(orderClient, times(1)).buyAtMarket(any(), anyLong());

		assertThat(control.unpause(STOCK, List.of()).mismatched()).containsExactly(STOCK);
		control.acceptActualQuantity(STOCK);
		assertThat(control.unpause(STOCK, List.of()).started()).isTrue();
		assertThat(positions.read(STOCK).quantity()).isZero();
		assertThat(positions.read(STOCK).closedOn()).isEqualTo(clock.now.toLocalDate());
	}

	@Test
	@DisplayName("일부만 직접 팔았으면 남은 수량으로 같은 차수를 이어 간다")
	void keepsPhaseAfterPartialAdjustment() {
		buyFirstPhaseThenStopAndDrop();
		holding(30);
		control.resumeAll(List.of(), Set.of());

		control.acceptActualQuantity(STOCK);
		RestartResult asked = control.unpause(STOCK, List.of());
		assertThat(asked.started()).isFalse();
		assertThat(control.unpause(STOCK, asked.unconfirmed()).started()).isTrue();
		tick(9_000, 1);

		verify(orderClient, times(1)).buyAtMarket(STOCK, 55);
		fillLast(9_000, 55);
		assertThat(positions.read(STOCK).quantity()).isEqualTo(85);
	}

	@Test
	@DisplayName("잔고가 같은 종목을 여러 줄로 주면 합쳐서 비교한다")
	void sumsSplitHoldings() {
		buyFirstPhaseThenStopAndDrop();
		Holding part = new Holding(STOCK, "테스트종목", 25, 25, 10_000, 9_000, 0, BigDecimal.ZERO);
		doReturn(new AccountBalance(0, 0, 0, BigDecimal.ZERO, List.of(part, part))).when(accountClient).getBalance();

		assertThat(control.resumeAll(List.of(), Set.of()).mismatched()).isEmpty();
	}

	@Test
	@DisplayName("잔고를 확인하지 못하면 다시 시작하지 않는다")
	void staysStoppedWithoutBalance() {
		orderService.stop();
		when(accountClient.getBalance()).thenThrow(new KiwoomApiException("kt00018", Reason.OTHER, "오류"));

		assertThatThrownBy(() -> control.resumeAll(List.of(), Set.of())).isInstanceOf(KiwoomApiException.class);

		assertThat(orderService.isStopped()).isTrue();
	}

	@Test
	@DisplayName("앱을 켜면 잔고를 확인하기 전에는 매매하지 않는다")
	void checksBalanceBeforeTradingAtStartup() {
		TradingEngine restarted = newEngine();
		restarted.reload();
		restarted.refreshStockInfo();
		engine = restarted;
		control = control(restarted);
		when(accountClient.getBalance()).thenThrow(new KiwoomApiException("kt00018", Reason.OTHER, "오류"));
		control.startAfterBalanceCheck();
		firstBuy();
		verify(orderClient, never()).buyAtMarket(any(), anyLong());

		holding(0);
		control.startAfterBalanceCheck();
		tick(10_000, 1);
		verify(orderClient).buyAtMarket(STOCK, 50);
	}

	@Test
	@DisplayName("일시정지한 종목은 평소에도 매매하지 않는다")
	void pausedStockDoesNotTrade() {
		control.pause(STOCK);

		firstBuy();

		verify(orderClient, never()).buyAtMarket(any(), anyLong());
	}

	private void buyFirstPhaseThenStopAndDrop() {
		engine.reload();
		firstBuy();
		fillLast(10_000, 50);
		control.stopAll();
		tick(9_000, 1);
	}

	private void holding(long quantity) {
		List<Holding> holdings = quantity == 0 ? List.of()
				: List.of(new Holding(STOCK, "테스트종목", quantity, quantity, 10_000, 9_000, 0, BigDecimal.ZERO));
		doReturn(new AccountBalance(0, 0, 0, BigDecimal.ZERO, holdings)).when(accountClient).getBalance();
	}

	private TradingControl control(TradingEngine engine) {
		return new TradingControl(watchedStocks, orderService, accountClient, engine, positions, clock);
	}

	private TradingEngine startEngine() {
		TradingEngine started = newEngine();
		started.reload();
		started.start();
		started.refreshStockInfo();
		return started;
	}

	private TradingEngine newEngine() {
		TurnoverTiers buyTiers = new TurnoverTiers(List.of(new Tier(0, 100_000)));
		TurnoverTiers sellTiers = new TurnoverTiers(List.of(new Tier(0, 120_000)));
		TradingThresholds thresholds = new TradingThresholds(new BigDecimal("2"), new BigDecimal("5"),
				new BigDecimal("1"), new BigDecimal("20"), buyTiers, sellTiers);
		return new TradingEngine(watchedStocks, orderService, realtimeClient, tracker,
				new DailyStockInfo(stockClient, clock), Optional.of(new TradingStrategy(thresholds)), positions, clock);
	}

	/** 1분 전체를 지켜본 뒤 1차 매수 조건을 충족시킨다. */
	private void firstBuy() {
		tick(9_900, 1);
		nextMinute();
		tick(10_000, 10);
	}

	private void nextMinute() {
		clock.now = clock.now.plusMinutes(1);
	}

	private void tick(long price, long quantity) {
		volume += quantity;
		tracker.onTrade(new TradeTick(STOCK, clock.now, price, volume));
		engine.trade();
	}

	private void fillLast(long price, long quantity) {
		orderSupport.track(List.of(), List.of(new Fill("000000" + orderCount, STOCK, price, quantity, 0)));
		assertThat(orderService.hasUnfinishedOrder(STOCK)).isFalse();
	}

	private static class TestClock extends Clock {

		private LocalDateTime now;

		TestClock(LocalDateTime now) {
			this.now = now;
		}

		@Override
		public Instant instant() {
			return now.atZone(ZoneId.of("Asia/Seoul")).toInstant();
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return Clock.fixed(instant(), zone);
		}
	}
}
