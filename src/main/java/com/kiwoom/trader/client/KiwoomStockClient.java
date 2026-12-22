package com.kiwoom.trader.client;

import java.util.Map;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import tools.jackson.databind.JsonNode;

/** 주식기본정보요청(ka10001). */
public class KiwoomStockClient {

	private static final String API_ID = "ka10001";
	/** 시가총액 단위 1억원 */
	private static final long WON_PER_UNIT = 100_000_000;

	private final KiwoomQueryClient queryClient;

	KiwoomStockClient(KiwoomQueryClient queryClient) {
		this.queryClient = queryClient;
	}

	public StockInfo getStock(String stockCode) {
		JsonNode body = queryClient.queryWhile(API_ID, "/api/dostk/stkinfo", Map.of("stk_cd", stockCode), page -> false)
			.get(0);
		// 시세 필드의 부호는 등락 방향이다
		long previousClose = Math.abs(amount(body, "base_pric"));
		if (previousClose == 0) {
			throw new KiwoomApiException(API_ID, Reason.OTHER, "기준가가 0입니다: " + stockCode);
		}
		return new StockInfo(stockCode, body.path("stk_nm").asString(""), previousClose,
				previousMarketCap(previousClose, amount(body, "flo_stk")));
	}

	/** 응답의 시가총액(mac)은 장중에 움직일 수 있어 전일 종가와 상장주식 수로 계산한다. */
	private static long previousMarketCap(long previousClose, long listedThousandShares) {
		return Math.multiplyExact(previousClose, listedThousandShares) * 1_000 / WON_PER_UNIT;
	}

	private static long amount(JsonNode body, String field) {
		return KiwoomValues.parseAmount(API_ID, field, body.path(field).asString(""));
	}
}
