package com.kiwoom.trader.strategy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 종목별 분할 매도 설정.
 * @param trailingStop 1차 매도 체결가에서 이만큼(%) 내리면 전부 판다
 * @param stopLoss 평균 매수가에서 이만큼(%) 내리면 전부 판다. 비어 있으면 손절하지 않는다
 */
public record SellPlan(List<Phase> phases, BigDecimal trailingStop, Optional<BigDecimal> stopLoss) {

	public SellPlan {
		phases = Phase.validate(phases);
		requirePercent(trailingStop, "트레일링 스탑");
		stopLoss.ifPresent(percent -> requirePercent(percent, "손절"));
	}

	private static void requirePercent(BigDecimal percent, String name) {
		if (percent.signum() <= 0 || percent.compareTo(Percent.HUNDRED) >= 0) {
			throw new IllegalArgumentException(name + " 비율은 0%보다 크고 100%보다 작아야 합니다");
		}
	}

	/** 마지막 차수는 남은 수량을 모두 판다. 그 전 차수는 1주 미만을 버리되 적어도 1주는 판다. */
	long quantity(int phaseIndex, Position position) {
		if (phaseIndex == phases.size() - 1) {
			return position.quantity();
		}
		if (position.remainingToOrder(false) > 0) {
			return Math.min(position.remainingToOrder(false), position.quantity());
		}
		long quantity = BigDecimal.valueOf(position.boughtQuantity())
			.multiply(phases.get(phaseIndex).ratio())
			.divideToIntegralValue(Percent.HUNDRED)
			.longValueExact();
		return Math.min(Math.max(quantity, 1), position.quantity());
	}
}
