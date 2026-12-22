package com.kiwoom.trader.strategy;

import java.util.Optional;

/**
 * 판단에 쓰는 시세.
 * @param previousDayClose 전일 종가(원)
 * @param marketCap 전일 시가총액(억원)
 * @param minute 진행 중인 1분. 구간 전체를 지켜보지 못했으면 비어 있다
 */
public record Quote(long price, long previousDayClose, long marketCap, Optional<Minute> minute) {

	/**
	 * @param amount 1분 거래금액(원)
	 * @param previousClose 직전 1분 종가(원)
	 */
	public record Minute(long amount, long previousClose) {
	}

	public Quote {
		if (price <= 0 || previousDayClose <= 0 || marketCap < 0) {
			throw new IllegalArgumentException("시세가 올바르지 않습니다");
		}
	}
}
