package com.kiwoom.trader.trading;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.kiwoom.trader.strategy.TradingThresholds;
import com.kiwoom.trader.strategy.TurnoverTiers;
import com.kiwoom.trader.strategy.TurnoverTiers.Tier;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 저장소 밖의 trading-rules.properties 에서 읽는 매매 기준. 항목은 trading-rules.example.properties 에 있다.
 * @param buyTurnover "시작 시가총액(억원):1분 거래금액(원)" 목록
 * @param sellTurnover buyTurnover 와 같은 형식
 */
@ConfigurationProperties("trading.rules")
record TradingRules(BigDecimal buyRiseMin, BigDecimal buyRiseMax, BigDecimal buyMinuteRise, BigDecimal sellRise,
		List<String> buyTurnover, List<String> sellTurnover) {

	/** 하나도 적지 않았으면 비어 있다. 일부만 적었으면 실수로 보고 실패한다. */
	Optional<TradingThresholds> thresholds() {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("buy-rise-min", buyRiseMin);
		values.put("buy-rise-max", buyRiseMax);
		values.put("buy-minute-rise", buyMinuteRise);
		values.put("sell-rise", sellRise);
		values.put("buy-turnover", emptyToNull(buyTurnover));
		values.put("sell-turnover", emptyToNull(sellTurnover));
		List<String> missing = new ArrayList<>();
		values.forEach((name, value) -> {
			if (value == null) {
				missing.add(name);
			}
		});
		if (missing.size() == values.size()) {
			return Optional.empty();
		}
		if (!missing.isEmpty()) {
			throw new IllegalStateException("trading-rules.properties 에 빠진 항목이 있습니다: " + missing);
		}
		return Optional.of(new TradingThresholds(buyRiseMin, buyRiseMax, buyMinuteRise, sellRise, tiers(buyTurnover),
				tiers(sellTurnover)));
	}

	private static List<String> emptyToNull(List<String> values) {
		return values == null || values.isEmpty() ? null : values;
	}

	private static TurnoverTiers tiers(List<String> values) {
		return new TurnoverTiers(values.stream().map(TradingRules::tier).toList());
	}

	private static Tier tier(String value) {
		String[] parts = value.split(":");
		try {
			if (parts.length == 2) {
				return new Tier(Long.parseLong(parts[0].strip()), Long.parseLong(parts[1].strip()));
			}
		}
		catch (NumberFormatException e) {
			// 아래에서 형식을 알려 준다
		}
		throw new IllegalStateException("거래금액 구간은 시가총액:거래금액 형식이어야 합니다");
	}
}
