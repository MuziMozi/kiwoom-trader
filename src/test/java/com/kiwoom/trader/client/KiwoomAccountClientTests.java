package com.kiwoom.trader.client;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import com.kiwoom.trader.client.AccountBalance.Holding;
import com.kiwoom.trader.client.KiwoomApiException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 실제 키움 서버 대신 가짜 응답으로 확인한다. */
class KiwoomAccountClientTests {

	private static final String TOKEN_URL = "https://mockapi.kiwoom.com/oauth2/token";
	private static final String ACCOUNT_URL = "https://mockapi.kiwoom.com/api/dostk/acnt";

	private final MutableClock clock = new MutableClock(Instant.parse("2026-12-22T00:00:00Z"));
	private final List<Duration> sleeps = new ArrayList<>();
	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
	private final KiwoomAccountClient client = client("test-key", "test-secret");

	@AfterEach
	void allExpectedRequestsWereSent() {
		server.verify();
	}

	@Test
	@DisplayName("토큰을 발급받아 잔고를 조회하고 문자열 값을 숫자로 바꾼다")
	void readsBalance() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andExpect(jsonPath("$.qry_tp").value("1"))
			.andExpect(jsonPath("$.dmst_stex_tp").value("KRX"))
			.andRespond(withSuccess(balance(row("A005930", "-000000000001000", "-1.67")), MediaType.APPLICATION_JSON));

		AccountBalance balance = client.getBalance();

		assertThat(balance.totalPurchaseAmount()).isEqualTo(718_000);
		assertThat(balance.totalEvaluationAmount()).isEqualTo(730_000);
		assertThat(balance.totalProfitLoss()).isEqualTo(12_000);
		assertThat(balance.totalReturnRate()).isEqualByComparingTo("1.67");
		assertThat(balance.holdings()).containsExactly(new Holding("005930", "테스트종목", 10, 7, 71_800, 73_000,
				-1_000, new BigDecimal("-1.67")));
	}

	@Test
	@DisplayName("보유 종목이 없으면 빈 목록을 돌려준다")
	void readsEmptyBalance() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess(balance(""), MediaType.APPLICATION_JSON));

		assertThat(client.getBalance().holdings()).isEmpty();
	}

	@Test
	@DisplayName("다음 페이지가 있으면 받은 키로 이어서 조회한다")
	void followsNextPage() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess(balance(row("A000001", "0", "0.00")),
				MediaType.APPLICATION_JSON).header("cont-yn", "Y").header("next-key", "page-2"));
		expectBalance("token-1", "Y", "page-2").andRespond(withSuccess(balance(row("A000002", "0", "0.00")),
				MediaType.APPLICATION_JSON).header("cont-yn", "N"));

		assertThat(client.getBalance().holdings()).extracting(Holding::stockCode).containsExactly("000001", "000002");
	}

	@Test
	@DisplayName("같은 연속 조회 키가 반복되면 멈추고 실패한다")
	void stopsWhenNextKeyRepeats() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess(balance(""), MediaType.APPLICATION_JSON)
			.header("cont-yn", "Y").header("next-key", "same"));
		expectBalance("token-1", "Y", "same").andRespond(withSuccess(balance(""), MediaType.APPLICATION_JSON)
			.header("cont-yn", "Y").header("next-key", "same"));

		assertThatThrownBy(client::getBalance).isInstanceOf(KiwoomApiException.class);
	}

	@Test
	@DisplayName("만료 5분 전까지는 토큰을 다시 쓰고, 그 뒤에는 새로 받는다 (만료 시각은 한국 시간)")
	void reusesTokenUntilShortlyBeforeExpiry() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess(balance(""), MediaType.APPLICATION_JSON));
		expectBalance("token-1", "N", "").andRespond(withSuccess(balance(""), MediaType.APPLICATION_JSON));
		expectToken("token-2", "20261224090000");
		expectBalance("token-2", "N", "").andRespond(withSuccess(balance(""), MediaType.APPLICATION_JSON));

		client.getBalance();
		clock.now = Instant.parse("2026-12-22T23:54:59Z");
		client.getBalance();
		clock.now = Instant.parse("2026-12-22T23:55:00Z");
		client.getBalance();
	}

	@Test
	@DisplayName("HTTP 200으로 온 토큰 오류도 알아채고 새 토큰으로 한 번만 다시 시도한다")
	void renewsRejectedTokenOnce() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess(error(3, "인증 실패[8005:Token이 유효하지 않습니다]"),
				MediaType.APPLICATION_JSON));
		expectToken("token-2", "20261223090000");
		expectBalance("token-2", "N", "").andRespond(withSuccess(error(3, "인증 실패[8005:Token이 유효하지 않습니다]"),
				MediaType.APPLICATION_JSON));

		KiwoomApiException e = catchThrowableOfType(KiwoomApiException.class, client::getBalance);

		assertThat(e.getReason()).isEqualTo(Reason.INVALID_TOKEN);
	}

	@Test
	@DisplayName("호출 한도를 넘으면 기다렸다가 다시 시도한다")
	void retriesWhenRateLimited() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
			.contentType(MediaType.APPLICATION_JSON).body(error(5, "허용된 요청 개수를 초과하였습니다")));
		expectBalance("token-1", "N", "").andRespond(withSuccess(balance(""), MediaType.APPLICATION_JSON));

		client.getBalance();

		assertThat(sleeps).contains(Duration.ofSeconds(1));
	}

	@Test
	@DisplayName("그 밖의 업무 오류는 HTTP 200이어도 바로 실패한다")
	void failsOnBusinessError() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess(error(2, "입력값 오류"), MediaType.APPLICATION_JSON));

		assertThatThrownBy(client::getBalance).isInstanceOf(KiwoomApiException.class).hasMessageContaining("입력값 오류");
	}

	@Test
	@DisplayName("점검 화면(HTML)이나 읽을 수 없는 금액은 0원으로 보지 않고 실패한다")
	void failsOnUnreadableResponse() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess("<html>점검 중</html>", MediaType.TEXT_HTML));
		expectBalance("token-1", "N", "").andRespond(withSuccess("{\"return_code\":0}", MediaType.APPLICATION_JSON));

		assertThatThrownBy(client::getBalance).isInstanceOf(KiwoomApiException.class);
		assertThatThrownBy(client::getBalance).hasMessageContaining("tot_pur_amt");
	}

	@Test
	@DisplayName("앱키가 없으면 서버를 부르지 않고 무엇을 넣어야 하는지 알려 준다")
	void failsWithoutKeys() {
		assertThatThrownBy(client("", "")::getBalance).hasMessageContaining("KIWOOM_APP_KEY");
	}

	@Test
	@DisplayName("설정과 오류 메시지에 앱키, 시크릿, 토큰이 나오지 않는다")
	void doesNotExposeSecrets() {
		expectToken("token-1", "20261223090000");
		expectBalance("token-1", "N", "").andRespond(withSuccess(error(2, "오류"), MediaType.APPLICATION_JSON));

		assertThat(new KiwoomProperties("test-key", "test-secret", Duration.ZERO).toString())
			.doesNotContain("test-key", "test-secret");
		assertThatThrownBy(client::getBalance)
			.satisfies(e -> assertThat(e.toString()).doesNotContain("test-key", "test-secret", "token-1"));
	}

	private KiwoomAccountClient client(String appKey, String secretKey) {
		KiwoomProperties properties = new KiwoomProperties(appKey, secretKey, Duration.ZERO);
		KiwoomHttp http = KiwoomClientConfiguration.http(builder, properties, JsonMapper.builder().build(), sleeps::add);
		return new KiwoomAccountClient(
				new KiwoomQueryClient(http, new KiwoomTokenProvider(http, properties, clock), sleeps::add));
	}

	private void expectToken(String token, String expiresAt) {
		server.expect(requestTo(TOKEN_URL))
			.andExpect(jsonPath("$.grant_type").value("client_credentials"))
			.andExpect(jsonPath("$.appkey").value("test-key"))
			.andExpect(jsonPath("$.secretkey").value("test-secret"))
			.andRespond(withSuccess("""
					{"expires_dt":"%s","token_type":"bearer","token":"%s","return_code":0,"return_msg":"정상"}
					""".formatted(expiresAt, token), MediaType.APPLICATION_JSON));
	}

	private ResponseActions expectBalance(String token, String contYn, String nextKey) {
		return server.expect(requestTo(ACCOUNT_URL))
			.andExpect(header("api-id", "kt00018"))
			.andExpect(header("authorization", "Bearer " + token))
			.andExpect(header("cont-yn", contYn))
			.andExpect(header("next-key", nextKey));
	}

	private static String balance(String rows) {
		return """
				{"tot_pur_amt":"000000000718000","tot_evlt_amt":"000000000730000","tot_evlt_pl":"000000000012000",
				"tot_prft_rt":"1.67","acnt_evlt_remn_indv_tot":[%s],"return_code":0,"return_msg":"정상"}
				""".formatted(rows);
	}

	private static String row(String code, String profitLoss, String rate) {
		return """
				{"stk_cd":"%s","stk_nm":"테스트종목","rmnd_qty":"000000000000010","trde_able_qty":"000000000000007",
				"pur_pric":"000000000071800","cur_prc":"-00000073000","evltv_prft":"%s","prft_rt":"%s"}
				""".formatted(code, profitLoss, rate);
	}

	private static String error(int code, String message) {
		return "{\"return_code\":%d,\"return_msg\":\"%s\"}".formatted(code, message);
	}

	private static class MutableClock extends Clock {

		private Instant now;

		MutableClock(Instant now) {
			this.now = now;
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}
}
