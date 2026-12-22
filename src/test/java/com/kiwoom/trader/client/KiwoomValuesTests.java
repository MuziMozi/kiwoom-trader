package com.kiwoom.trader.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class KiwoomValuesTests {

	@ParameterizedTest
	@CsvSource({ "000000071800,71800", "-00000001000,-1000", "--1000,-1000", "+500,500", "0,0" })
	@DisplayName("앞의 0과 부호가 붙은 숫자를 읽는다")
	void parsesAmount(String value, long expected) {
		assertThat(KiwoomValues.parseAmount("test", "field", value)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({ "A005930,005930", "005930,005930", "005930_AL,005930", "A0000J0,0000J0" })
	@DisplayName("종목코드에 붙은 구분자를 뗀다")
	void parsesStockCode(String value, String expected) {
		assertThat(KiwoomValues.parseStockCode(value)).isEqualTo(expected);
	}
}
