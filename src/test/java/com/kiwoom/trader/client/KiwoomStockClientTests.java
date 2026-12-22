package com.kiwoom.trader.client;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KiwoomStockClientTests {

	private final KiwoomQueryClient queryClient = mock(KiwoomQueryClient.class);
	private final KiwoomStockClient client = new KiwoomStockClient(queryClient);

	@Test
	@DisplayName("기준가의 부호를 떼고 이름, 시가총액과 함께 읽는다")
	void readsStock() {
		respond("{\"stk_nm\":\"테스트종목\",\"base_pric\":\"-9700\",\"mac\":\"1234\"}");

		assertThat(client.getStock("000001")).isEqualTo(new StockInfo("000001", "테스트종목", 9_700, 1_234));
	}

	@Test
	@DisplayName("기준가가 0이거나 시가총액이 비어 있으면 실패한다")
	void failsOnMissingValues() {
		respond("{\"base_pric\":\"0\",\"mac\":\"1\"}");
		assertThatThrownBy(() -> client.getStock("000001")).isInstanceOf(KiwoomApiException.class);

		respond("{\"base_pric\":\"9700\",\"mac\":\"\"}");
		assertThatThrownBy(() -> client.getStock("000001")).hasMessageContaining("mac");
	}

	private void respond(String json) {
		when(queryClient.queryWhile(eq("ka10001"), any(), any(), any()))
			.thenReturn(List.of(JsonMapper.builder().build().readTree(json)));
	}
}
