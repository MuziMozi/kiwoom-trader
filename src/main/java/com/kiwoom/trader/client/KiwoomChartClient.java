package com.kiwoom.trader.client;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import tools.jackson.databind.JsonNode;

/** 주식분봉차트조회요청(ka10080). */
public class KiwoomChartClient {

	private static final String API_ID = "ka10080";
	private static final String ROWS = "stk_min_pole_chart_qry";
	private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

	private final KiwoomQueryClient queryClient;

	KiwoomChartClient(KiwoomQueryClient queryClient) {
		this.queryClient = queryClient;
	}

	/** 하루치 1분봉. 최근 것부터 오므로 그 전날이 나올 때까지만 조회한다. */
	public List<MinuteBar> getMinuteBars(String stockCode, LocalDate date) {
		return queryClient
			.queryWhile(API_ID, "/api/dostk/chart", Map.of("stk_cd", stockCode, "tic_scope", "1", "upd_stkpc_tp", "1"),
					page -> !bars(page).isEmpty()
							&& bars(page).stream().noneMatch(bar -> bar.time().toLocalDate().isBefore(date)))
			.stream()
			.flatMap(page -> bars(page).stream())
			.filter(bar -> bar.time().toLocalDate().equals(date))
			.toList();
	}

	private static List<MinuteBar> bars(JsonNode page) {
		return page.path(ROWS)
			.valueStream()
			.filter(row -> !text(row, "cntr_tm").isBlank())
			.map(row -> new MinuteBar(time(text(row, "cntr_tm")),
					// 시세 필드의 부호는 음수가 아니라 등락 방향을 뜻한다
					Math.abs(KiwoomValues.parseAmount(API_ID, "cur_prc", text(row, "cur_prc"))),
					KiwoomValues.parseAmount(API_ID, "trde_qty", text(row, "trde_qty"))))
			.toList();
	}

	private static LocalDateTime time(String value) {
		try {
			return LocalDateTime.parse(value, TIME_FORMAT);
		}
		catch (DateTimeException e) {
			throw new KiwoomApiException(API_ID, Reason.OTHER, "응답 필드를 읽지 못했습니다: cntr_tm");
		}
	}

	private static String text(JsonNode node, String field) {
		return node.path(field).asString("");
	}
}
