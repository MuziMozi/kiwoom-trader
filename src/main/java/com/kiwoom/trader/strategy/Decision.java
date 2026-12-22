package com.kiwoom.trader.strategy;

/**
 * 판단 결과. 주문은 모두 시장가다.
 * @param phase 매수나 매도의 차수. 1부터 시작하고, 기다리거나 전부 팔 때는 0
 * @param reason 판단에 쓴 값과 조건. 로그에 남긴다
 */
public record Decision(Type type, int phase, long quantity, String reason) {

	public enum Type {
		/** 기다림 */
		WAIT,
		/** 매수 */
		BUY,
		/** 차수에 따른 매도 */
		SELL,
		/** 트레일링 스탑으로 전부 매도 */
		TRAILING_STOP,
		/** 손절로 전부 매도 */
		STOP_LOSS
	}

	static Decision waitFor(String reason) {
		return new Decision(Type.WAIT, 0, 0, reason);
	}
}
