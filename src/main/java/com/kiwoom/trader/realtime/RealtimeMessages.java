package com.kiwoom.trader.realtime;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomValues;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 키움 WebSocket 메시지를 만들고 읽는다. */
class RealtimeMessages {

	private static final Logger log = LoggerFactory.getLogger(RealtimeMessages.class);

	/** 주식체결 */
	private static final String TRADE_TYPE = "0B";
	private static final String GROUP = "1";
	private static final String FID_PRICE = "10";
	private static final String FID_CUMULATIVE_VOLUME = "13";
	private static final String FID_TRADE_TIME = "20";
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HHmmss");

	private final JsonMapper jsonMapper;
	private final Clock clock;

	RealtimeMessages(JsonMapper jsonMapper, Clock clock) {
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	JsonNode parse(String text) {
		return jsonMapper.readTree(text);
	}

	String login(String token) {
		return jsonMapper.writeValueAsString(Map.of("trnm", "LOGIN", "token", token));
	}

	/** refresh 1 은 이미 등록한 종목을 유지한다는 뜻이다. */
	String register(Collection<String> stockCodes) {
		return jsonMapper.writeValueAsString(
				Map.of("trnm", "REG", "grp_no", GROUP, "refresh", "1", "data", data(stockCodes)));
	}

	String remove(Collection<String> stockCodes) {
		return jsonMapper.writeValueAsString(Map.of("trnm", "REMOVE", "grp_no", GROUP, "data", data(stockCodes)));
	}

	private static List<?> data(Collection<String> stockCodes) {
		return List.of(Map.of("item", stockCodes, "type", List.of(TRADE_TYPE)));
	}

	/** 읽을 수 없는 체결은 그 건만 건너뛴다. 누적거래량으로 계산하므로 다음 체결에서 금액이 맞춰진다. */
	List<TradeTick> trades(JsonNode message) {
		List<TradeTick> ticks = new ArrayList<>();
		for (JsonNode entry : message.path("data")) {
			if (!TRADE_TYPE.equals(entry.path("type").asString(""))) {
				continue;
			}
			try {
				ticks.add(trade(entry));
			}
			catch (KiwoomApiException | DateTimeException e) {
				log.warn("읽을 수 없는 체결을 건너뜁니다: {}", e.getMessage());
			}
		}
		return ticks;
	}

	private TradeTick trade(JsonNode entry) {
		JsonNode values = entry.path("values");
		LocalTime time = LocalTime.parse(values.path(FID_TRADE_TIME).asString(""), TIME_FORMAT);
		// 현재가의 부호는 등락 방향이다
		long price = Math.abs(KiwoomValues.parseAmount(TRADE_TYPE, FID_PRICE, values.path(FID_PRICE).asString("")));
		long volume = KiwoomValues.parseAmount(TRADE_TYPE, FID_CUMULATIVE_VOLUME,
				values.path(FID_CUMULATIVE_VOLUME).asString(""));
		return new TradeTick(KiwoomValues.parseStockCode(entry.path("item").asString("")),
				LocalDate.now(clock.withZone(KST)).atTime(time), price, volume);
	}
}
