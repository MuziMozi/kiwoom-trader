package com.kiwoom.trader.trading;

import java.math.BigDecimal;

import com.kiwoom.trader.strategy.Phase;
import jakarta.persistence.Embeddable;

/** 분할 매매 한 차수의 저장 형태. */
@Embeddable
class PhaseSetting {

	private BigDecimal ratio;
	private BigDecimal movePercent;

	protected PhaseSetting() {
	}

	PhaseSetting(Phase phase) {
		this.ratio = phase.ratio();
		this.movePercent = phase.condition();
	}

	Phase toPhase() {
		return new Phase(ratio, movePercent);
	}
}
