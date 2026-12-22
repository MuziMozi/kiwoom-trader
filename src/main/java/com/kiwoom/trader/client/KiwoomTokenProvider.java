package com.kiwoom.trader.client;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import tools.jackson.databind.JsonNode;

/** 접근 토큰을 발급받아 메모리에만 보관하고, 만료 전에 새로 받는다. */
public class KiwoomTokenProvider {

	static final String API_ID = "au10001";

	private static final Duration REFRESH_BEFORE = Duration.ofMinutes(5);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final DateTimeFormatter EXPIRES_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

	private final KiwoomHttp http;
	private final KiwoomProperties properties;
	private final Clock clock;

	private String token;
	private Instant expiresAt;

	KiwoomTokenProvider(KiwoomHttp http, KiwoomProperties properties, Clock clock) {
		this.http = http;
		this.properties = properties;
		this.clock = clock;
	}

	public synchronized String getToken() {
		if (token == null || !clock.instant().isBefore(expiresAt.minus(REFRESH_BEFORE))) {
			issue();
		}
		return token;
	}

	/** 서버가 거절한 토큰을 버린다. 그 사이 다른 스레드가 새로 받은 토큰은 유지한다. */
	public synchronized void invalidate(String rejectedToken) {
		if (rejectedToken.equals(token)) {
			token = null;
		}
	}

	private void issue() {
		if (!properties.hasKeys()) {
			throw new KiwoomApiException(API_ID, Reason.OTHER,
					".env 에 KIWOOM_APP_KEY 와 KIWOOM_SECRET_KEY 를 넣어 주세요");
		}
		JsonNode body = http.post(API_ID, "/oauth2/token", headers -> { },
				Map.of("grant_type", "client_credentials",
						"appkey", properties.appKey(),
						"secretkey", properties.secretKey()))
			.body();
		String newToken = body.path("token").asString("");
		if (newToken.isBlank()) {
			throw new KiwoomApiException(API_ID, Reason.OTHER, "응답에 토큰이 없습니다");
		}
		expiresAt = parseExpiry(body.path("expires_dt").asString(""));
		token = newToken;
	}

	private static Instant parseExpiry(String value) {
		try {
			return LocalDateTime.parse(value, EXPIRES_FORMAT).atZone(KST).toInstant();
		}
		catch (DateTimeException e) {
			throw new KiwoomApiException(API_ID, Reason.OTHER, "토큰 만료 시각을 읽지 못했습니다");
		}
	}
}
