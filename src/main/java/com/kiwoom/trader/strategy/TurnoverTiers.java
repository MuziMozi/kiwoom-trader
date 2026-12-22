package com.kiwoom.trader.strategy;

import java.util.List;

/** 시가총액 구간별로 필요한 1분 거래금액. */
public record TurnoverTiers(List<Tier> tiers) {

	/**
	 * @param marketCapFrom 구간의 시작 시가총액(억원). 이 값부터 다음 구간 전까지 적용한다
	 * @param amount 필요한 1분 거래금액(원)
	 */
	public record Tier(long marketCapFrom, long amount) {
	}

	public TurnoverTiers {
		tiers = List.copyOf(tiers);
		if (tiers.isEmpty() || tiers.get(0).marketCapFrom() != 0) {
			throw new IllegalArgumentException("첫 구간은 시가총액 0에서 시작해야 합니다");
		}
		for (int i = 0; i < tiers.size(); i++) {
			if (tiers.get(i).amount() <= 0) {
				throw new IllegalArgumentException("거래금액 기준은 0보다 커야 합니다");
			}
			if (i > 0 && tiers.get(i).marketCapFrom() <= tiers.get(i - 1).marketCapFrom()) {
				throw new IllegalArgumentException("시가총액 구간은 작은 것부터 적어야 합니다");
			}
		}
	}

	long amountFor(long marketCap) {
		long amount = tiers.get(0).amount();
		for (Tier tier : tiers) {
			if (tier.marketCapFrom() <= marketCap) {
				amount = tier.amount();
			}
		}
		return amount;
	}
}
