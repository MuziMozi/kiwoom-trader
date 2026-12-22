package com.kiwoom.trader.client;

/** 키움 호출 실패. 메시지에 요청 본문이나 토큰을 넣지 않는다. */
public class KiwoomApiException extends RuntimeException {

	public enum Reason {
		/** 호출 한도 초과 */
		RATE_LIMITED,
		/** 토큰이 만료되었거나 유효하지 않음 */
		INVALID_TOKEN,
		/** 응답을 받지 못했거나 읽을 수 없어 처리됐는지 알 수 없음 */
		UNCONFIRMED,
		/** 그 밖의 실패 */
		OTHER
	}

	private final Reason reason;

	public KiwoomApiException(String apiId, Reason reason, String detail) {
		super("키움 API 호출 실패 [" + apiId + "] " + detail);
		this.reason = reason;
	}

	public Reason getReason() {
		return reason;
	}
}
