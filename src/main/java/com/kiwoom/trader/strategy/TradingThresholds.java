package com.kiwoom.trader.strategy;

import java.math.BigDecimal;

/**
 * 모든 종목에 똑같이 적용하는 1차 매수와 1차 매도 기준. 실제 수치는 저장소에 올리지 않는다.
 * @param buyRiseMin 1차 매수: 전일 종가 대비 상승률의 아래 끝(%)
 * @param buyRiseMax 1차 매수: 전일 종가 대비 상승률의 위 끝(%)
 * @param buyMinuteRise 1차 매수: 직전 1분 종가 대비 상승률(%)
 * @param sellRise 1차 매도: 전일 종가 대비 상승률(%)
 */
public record TradingThresholds(BigDecimal buyRiseMin, BigDecimal buyRiseMax, BigDecimal buyMinuteRise,
		BigDecimal sellRise, TurnoverTiers buyTurnover, TurnoverTiers sellTurnover) {

	public TradingThresholds {
		if (buyRiseMin.compareTo(buyRiseMax) > 0) {
			throw new IllegalArgumentException("매수 상승률 범위의 아래 끝이 위 끝보다 큽니다");
		}
	}
}
