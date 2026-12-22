package com.kiwoom.trader.strategy;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import com.kiwoom.trader.strategy.TurnoverTiers.Tier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlanTests {

	@Test
	@DisplayName("비율의 합이 100%가 아니면 거절한다")
	void rejectsRatioNotHundred() {
		assertThatThrownBy(() -> new BuyPlan(1, List.of(Phase.first("50"), Phase.next("49.9", "3"))))
			.hasMessageContaining("100%");
	}

	@Test
	@DisplayName("2차부터 조건이 없으면 거절한다")
	void rejectsMissingCondition() {
		assertThatThrownBy(() -> new BuyPlan(1, List.of(Phase.first("50"), Phase.first("50"))))
			.hasMessageContaining("조건");
	}

	@Test
	@DisplayName("차수가 없거나 10차를 넘으면 거절한다")
	void rejectsPhaseCount() {
		assertThatThrownBy(() -> new BuyPlan(1, List.of())).hasMessageContaining("차수");
		assertThatThrownBy(() -> new BuyPlan(1, Collections.nCopies(11, Phase.next("9", "1")))).hasMessageContaining("차수");
	}

	@Test
	@DisplayName("손절과 트레일링 스탑 비율은 0%와 100% 사이여야 한다")
	void rejectsInvalidStops() {
		List<Phase> phases = List.of(Phase.first("100"));

		assertThatThrownBy(() -> new SellPlan(phases, BigDecimal.ZERO, Optional.empty())).hasMessageContaining("트레일링");
		assertThatThrownBy(() -> new SellPlan(phases, BigDecimal.ONE, Optional.of(new BigDecimal("100"))))
			.hasMessageContaining("손절");
	}

	@Test
	@DisplayName("시가총액 구간의 순서가 틀리면 거절한다")
	void rejectsUnorderedTiers() {
		assertThatThrownBy(() -> new TurnoverTiers(List.of(new Tier(1, 1)))).hasMessageContaining("0에서");
		assertThatThrownBy(() -> new TurnoverTiers(List.of(new Tier(0, 1), new Tier(5, 1), new Tier(5, 2))))
			.hasMessageContaining("작은 것부터");
	}
}
