package com.kiwoom.trader.order;

/** 주문을 시도한 결과. ACCEPTED 도 체결을 뜻하지 않는다. */
public record OrderResult(Type type, String message) {

	public enum Type {
		ACCEPTED,
		/** 안전장치에 걸려 보내지 않음 */
		BLOCKED,
		REJECTED,
		/** 접수됐는지 알 수 없음 */
		UNKNOWN
	}
}
