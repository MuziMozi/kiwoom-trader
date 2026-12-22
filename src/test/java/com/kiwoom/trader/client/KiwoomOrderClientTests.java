package com.kiwoom.trader.client;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import com.kiwoom.trader.client.KiwoomApiException.Reason;
import com.kiwoom.trader.client.KiwoomOrderClient.Fill;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 실제 키움 서버 대신 가짜 응답으로 확인한다. 기대한 횟수보다 더 부르면 실패한다. */
class KiwoomOrderClientTests {

	private static final String TOKEN_URL = "https://mockapi.kiwoom.com/oauth2/token";
	private static final String ORDER_URL = "https://mockapi.kiwoom.com/api/dostk/ordr";
	private static final String ACCOUNT_URL = "https://mockapi.kiwoom.com/api/dostk/acnt";

	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
	private final KiwoomOrderClient client = client();

	@AfterEach
	void allExpectedRequestsWereSent() {
		server.verify();
	}

	@Test
	@DisplayName("시장가 매수를 KRX로 보내고 주문번호를 돌려준다")
	void buysAtMarket() {
		expectToken();
		expect(ORDER_URL, "kt10000").andExpect(jsonPath("$.dmst_stex_tp").value("KRX"))
			.andExpect(jsonPath("$.stk_cd").value("000001"))
			.andExpect(jsonPath("$.ord_qty").value("10"))
			.andExpect(jsonPath("$.ord_uv").value(""))
			.andExpect(jsonPath("$.trde_tp").value("3"))
			.andRespond(json("{\"ord_no\":\"0000012\",\"return_code\":0}"));

		assertThat(client.buyAtMarket("000001", 10)).isEqualTo("0000012");
	}

	@Test
	@DisplayName("매도와 취소는 각자의 api-id로 보내고, 취소 수량 0은 남은 수량 전부다")
	void sellsAndCancels() {
		expectToken();
		expect(ORDER_URL, "kt10001").andRespond(json("{\"ord_no\":\"0000013\",\"return_code\":0}"));
		expect(ORDER_URL, "kt10003").andExpect(jsonPath("$.orig_ord_no").value("0000013"))
			.andExpect(jsonPath("$.cncl_qty").value("0"))
			.andRespond(json("{\"ord_no\":\"0000014\",\"return_code\":0}"));

		assertThat(client.sellAtMarket("000001", 5)).isEqualTo("0000013");
		client.cancelRemaining("0000013", "000001");
	}

	@Test
	@DisplayName("응답 시간이 초과되면 다시 보내지 않고 접수 여부를 모른다고 알린다")
	void doesNotRetryOnTimeout() {
		expectToken();
		expect(ORDER_URL, "kt10000").andRespond(withException(new SocketTimeoutException()));

		assertThat(buyFailure()).isEqualTo(Reason.UNCONFIRMED);
	}

	@Test
	@DisplayName("서버 오류, HTML 응답, 주문번호 없는 응답도 접수 여부를 모르는 것으로 본다")
	void treatsUnreadableAnswersAsUnconfirmed() {
		expectToken();
		expect(ORDER_URL, "kt10000").andRespond(withStatus(HttpStatus.BAD_GATEWAY));
		expect(ORDER_URL, "kt10000").andRespond(withSuccess("<html></html>", MediaType.TEXT_HTML));
		expect(ORDER_URL, "kt10000").andRespond(json("{\"return_code\":0}"));

		assertThat(buyFailure()).isEqualTo(Reason.UNCONFIRMED);
		assertThat(buyFailure()).isEqualTo(Reason.UNCONFIRMED);
		assertThat(buyFailure()).isEqualTo(Reason.UNCONFIRMED);
	}

	@Test
	@DisplayName("한도 초과나 업무 오류로 거부돼도 다시 보내지 않는다")
	void doesNotRetryRejectedOrders() {
		expectToken();
		expect(ORDER_URL, "kt10000").andRespond(json("{\"return_code\":5,\"return_msg\":\"한도 초과\"}"));
		expect(ORDER_URL, "kt10000").andRespond(json("{\"return_code\":2,\"return_msg\":\"증거금 부족\"}"));

		assertThat(buyFailure()).isEqualTo(Reason.RATE_LIMITED);
		assertThat(buyFailure()).isEqualTo(Reason.OTHER);
	}

	@Test
	@DisplayName("토큰을 못 받으면 주문은 나가지 않은 것으로 확정한다")
	void tokenFailureMeansNotSent() {
		server.expect(requestTo(TOKEN_URL)).andRespond(withException(new SocketTimeoutException()));

		assertThat(buyFailure()).isEqualTo(Reason.OTHER);
	}

	@Test
	@DisplayName("미체결과 체결 목록을 읽는다")
	void readsOpenOrdersAndFills() {
		expectToken();
		expect(ACCOUNT_URL, "ka10075").andExpect(jsonPath("$.all_stk_tp").value("0"))
			.andRespond(json("{\"oso\":[{\"ord_no\":\"0000012\"}],\"return_code\":0}"));
		expect(ACCOUNT_URL, "ka10076").andExpect(jsonPath("$.qry_tp").value("0")).andRespond(json("""
				{"cntr":[{"ord_no":"0000012","stk_cd":"A000001","cntr_pric":"10000","cntr_qty":"3","oso_qty":"7"}],
				"return_code":0}"""));

		assertThat(client.openOrderNumbers()).containsExactly("0000012");
		assertThat(client.fills()).containsExactly(new Fill("0000012", "000001", 10_000, 3, 7));
	}

	@Test
	@DisplayName("목록이 빠진 응답은 주문이 없다고 보지 않고 실패한다")
	void failsWhenListIsMissing() {
		expectToken();
		expect(ACCOUNT_URL, "ka10075").andRespond(json("{\"return_code\":0}"));

		assertThatThrownBy(client::openOrderNumbers).hasMessageContaining("oso");
	}

	private Reason buyFailure() {
		return catchThrowableOfType(KiwoomApiException.class, () -> client.buyAtMarket("000001", 1)).getReason();
	}

	private KiwoomOrderClient client() {
		KiwoomProperties properties = new KiwoomProperties("test-key", "test-secret", Duration.ZERO);
		KiwoomHttp http = KiwoomClientConfiguration.http(builder, properties, JsonMapper.builder().build(), d -> {
		});
		KiwoomTokenProvider tokens = new KiwoomTokenProvider(http, properties,
				Clock.fixed(Instant.parse("2026-12-22T00:00:00Z"), ZoneOffset.UTC));
		return new KiwoomOrderClient(http, new KiwoomQueryClient(http, tokens, d -> {
		}), tokens);
	}

	private void expectToken() {
		server.expect(requestTo(TOKEN_URL)).andRespond(json("""
				{"expires_dt":"20261223090000","token_type":"bearer","token":"token-1","return_code":0}"""));
	}

	private ResponseActions expect(String url, String apiId) {
		return server.expect(requestTo(url)).andExpect(header("api-id", apiId));
	}

	private static ResponseCreator json(String body) {
		return withSuccess(body, MediaType.APPLICATION_JSON);
	}
}
