package com.kiwoom.trader.trading;

import com.kiwoom.trader.strategy.Decision;

/** 매매를 다시 시작하면 바로 나갈 주문. */
public record PendingOrder(String stockCode, String stockName, Decision decision, long price) {

	/** 가격이 조금 움직여 수량이 달라져도 같은 종류, 같은 차수면 사용자가 확인한 주문으로 본다. */
	boolean isSameOrder(PendingOrder other) {
		return stockCode.equals(other.stockCode) && decision.type() == other.decision.type()
				&& decision.phase() == other.decision.phase();
	}
}
