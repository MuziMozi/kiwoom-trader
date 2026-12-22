package com.kiwoom.trader.client;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import tools.jackson.databind.JsonNode;

/**
 * 시장가 주문(kt10000, kt10001), 취소(kt10003), 미체결(ka10075)과 체결(ka10076) 조회.
 * 주문과 취소는 한 번만 보낸다. 실패 이유가 UNCONFIRMED 면 접수됐을 수도 있다.
 */
public class KiwoomOrderClient {

	private static final String BUY = "kt10000";
	private static final String SELL = "kt10001";
	private static final String CANCEL = "kt10003";
	private static final String OPEN_ORDERS = "ka10075";
	private static final String FILLS = "ka10076";

	private static final String ORDER_PATH = "/api/dostk/ordr";
	private static final String ACCOUNT_PATH = "/api/dostk/acnt";

	private final KiwoomHttp http;
	private final KiwoomQueryClient queryClient;
	private final KiwoomTokenProvider tokenProvider;

	KiwoomOrderClient(KiwoomHttp http, KiwoomQueryClient queryClient, KiwoomTokenProvider tokenProvider) {
		this.http = http;
		this.queryClient = queryClient;
		this.tokenProvider = tokenProvider;
	}

	/** 체결 한 줄. remaining 은 그 시점의 미체결 수량이다. */
	public record Fill(String orderNumber, String stockCode, long price, long quantity, long remaining) {
	}

	/** @return 주문번호. 접수됐다는 뜻이며 체결은 아니다 */
	public String buyAtMarket(String stockCode, long quantity) {
		return orderAtMarket(BUY, stockCode, quantity);
	}

	/** @return 주문번호. 접수됐다는 뜻이며 체결은 아니다 */
	public String sellAtMarket(String stockCode, long quantity) {
		return orderAtMarket(SELL, stockCode, quantity);
	}

	/** 남은 수량을 모두 취소한다. */
	public void cancelRemaining(String orderNumber, String stockCode) {
		send(CANCEL, Map.of("dmst_stex_tp", "KRX", "orig_ord_no", orderNumber, "stk_cd", stockCode,
				// 0 은 남은 수량 전부를 뜻한다
				"cncl_qty", "0"));
	}

	/** @return 오늘 아직 다 체결되지 않은 주문의 번호 */
	public List<String> openOrderNumbers() {
		return queryClient
			.queryAll(OPEN_ORDERS, ACCOUNT_PATH, Map.of("all_stk_tp", "0", "trde_tp", "0", "stex_tp", "1"))
			.stream()
			.flatMap(page -> rows(OPEN_ORDERS, page, "oso"))
			.map(row -> text(row, "ord_no"))
			.toList();
	}

	/** @return 오늘의 체결 */
	public List<Fill> fills() {
		return queryClient.queryAll(FILLS, ACCOUNT_PATH, Map.of("qry_tp", "0", "sell_tp", "0", "stex_tp", "1"))
			.stream()
			.flatMap(page -> rows(FILLS, page, "cntr"))
			.map(row -> new Fill(text(row, "ord_no"), KiwoomValues.parseStockCode(text(row, "stk_cd")),
					Math.abs(amount(row, "cntr_pric")), amount(row, "cntr_qty"), amount(row, "oso_qty")))
			.toList();
	}

	private String orderAtMarket(String apiId, String stockCode, long quantity) {
		if (quantity <= 0) {
			throw new IllegalArgumentException("주문 수량은 1주 이상이어야 합니다");
		}
		JsonNode response = send(apiId, Map.of("dmst_stex_tp", "KRX", "stk_cd", stockCode,
				"ord_qty", Long.toString(quantity), "ord_uv", "", "trde_tp", "3"));
		String orderNumber = text(response, "ord_no");
		if (orderNumber.isBlank()) {
			throw new KiwoomApiException(apiId, Reason.UNCONFIRMED, "접수 응답에 주문번호가 없습니다");
		}
		return orderNumber;
	}

	private JsonNode send(String apiId, Map<String, String> body) {
		String token = tokenBeforeOrder(apiId);
		try {
			return http.post(apiId, ORDER_PATH, headers -> {
				headers.setBearerAuth(token);
				headers.set("cont-yn", "N");
				headers.set("next-key", "");
			}, body).body();
		}
		catch (KiwoomApiException e) {
			if (e.getReason() == Reason.INVALID_TOKEN) {
				tokenProvider.invalidate(token);
			}
			throw e;
		}
	}

	/** 토큰을 못 받았으면 주문은 나가지 않은 것이 확실하므로 UNCONFIRMED 로 두지 않는다. */
	private String tokenBeforeOrder(String apiId) {
		try {
			return tokenProvider.getToken();
		}
		catch (KiwoomApiException e) {
			throw new KiwoomApiException(apiId, Reason.OTHER, "토큰이 없어 보내지 않았습니다: " + e.getMessage());
		}
	}

	/** 목록 자체가 없으면 빈 목록으로 보지 않는다. 주문이 사라진 것으로 잘못 판단할 수 있다. */
	private static Stream<JsonNode> rows(String apiId, JsonNode page, String field) {
		JsonNode list = page.path(field);
		if (!list.isArray()) {
			throw new KiwoomApiException(apiId, Reason.OTHER, "응답에 목록이 없습니다: " + field);
		}
		return list.valueStream().filter(row -> !text(row, "ord_no").isBlank());
	}

	private static long amount(JsonNode node, String field) {
		return KiwoomValues.parseAmount(FILLS, field, text(node, field));
	}

	private static String text(JsonNode node, String field) {
		return node.path(field).asString("");
	}
}
