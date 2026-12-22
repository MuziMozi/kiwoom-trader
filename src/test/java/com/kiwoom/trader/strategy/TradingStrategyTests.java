package com.kiwoom.trader.strategy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.kiwoom.trader.strategy.Decision.Type;
import com.kiwoom.trader.strategy.TurnoverTiers.Tier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** docs/spec/trading-rules.md 의 규칙을 확인한다. 수치는 모두 임의로 정한 것이다. */
class TradingStrategyTests {

	private static final LocalDate TODAY = LocalDate.parse("2026-12-22");
	private static final long PREVIOUS_CLOSE = 10_000;

	private final TradingStrategy strategy = new TradingStrategy(new TradingThresholds(percent("2"), percent("5"),
			percent("1"), percent("20"), new TurnoverTiers(List.of(new Tier(0, 1_000), new Tier(100, 2_000))),
			new TurnoverTiers(List.of(new Tier(0, 5_000), new Tier(100, 6_000)))));

	private final BuyPlan buyPlan = new BuyPlan(1_000_000, List.of(Phase.first("50"), Phase.next("50", "10")));
	private final SellPlan sellPlan = new SellPlan(List.of(Phase.first("50"), Phase.next("50", "10")), percent("5"),
			Optional.empty());

	@Nested
	@DisplayName("1차 매수")
	class FirstBuy {

		@Test
		@DisplayName("모든 조건을 충족하면 매수금액의 1차 비율만큼 산다")
		void buysWhenAllConditionsMet() {
			Decision decision = decide(quote(10_300, 1_000, 10_100), Position.none());

			assertThat(decision.type()).isEqualTo(Type.BUY);
			assertThat(decision.phase()).isEqualTo(1);
			assertThat(decision.quantity()).isEqualTo(48);
			assertThat(decision.reason()).contains("10300", "10000", "1000", "10100");
		}

		@ParameterizedTest
		@CsvSource({ "10199,WAIT", "10200,BUY", "10500,BUY", "10501,WAIT" })
		@DisplayName("전일 종가 대비 상승률 범위는 양 끝을 포함한다")
		void includesBothEndsOfRange(long price, Type expected) {
			assertThat(decide(quote(price, 1_000, 10_000), Position.none()).type()).isEqualTo(expected);
		}

		@ParameterizedTest
		@CsvSource({ "99,999,WAIT", "99,1000,BUY", "100,1999,WAIT", "100,2000,BUY" })
		@DisplayName("시가총액 구간에 맞는 거래금액 기준을 쓰고, 경계값은 위 구간에 넣는다")
		void usesTierOfMarketCap(long marketCap, long amount, Type expected) {
			Quote quote = new Quote(10_300, PREVIOUS_CLOSE, marketCap, Optional.of(new Quote.Minute(amount, 10_100)));

			assertThat(decide(quote, Position.none()).type()).isEqualTo(expected);
		}

		@ParameterizedTest
		@CsvSource({ "10301,WAIT", "10302,BUY" })
		@DisplayName("직전 1분 종가보다 기준만큼 올라야 산다")
		void requiresRiseFromPreviousMinute(long price, Type expected) {
			assertThat(decide(quote(price, 1_000, 10_200), Position.none()).type()).isEqualTo(expected);
		}

		@Test
		@DisplayName("1분 거래금액을 모르면 사지 않는다")
		void waitsWithoutMinute() {
			assertThat(decide(new Quote(10_300, PREVIOUS_CLOSE, 10, Optional.empty()), Position.none()).type())
				.isEqualTo(Type.WAIT);
		}

		@Test
		@DisplayName("매수금액이 없거나 1주도 살 수 없으면 사지 않는다")
		void waitsWithoutEnoughBudget() {
			Quote quote = quote(10_300, 1_000, 10_100);
			List<Phase> phases = List.of(Phase.first("50"), Phase.next("50", "10"));

			assertThat(strategy.decide(quote, Position.none(), new BuyPlan(0, phases), sellPlan, TODAY).type())
				.isEqualTo(Type.WAIT);
			assertThat(strategy.decide(quote, Position.none(), new BuyPlan(20_599, phases), sellPlan, TODAY).type())
				.isEqualTo(Type.WAIT);
			assertThat(strategy.decide(quote, Position.none(), new BuyPlan(20_600, phases), sellPlan, TODAY).quantity())
				.isEqualTo(1);
		}

		@Test
		@DisplayName("전량 매도한 날에는 다시 사지 않고, 다음 날부터 산다")
		void doesNotBuyAgainOnSameDay() {
			Position closed = Position.none().bought(price(10_000), 10).sold(price(12_000), 10, TODAY);
			Quote quote = quote(10_300, 1_000, 10_100);

			assertThat(decide(quote, closed).type()).isEqualTo(Type.WAIT);
			assertThat(strategy.decide(quote, closed, buyPlan, sellPlan, TODAY.plusDays(1)).phase()).isEqualTo(1);
			assertThat(closed.bought(price(10_300), 5)).isEqualTo(Position.none().bought(price(10_300), 5));
		}
	}

	@Nested
	@DisplayName("2차 이후 매수")
	class NextBuy {

		private final Position firstDone = Position.none().bought(price(10_000), 50);

		@ParameterizedTest
		@CsvSource({ "9001,WAIT,0", "9000,BUY,55", "8000,BUY,62" })
		@DisplayName("직전 차수 체결가보다 설정한 비율만큼 내리면 산다")
		void buysAfterDrop(long price, Type expected, long quantity) {
			Decision decision = decide(quote(price, 0, 10_000), firstDone);

			assertThat(decision.type()).isEqualTo(expected);
			assertThat(decision.quantity()).isEqualTo(quantity);
		}

		@Test
		@DisplayName("3차는 최초 매수가가 아니라 2차 체결가를 기준으로 한다")
		void comparesWithPreviousPhase() {
			BuyPlan threePhases = new BuyPlan(1_000_000,
					List.of(Phase.first("50"), Phase.next("30", "10"), Phase.next("20", "10")));
			Position secondDone = firstDone.bought(price(9_000), 33);

			assertThat(strategy.decide(quote(8_101, 0, 9_000), secondDone, threePhases, sellPlan, TODAY).type())
				.isEqualTo(Type.WAIT);
			assertThat(strategy.decide(quote(8_100, 0, 9_000), secondDone, threePhases, sellPlan, TODAY).phase())
				.isEqualTo(3);
		}

		@Test
		@DisplayName("매수 차수가 남아 있으면 매도 조건을 충족해도 팔지 않는다")
		void doesNotSellBeforeAllBuysDone() {
			assertThat(decide(quote(13_000, 1_000_000, 12_000), firstDone).type()).isEqualTo(Type.WAIT);
		}
	}

	@Nested
	@DisplayName("매도")
	class Sell {

		private final Position allBought = Position.none().bought(price(10_000), 50).bought(price(9_000), 55);
		private final Position firstSold = allBought.sold(price(12_000), 52, TODAY);

		@ParameterizedTest
		@CsvSource({ "11999,5000,WAIT", "12000,4999,WAIT", "12000,5000,SELL" })
		@DisplayName("1차는 전일 종가 대비 상승률과 1분 거래금액을 모두 충족해야 판다")
		void sellsFirstPhase(long price, long amount, Type expected) {
			Decision decision = decide(quote(price, amount, price), allBought);

			assertThat(decision.type()).isEqualTo(expected);
			assertThat(decision.quantity()).isEqualTo(expected == Type.SELL ? 52 : 0);
		}

		@ParameterizedTest
		@CsvSource({ "13200,SELL,2", "13199,WAIT,0", "11401,WAIT,0", "11400,TRAILING_STOP,0" })
		@DisplayName("1차 매도 뒤 오르면 다음 차수를, 1차 매도가보다 내리면 전부를 판다")
		void sellsRemaining(long price, Type expected, int phase) {
			Decision decision = decide(quote(price, 0, price), firstSold);

			assertThat(decision.type()).isEqualTo(expected);
			assertThat(decision.phase()).isEqualTo(phase);
			assertThat(decision.quantity()).isEqualTo(expected == Type.WAIT ? 0 : 53);
		}

		@Test
		@DisplayName("트레일링 스탑은 직전 매도가가 아니라 1차 매도 체결가를 기준으로 한다")
		void trailingStopUsesFirstSellPrice() {
			SellPlan threePhases = new SellPlan(
					List.of(Phase.first("50"), Phase.next("30", "10"), Phase.next("20", "10")), percent("5"),
					Optional.empty());
			Position secondSold = firstSold.sold(price(13_200), 31, TODAY);

			assertThat(strategy.decide(quote(12_000, 0, 12_000), secondSold, buyPlan, threePhases, TODAY).type())
				.isEqualTo(Type.WAIT);
			Decision stop = strategy.decide(quote(11_400, 0, 11_400), secondSold, buyPlan, threePhases, TODAY);
			assertThat(stop.type()).isEqualTo(Type.TRAILING_STOP);
			assertThat(stop.quantity()).isEqualTo(22);
		}

		@Test
		@DisplayName("비율로 계산한 수량이 1주보다 적어도 1주는 판다")
		void sellsAtLeastOneShare() {
			Position oneShare = Position.none().bought(price(10_000), 1);
			BuyPlan singleBuy = new BuyPlan(10_000, List.of(Phase.first("100")));

			assertThat(strategy.decide(quote(12_000, 5_000, 12_000), oneShare, singleBuy, sellPlan, TODAY).quantity())
				.isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("손절")
	class StopLoss {

		private final SellPlan withStopLoss = new SellPlan(sellPlan.phases(), percent("5"), Optional.of(percent("20")));

		@Test
		@DisplayName("꺼져 있으면 아무리 내려도 팔지 않는다")
		void isOffByDefault() {
			Position allBought = Position.none().bought(price(10_000), 50).bought(price(9_000), 50);

			assertThat(decide(quote(1_000, 0, 1_000), allBought).type()).isEqualTo(Type.WAIT);
		}

		@ParameterizedTest
		@CsvSource({ "7601,WAIT", "7600,STOP_LOSS" })
		@DisplayName("켜면 평균 매수가를 기준으로 전부 판다")
		void sellsAllBelowAverage(long price, Type expected) {
			Position allBought = Position.none().bought(price(10_000), 50).bought(price(9_000), 50);

			Decision decision = strategy.decide(quote(price, 0, price), allBought, buyPlan, withStopLoss, TODAY);

			assertThat(decision.type()).isEqualTo(expected);
			assertThat(decision.quantity()).isEqualTo(expected == Type.STOP_LOSS ? 100 : 0);
		}

		@Test
		@DisplayName("분할 매수 조건과 겹치면 더 사지 않고 판다")
		void comesBeforeNextBuy() {
			Position firstDone = Position.none().bought(price(10_000), 50);

			assertThat(strategy.decide(quote(8_000, 0, 8_000), firstDone, buyPlan, withStopLoss, TODAY).type())
				.isEqualTo(Type.STOP_LOSS);
		}
	}

	@Nested
	@DisplayName("일부만 체결되고 취소된 차수")
	class Unfinished {

		@Test
		@DisplayName("1차 매수는 1차 조건이 다시 맞을 때 남은 수량만 산다")
		void ordersOnlyRemainingOfFirstBuy() {
			Position partly = Position.none().partlyBought(price(10_000), 3, 47);

			assertThat(decide(quote(9_000, 1_000, 8_900), partly).type()).as("2차 조건으로 넘어가지 않는다")
				.isEqualTo(Type.WAIT);
			Decision decision = decide(quote(10_300, 1_000, 10_100), partly);
			assertThat(decision.type()).isEqualTo(Type.BUY);
			assertThat(decision.phase()).isEqualTo(1);
			assertThat(decision.quantity()).isEqualTo(47);
		}

		@Test
		@DisplayName("남은 수량까지 체결되면 차수의 체결가는 전체 평균이다")
		void averagesAllFillsOfPhase() {
			Position done = Position.none().partlyBought(price(10_000), 10, 40).bought(price(11_000), 40);

			assertThat(done.buysDone()).isEqualTo(1);
			assertThat(done.quantity()).isEqualTo(50);
			assertThat(done.lastBuyPrice()).isEqualByComparingTo("10800");
			assertThat(done.unfinished()).isNull();
		}

		@Test
		@DisplayName("매도도 남은 수량만 팔고, 여러 번 취소돼도 이어진다")
		void ordersOnlyRemainingOfSell() {
			Position partly = Position.none().bought(price(10_000), 50).bought(price(9_000), 50)
				.partlySold(price(12_000), 20, 30, TODAY)
				.partlySold(price(13_000), 20, 10, TODAY);

			assertThat(decide(quote(12_000, 5_000, 12_000), partly).quantity()).isEqualTo(10);
			Position done = partly.sold(price(14_000), 10, TODAY);
			assertThat(done.sellsDone()).isEqualTo(1);
			assertThat(done.quantity()).isEqualTo(50);
			assertThat(done.firstSellPrice()).isEqualByComparingTo("12800");
		}

		@Test
		@DisplayName("손절이 일부만 체결되면 차수는 그대로 두고 남은 전부를 다시 판단한다")
		void keepsPhasesAfterPartialStopLoss() {
			SellPlan stopLoss = new SellPlan(sellPlan.phases(), percent("5"), Optional.of(percent("20")));
			Position left = Position.none().bought(price(10_000), 50).liquidated(20, TODAY);

			assertThat(left.sellsDone()).isZero();
			assertThat(strategy.decide(quote(8_000, 0, 8_000), left, buyPlan, stopLoss, TODAY).quantity())
				.isEqualTo(30);
			assertThat(left.liquidated(30, TODAY).closedOn()).isEqualTo(TODAY);
		}
	}

	@Test
	@DisplayName("명세의 전체 예시를 시세 순서대로 재생하면 같은 판단이 나온다")
	void replaysSpecExample() {
		// 1차 매수 조건을 충족하도록 전일 종가를 9,700원으로 둔다
		Position position = Position.none();
		long[][] ticks = { { 10_000, 1_000, 9_900 }, { 9_001, 0, 10_000 }, { 9_000, 0, 9_001 }, { 12_000, 5_000, 11_900 },
				{ 13_200, 0, 12_000 } };
		StringBuilder history = new StringBuilder();
		for (long[] tick : ticks) {
			Quote quote = new Quote(tick[0], 9_700, 10, Optional.of(new Quote.Minute(tick[1], tick[2])));
			Decision decision = decide(quote, position);
			history.append("%s %d차 %d주\n".formatted(decision.type(), decision.phase(), decision.quantity()));
			position = switch (decision.type()) {
				case WAIT -> position;
				case BUY -> position.bought(price(tick[0]), decision.quantity());
				default -> position.sold(price(tick[0]), decision.quantity(), TODAY);
			};
		}

		assertThat(history.toString()).isEqualTo("""
				BUY 1차 50주
				WAIT 0차 0주
				BUY 2차 55주
				SELL 1차 52주
				SELL 2차 53주
				""");
		assertThat(position.quantity()).isZero();
		assertThat(position.closedOn()).isEqualTo(TODAY);
	}

	private Decision decide(Quote quote, Position position) {
		return strategy.decide(quote, position, buyPlan, sellPlan, TODAY);
	}

	private static Quote quote(long price, long minuteAmount, long previousMinuteClose) {
		return new Quote(price, PREVIOUS_CLOSE, 10, Optional.of(new Quote.Minute(minuteAmount, previousMinuteClose)));
	}

	private static BigDecimal percent(String value) {
		return new BigDecimal(value);
	}

	private static BigDecimal price(long value) {
		return BigDecimal.valueOf(value);
	}
}
