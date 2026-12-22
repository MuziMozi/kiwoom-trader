package com.kiwoom.trader.client;

import java.math.BigDecimal;

import com.kiwoom.trader.client.KiwoomApiException.Reason;

/** 키움이 문자열로 보내는 숫자와 종목코드를 읽는다. 값이 없거나 이상하면 0으로 넘기지 않고 실패시킨다. */
public final class KiwoomValues {

	private KiwoomValues() {
	}

	public static long parseAmount(String apiId, String field, String value) {
		try {
			return Long.parseLong(normalizeSign(value));
		}
		catch (NumberFormatException e) {
			throw unreadable(apiId, field);
		}
	}

	static BigDecimal parseRate(String apiId, String field, String value) {
		try {
			return new BigDecimal(normalizeSign(value));
		}
		catch (NumberFormatException e) {
			throw unreadable(apiId, field);
		}
	}

	/** "A005930" 이나 "005930_AL" 처럼 붙는 구분자를 떼고 6자리 코드만 남긴다. */
	public static String parseStockCode(String value) {
		String code = value.strip();
		int suffix = code.indexOf('_');
		if (suffix >= 0) {
			code = code.substring(0, suffix);
		}
		return code.length() == 7 ? code.substring(1) : code;
	}

	/** 음수가 "--123" 으로 오는 경우가 있다. */
	private static String normalizeSign(String value) {
		String text = value.strip();
		return text.startsWith("--") ? text.substring(1) : text;
	}

	private static KiwoomApiException unreadable(String apiId, String field) {
		return new KiwoomApiException(apiId, Reason.OTHER, "응답 필드를 읽지 못했습니다: " + field);
	}
}
