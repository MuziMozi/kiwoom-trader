package com.kiwoom.trader.order;

/**
 * 사용자가 정한 매수 한도(원). 매도에는 적용하지 않는다.
 * @param perOrder 한 번의 주문
 * @param perDay 하루 매수 합계
 */
public record BuyLimits(long perOrder, long perDay) {

	public BuyLimits {
		if (perOrder <= 0 || perDay <= 0) {
			throw new IllegalArgumentException("매수 한도는 0원보다 커야 합니다");
		}
		if (perOrder > perDay) {
			throw new IllegalArgumentException("한 번의 한도는 하루 한도보다 클 수 없습니다");
		}
	}
}
