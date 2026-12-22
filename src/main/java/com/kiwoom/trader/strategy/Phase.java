package com.kiwoom.trader.strategy;

import java.math.BigDecimal;
import java.util.List;

/**
 * 분할 매수나 매도의 한 차수.
 * @param ratio 전체에서 차지하는 비율(%)
 * @param condition 직전 차수 체결가에서 움직여야 하는 비율(%). 1차는 null
 */
public record Phase(BigDecimal ratio, BigDecimal condition) {

	private static final int MAX_PHASES = 10;

	public static Phase first(String ratio) {
		return new Phase(new BigDecimal(ratio), null);
	}

	public static Phase next(String ratio, String condition) {
		return new Phase(new BigDecimal(ratio), new BigDecimal(condition));
	}

	static List<Phase> validate(List<Phase> phases) {
		if (phases.isEmpty() || phases.size() > MAX_PHASES) {
			throw new IllegalArgumentException("차수는 1차부터 " + MAX_PHASES + "차까지 설정할 수 있습니다");
		}
		if (phases.stream().anyMatch(phase -> phase.ratio().signum() <= 0)) {
			throw new IllegalArgumentException("비율은 0보다 커야 합니다");
		}
		BigDecimal total = phases.stream().map(Phase::ratio).reduce(BigDecimal.ZERO, BigDecimal::add);
		if (total.compareTo(Percent.HUNDRED) != 0) {
			throw new IllegalArgumentException("비율의 합을 100%로 맞춰 주세요");
		}
		if (phases.stream().skip(1).anyMatch(phase -> phase.condition() == null || phase.condition().signum() <= 0)) {
			throw new IllegalArgumentException("2차부터는 분할 조건을 입력해 주세요");
		}
		return List.copyOf(phases);
	}
}
