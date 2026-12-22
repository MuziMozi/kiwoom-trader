package com.kiwoom.trader.strategy;

import java.math.BigDecimal;
import java.util.List;

/**
 * 종목별 분할 매수 설정.
 * @param budget 전체 매수금액(원). 0이면 사지 않는다
 */
public record BuyPlan(long budget, List<Phase> phases) {

	public BuyPlan {
		if (budget < 0) {
			throw new IllegalArgumentException("매수금액은 0원 이상이어야 합니다");
		}
		phases = Phase.validate(phases);
		if (phases.stream()
			.skip(1)
			.anyMatch(phase -> phase.condition().compareTo(Percent.HUNDRED) >= 0)) {
			throw new IllegalArgumentException("하락 조건은 100%보다 작아야 합니다");
		}
	}

	long quantity(int phaseIndex, long price) {
		return BigDecimal.valueOf(budget)
			.multiply(phases.get(phaseIndex).ratio())
			.divideToIntegralValue(BigDecimal.valueOf(price).multiply(Percent.HUNDRED))
			.longValueExact();
	}
}
