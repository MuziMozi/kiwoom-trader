package com.kiwoom.trader.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Consumer;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 요청 하나를 보내고 응답을 성공과 실패로 나눈다. 재시도는 하지 않는다. */
class KiwoomHttp {

	private static final MediaType JSON_UTF8 = new MediaType("application", "json", StandardCharsets.UTF_8);

	private static final int NO_RETURN_CODE = -1;

	private final RestClient restClient;
	private final JsonMapper jsonMapper;
	private final RateLimiter rateLimiter;

	KiwoomHttp(RestClient restClient, JsonMapper jsonMapper, RateLimiter rateLimiter) {
		this.restClient = restClient;
		this.jsonMapper = jsonMapper;
		this.rateLimiter = rateLimiter;
	}

	record Response(HttpHeaders headers, JsonNode body) {
	}

	Response post(String apiId, String path, Consumer<HttpHeaders> headers, Map<String, String> body) {
		rateLimiter.acquire(apiId);
		try {
			return restClient.post()
				.uri(path)
				.contentType(JSON_UTF8)
				.header("api-id", apiId)
				.headers(headers)
				.body(jsonMapper.writeValueAsString(body))
				.exchange((request, response) -> read(apiId, response));
		}
		catch (ResourceAccessException e) {
			throw new KiwoomApiException(apiId, Reason.UNCONFIRMED, "서버의 응답을 받지 못했습니다");
		}
	}

	private Response read(String apiId, ClientHttpResponse response) throws IOException {
		int status = response.getStatusCode().value();
		JsonNode body = parse(response.getBody().readAllBytes());
		int returnCode = body == null ? NO_RETURN_CODE : body.path("return_code").asInt(NO_RETURN_CODE);
		if (response.getStatusCode().is2xxSuccessful() && returnCode == 0) {
			return new Response(response.getHeaders(), body);
		}
		String message = body == null ? "JSON 이 아닌 응답" : body.path("return_msg").asString("");
		throw new KiwoomApiException(apiId, reason(status, returnCode, message),
				"HTTP " + status + ", return_code=" + returnCode + ", " + message);
	}

	/** 점검 중에는 JSON 대신 HTML 이 올 수 있다. 본문은 로그에 남기지 않는다. */
	private JsonNode parse(byte[] bytes) {
		try {
			JsonNode node = jsonMapper.readTree(bytes);
			return node != null && node.isObject() ? node : null;
		}
		catch (JacksonException e) {
			return null;
		}
	}

	/** 상세 코드는 return_msg 안에 "[8005:...]" 형태로 올 수 있다. */
	private static Reason reason(int status, int returnCode, String message) {
		if (status == 429 || returnCode == 5 || (returnCode >= 1700 && returnCode <= 1702)
				|| message.contains("[1700:") || message.contains("[1701:") || message.contains("[1702:")) {
			return Reason.RATE_LIMITED;
		}
		if (status == 401 || returnCode == 8005 || message.contains("[8005:")) {
			return Reason.INVALID_TOKEN;
		}
		if (status >= 500 || returnCode == NO_RETURN_CODE) {
			return Reason.UNCONFIRMED;
		}
		return Reason.OTHER;
	}
}
