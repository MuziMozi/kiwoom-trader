package com.kiwoom.trader.client;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class KiwoomChartClientTests {

	private final JsonMapper jsonMapper = JsonMapper.builder().build();
	private final List<String> remainingPages = new ArrayList<>();
	private final KiwoomChartClient client = new KiwoomChartClient(new KiwoomQueryClient(null, null, null) {

		@Override
		List<JsonNode> queryWhile(String apiId, String path, Map<String, String> body, Predicate<JsonNode> needsMore) {
			assertThat(body).containsEntry("stk_cd", "000001").containsEntry("tic_scope", "1");
			List<JsonNode> pages = new ArrayList<>();
			do {
				pages.add(jsonMapper.readTree(remainingPages.remove(0)));
			}
			while (!remainingPages.isEmpty() && needsMore.test(pages.get(pages.size() - 1)));
			return pages;
		}
	});

	@Test
	@DisplayName("그날의 1분봉만 읽고, 전날이 나오면 더 조회하지 않는다")
	void readsOneDay() {
		remainingPages.add(page(row("20261223100100", "-10100", "200")));
		remainingPages.add(page(row("20261223100000", "+10000", "300") + "," + row("20261222153000", "9900", "50")));
		remainingPages.add(page(row("20261222152900", "9900", "50")));

		List<MinuteBar> bars = client.getMinuteBars("000001", LocalDate.parse("2026-12-23"));

		assertThat(bars).containsExactly(new MinuteBar(LocalDateTime.parse("2026-12-23T10:01:00"), 10_100, 200),
				new MinuteBar(LocalDateTime.parse("2026-12-23T10:00:00"), 10_000, 300));
		assertThat(remainingPages).hasSize(1);
	}

	private static String page(String rows) {
		return "{\"stk_min_pole_chart_qry\":[" + rows + "]}";
	}

	private static String row(String time, String price, String volume) {
		return "{\"cntr_tm\":\"%s\",\"cur_prc\":\"%s\",\"trde_qty\":\"%s\"}".formatted(time, price, volume);
	}
}
