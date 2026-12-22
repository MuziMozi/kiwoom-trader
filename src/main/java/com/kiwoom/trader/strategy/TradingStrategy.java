package com.kiwoom.trader.strategy;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.kiwoom.trader.strategy.Decision.Type;

/** 한 종목을 살지, 팔지, 기다릴지 정한다. 규칙은 docs/spec/trading-rules.md 에 있다. */
public class TradingStrategy {

	private final TradingThresholds thresholds;

	public TradingStrategy(TradingThresholds thresholds) {
		this.thresholds = thresholds;
	}

	public Decision decide(Quote quote, Position position, BuyPlan buyPlan, SellPlan sellPlan, LocalDate today) {
		if (!position.isHolding()) {
			if (today.equals(position.closedOn())) {
				return Decision.waitFor("오늘 전량 매도한 종목");
			}
			return firstBuy(quote, position, buyPlan);
		}
		if (sellPlan.stopLoss().isPresent() && position.isBelowAverageBy(quote.price(), sellPlan.stopLoss().get())) {
			return new Decision(Type.STOP_LOSS, 0, position.quantity(), "현재가 %d원이 평균 매수가 %s원보다 %s%% 이상 낮음"
				.formatted(quote.price(), position.averageBuyPrice(), sellPlan.stopLoss().get()));
		}
		if (position.sellsDone() > 0) {
			return nextSell(quote, position, sellPlan);
		}
		if (position.buysDone() == 0) {
			return firstBuy(quote, position, buyPlan);
		}
		if (position.buysDone() < buyPlan.phases().size()) {
			return nextBuy(quote, position, buyPlan);
		}
		return firstSell(quote, position, sellPlan);
	}

	private Decision firstBuy(Quote quote, Position position, BuyPlan plan) {
		BigDecimal previousDayClose = BigDecimal.valueOf(quote.previousDayClose());
		if (plan.budget() == 0) {
			return Decision.waitFor("매수금액이 설정되지 않음");
		}
		if (!Percent.isUpBy(quote.price(), previousDayClose, thresholds.buyRiseMin())
				|| !Percent.isUpAtMost(quote.price(), previousDayClose, thresholds.buyRiseMax())) {
			return Decision.waitFor("전일 종가 대비 상승률이 매수 범위 밖");
		}
		if (quote.minute().isEmpty()) {
			return Decision.waitFor("1분 거래금액을 아직 알 수 없음");
		}
		Quote.Minute minute = quote.minute().get();
		long required = thresholds.buyTurnover().amountFor(quote.marketCap());
		if (minute.amount() < required) {
			return Decision.waitFor("1분 거래금액이 매수 기준보다 적음");
		}
		if (!Percent.isUpBy(quote.price(), BigDecimal.valueOf(minute.previousClose()), thresholds.buyMinuteRise())) {
			return Decision.waitFor("직전 1분 종가 대비 상승률이 기준보다 낮음");
		}
		return buy(quote, position, plan, 0, "현재가 %d원, 전일 종가 %d원, 1분 거래금액 %d원, 직전 1분 종가 %d원".formatted(quote.price(),
				quote.previousDayClose(), minute.amount(), minute.previousClose()));
	}

	private Decision nextBuy(Quote quote, Position position, BuyPlan plan) {
		int index = position.buysDone();
		BigDecimal drop = plan.phases().get(index).condition();
		if (!Percent.isDownBy(quote.price(), position.lastBuyPrice(), drop)) {
			return Decision.waitFor("%d차 매수가까지 내리지 않음".formatted(index + 1));
		}
		return buy(quote, position, plan, index, "현재가 %d원이 직전 매수 체결가 %s원보다 %s%% 이상 낮음".formatted(quote.price(),
				position.lastBuyPrice().toPlainString(), drop));
	}

	private static Decision buy(Quote quote, Position position, BuyPlan plan, int index, String reason) {
		long remaining = position.remainingToOrder(true);
		long quantity = remaining > 0 ? remaining : plan.quantity(index, quote.price());
		if (quantity == 0) {
			return Decision.waitFor("%d차 매수금액이 1주 가격보다 적음".formatted(index + 1));
		}
		return new Decision(Type.BUY, index + 1, quantity, reason);
	}

	private Decision firstSell(Quote quote, Position position, SellPlan plan) {
		if (!Percent.isUpBy(quote.price(), BigDecimal.valueOf(quote.previousDayClose()), thresholds.sellRise())) {
			return Decision.waitFor("전일 종가 대비 상승률이 매도 기준보다 낮음");
		}
		if (quote.minute().isEmpty()) {
			return Decision.waitFor("1분 거래금액을 아직 알 수 없음");
		}
		long amount = quote.minute().get().amount();
		if (amount < thresholds.sellTurnover().amountFor(quote.marketCap())) {
			return Decision.waitFor("1분 거래금액이 매도 기준보다 적음");
		}
		return new Decision(Type.SELL, 1, plan.quantity(0, position), "현재가 %d원, 전일 종가 %d원, 1분 거래금액 %d원"
			.formatted(quote.price(), quote.previousDayClose(), amount));
	}

	private Decision nextSell(Quote quote, Position position, SellPlan plan) {
		if (Percent.isDownBy(quote.price(), position.firstSellPrice(), plan.trailingStop())) {
			return new Decision(Type.TRAILING_STOP, 0, position.quantity(), "현재가 %d원이 1차 매도 체결가 %s원보다 %s%% 이상 낮음"
				.formatted(quote.price(), position.firstSellPrice().toPlainString(), plan.trailingStop()));
		}
		int index = position.sellsDone();
		if (index >= plan.phases().size()) {
			return Decision.waitFor("남은 매도 차수가 없어 트레일링 스탑만 기다림");
		}
		BigDecimal rise = plan.phases().get(index).condition();
		if (!Percent.isUpBy(quote.price(), position.lastSellPrice(), rise)) {
			return Decision.waitFor("%d차 매도가까지 오르지 않음".formatted(index + 1));
		}
		return new Decision(Type.SELL, index + 1, plan.quantity(index, position), "현재가 %d원이 직전 매도 체결가 %s원보다 %s%% 이상 높음"
			.formatted(quote.price(), position.lastSellPrice().toPlainString(), rise));
	}
}
