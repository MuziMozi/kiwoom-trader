package com.kiwoom.trader.strategy;

import java.math.BigDecimal;

/** 비율 비교. 나눗셈을 하지 않아 반올림 오차가 없다. */
final class Percent {

	static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	private Percent() {
	}

	/** price 가 base 보다 percent % 이상 높은가 */
	static boolean isUpBy(long price, BigDecimal base, BigDecimal percent) {
		return compare(price, base, HUNDRED.add(percent)) >= 0;
	}

	/** price 가 base 보다 percent % 이상 낮은가 */
	static boolean isDownBy(long price, BigDecimal base, BigDecimal percent) {
		return compare(price, base, HUNDRED.subtract(percent)) <= 0;
	}

	/** price 가 base 보다 percent % 를 넘지 않게 높은가 */
	static boolean isUpAtMost(long price, BigDecimal base, BigDecimal percent) {
		return compare(price, base, HUNDRED.add(percent)) <= 0;
	}

	private static int compare(long price, BigDecimal base, BigDecimal percentOfBase) {
		return BigDecimal.valueOf(price).multiply(HUNDRED).compareTo(base.multiply(percentOfBase));
	}
}
