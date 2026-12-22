package com.kiwoom.trader.client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import com.kiwoom.trader.client.KiwoomHttp.Response;
import tools.jackson.databind.JsonNode;

/**
 * 조회 전용 호출. 한도 초과와 토큰 만료 때 다시 시도하므로,
 * 두 번 실행되면 안 되는 주문에는 쓰지 않는다.
 */
class KiwoomQueryClient {

	private static final int MAX_ATTEMPTS = 4;
	private static final int MAX_PAGES = 50;
	private static final Duration FIRST_BACKOFF = Duration.ofSeconds(1);

	private final KiwoomHttp http;
	private final KiwoomTokenProvider tokenProvider;
	private final Sleeper sleeper;

	KiwoomQueryClient(KiwoomHttp http, KiwoomTokenProvider tokenProvider, Sleeper sleeper) {
		this.http = http;
		this.tokenProvider = tokenProvider;
		this.sleeper = sleeper;
	}

	/** 연속 조회를 끝까지 따라가 모든 페이지를 돌려준다. 중간에 실패하면 일부만 돌려주지 않고 예외를 던진다. */
	List<JsonNode> queryAll(String apiId, String path, Map<String, String> body) {
		return queryWhile(apiId, path, body, page -> true);
	}

	/** 받은 페이지를 보고 더 필요할 때만 다음 페이지를 조회한다. */
	List<JsonNode> queryWhile(String apiId, String path, Map<String, String> body, Predicate<JsonNode> needsMore) {
		List<JsonNode> pages = new ArrayList<>();
		Set<String> usedKeys = new HashSet<>();
		String nextKey = "";
		while (pages.size() < MAX_PAGES) {
			Response response = query(apiId, path, body, nextKey);
			pages.add(response.body());
			if (!"Y".equals(response.headers().getFirst("cont-yn")) || !needsMore.test(response.body())) {
				return pages;
			}
			nextKey = response.headers().getFirst("next-key");
			if (nextKey == null || nextKey.isBlank() || !usedKeys.add(nextKey)) {
				throw new KiwoomApiException(apiId, Reason.OTHER, "연속 조회 키가 없거나 반복됩니다");
			}
		}
		throw new KiwoomApiException(apiId, Reason.OTHER, "연속 조회가 " + MAX_PAGES + "페이지를 넘었습니다");
	}

	private Response query(String apiId, String path, Map<String, String> body, String nextKey) {
		boolean tokenRenewed = false;
		Duration backoff = FIRST_BACKOFF;
		for (int attempt = 1;; attempt++) {
			String token = tokenProvider.getToken();
			try {
				return http.post(apiId, path, headers -> {
					headers.setBearerAuth(token);
					headers.set("cont-yn", nextKey.isEmpty() ? "N" : "Y");
					headers.set("next-key", nextKey);
				}, body);
			}
			catch (KiwoomApiException e) {
				if (attempt == MAX_ATTEMPTS) {
					throw e;
				}
				if (e.getReason() == Reason.INVALID_TOKEN && !tokenRenewed) {
					tokenProvider.invalidate(token);
					tokenRenewed = true;
				}
				else if (e.getReason() == Reason.RATE_LIMITED) {
					sleeper.sleep(backoff);
					backoff = backoff.multipliedBy(2);
				}
				else {
					throw e;
				}
			}
		}
	}
}
