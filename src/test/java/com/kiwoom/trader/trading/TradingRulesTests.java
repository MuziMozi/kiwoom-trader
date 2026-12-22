package com.kiwoom.trader.trading;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import com.kiwoom.trader.strategy.TradingThresholds;
import com.kiwoom.trader.strategy.TurnoverTiers;
import com.kiwoom.trader.strategy.TurnoverTiers.Tier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 수치는 모두 임의로 정한 것이다. */
class TradingRulesTests {

	private static final BigDecimal ONE = BigDecimal.ONE;

	@Test
	@DisplayName("시가총액 구간과 거래금액을 읽는다")
	void readsTiers() {
		TurnoverTiers tiers = new TurnoverTiers(List.of(new Tier(0, 1_000), new Tier(100, 2_000)));

		assertThat(new TradingRules(ONE, ONE, ONE, ONE, List.of("0:1000", "100 : 2000"), List.of("0:1000", "100:2000"))
			.thresholds()).contains(new TradingThresholds(ONE, ONE, ONE, ONE, tiers, tiers));
	}

	@Test
	@DisplayName("파일이 없으면 비어 있고, 일부만 적으면 빠진 항목을 알려 준다")
	void reportsMissingItems() {
		assertThat(new TradingRules(null, null, null, null, null, null).thresholds()).isEmpty();
		assertThatThrownBy(() -> new TradingRules(ONE, ONE, ONE, null, List.of("0:1"), List.of()).thresholds())
			.hasMessageContaining("sell-rise")
			.hasMessageContaining("sell-turnover");
	}

	@Test
	@DisplayName("형식이 틀린 구간은 받지 않는다")
	void rejectsMalformedTier() {
		for (String value : List.of("1000", "0:천원", "0:1:2")) {
			assertThatThrownBy(() -> new TradingRules(ONE, ONE, ONE, ONE, List.of(value), List.of("0:1")).thresholds())
				.isInstanceOf(IllegalStateException.class);
		}
	}

	@Test
	@DisplayName("공개되는 예시 파일에는 값이 없다")
	void exampleFileHasNoValues() throws IOException {
		assertThat(Files.readAllLines(Path.of("trading-rules.example.properties")))
			.filteredOn(line -> !line.isBlank() && !line.startsWith("#"))
			.hasSize(6)
			.allMatch(line -> line.endsWith("="));
	}

	@Test
	@DisplayName("예시 파일의 항목 이름으로 값을 읽고, 값을 채우지 않았으면 파일이 없는 것과 같다")
	void bindsItemsOfExampleFile() throws IOException {
		Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(Path.of("trading-rules.example.properties"))) {
			properties.load(reader);
		}
		assertThat(bind(properties).thresholds()).isEmpty();

		properties.replaceAll((name, value) -> name.toString().endsWith("turnover") ? "0:1000,100:2000" : "1");
		assertThat(bind(properties).thresholds()).isPresent();
	}

	private static TradingRules bind(Properties properties) {
		return new Binder(new MapConfigurationPropertySource(properties)).bind("trading.rules", TradingRules.class)
			.orElseGet(() -> new TradingRules(null, null, null, null, null, null));
	}
}
