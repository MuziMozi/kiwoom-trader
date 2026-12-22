package com.kiwoom.trader.client;

import java.util.Map;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import tools.jackson.databind.JsonNode;

/** 주식기본정보요청(ka10001). */
public class KiwoomStockClient {

	private static final String API_ID = "ka10001";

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
		return new StockInfo(stockCode, body.path("stk_nm").asString(""), previousClose, amount(body, "mac"));
	}

	private static long amount(JsonNode body, String field) {
		return KiwoomValues.parseAmount(API_ID, field, body.path(field).asString(""));
	}
}
