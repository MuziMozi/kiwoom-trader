package com.kiwoom.trader.realtime;

import java.time.LocalDateTime;

/**
 * 한 종목의 진행 중인 1분 거래.
 * @param minute 구간이 시작한 시각
 * @param previousClose 이전 구간의 마지막 체결가
 */
public record MinuteTurnover(String stockCode, LocalDateTime minute, long volume, long price, long previousClose) {

	public long amount() {
		return Math.multiplyExact(volume, price);
	}
}
