package com.kiwoom.trader.client;

import java.util.List;
import java.util.Map;

import com.kiwoom.trader.client.AccountBalance.Holding;
import tools.jackson.databind.JsonNode;

/** 계좌평가잔고내역요청(kt00018). */
public class KiwoomAccountClient {

	private static final String API_ID = "kt00018";
	/** 같은 종목을 여러 번 샀어도 종목별로 합산해서 받는다. */
	private static final Map<String, String> REQUEST = Map.of("qry_tp", "1", "dmst_stex_tp", "KRX");

	private final KiwoomQueryClient queryClient;

	KiwoomAccountClient(KiwoomQueryClient queryClient) {
		this.queryClient = queryClient;
	}

	public AccountBalance getBalance() {
		List<JsonNode> pages = queryClient.queryAll(API_ID, "/api/dostk/acnt", REQUEST);
		JsonNode summary = pages.get(0);
		List<Holding> holdings = pages.stream()
			.flatMap(page -> page.path("acnt_evlt_remn_indv_tot").valueStream())
			.filter(row -> !row.path("stk_cd").asString("").isBlank())
			.map(KiwoomAccountClient::toHolding)
			.toList();
		return new AccountBalance(
				amount(summary, "tot_pur_amt"),
				amount(summary, "tot_evlt_amt"),
				amount(summary, "tot_evlt_pl"),
				KiwoomValues.parseRate(API_ID, "tot_prft_rt", text(summary, "tot_prft_rt")),
				holdings);
	}

	private static Holding toHolding(JsonNode row) {
		return new Holding(
				KiwoomValues.parseStockCode(text(row, "stk_cd")),
				text(row, "stk_nm"),
				amount(row, "rmnd_qty"),
				amount(row, "trde_able_qty"),
				amount(row, "pur_pric"),
				// 시세 필드의 부호는 음수가 아니라 등락 방향을 뜻한다
				Math.abs(amount(row, "cur_prc")),
				amount(row, "evltv_prft"),
				KiwoomValues.parseRate(API_ID, "prft_rt", text(row, "prft_rt")));
	}

	private static long amount(JsonNode node, String field) {
		return KiwoomValues.parseAmount(API_ID, field, text(node, field));
	}

	private static String text(JsonNode node, String field) {
		return node.path(field).asString("");
	}
}
