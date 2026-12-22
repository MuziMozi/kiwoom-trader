package com.kiwoom.trader.trading;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomStockClient;
import com.kiwoom.trader.client.StockInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 날마다 바뀌는 전일 종가와 시가총액. 오늘 받은 값만 쓴다. */
class DailyStockInfo {

	private static final Logger log = LoggerFactory.getLogger(DailyStockInfo.class);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	/** 새벽에는 기준가가 어제 것일 수 있어 개장 직전에 받는다. */
	private static final LocalTime READY_AT = LocalTime.of(8, 50);

	private record Entry(LocalDate date, StockInfo info) {
	}

	private final KiwoomStockClient client;
	private final Clock clock;
	private final Map<String, Entry> entries = new ConcurrentHashMap<>();
	private final Map<String, String> lastErrors = new ConcurrentHashMap<>();

	DailyStockInfo(KiwoomStockClient client, Clock clock) {
		this.client = client;
		this.clock = clock;
	}

	Optional<StockInfo> today(String stockCode) {
		Entry entry = entries.get(stockCode);
		return entry != null && entry.date().equals(now().toLocalDate()) ? Optional.of(entry.info())
				: Optional.empty();
	}

	/** 아직 오늘 값이 없는 종목만 조회한다. 한 종목이 실패해도 나머지는 계속한다. */
	void refresh(Collection<String> stockCodes) {
		for (String stockCode : stockCodes) {
			LocalDateTime now = now();
			if (now.toLocalTime().isBefore(READY_AT) || today(stockCode).isPresent()) {
				continue;
			}
			try {
				entries.put(stockCode, new Entry(now.toLocalDate(), client.getStock(stockCode)));
				lastErrors.remove(stockCode);
			}
			catch (KiwoomApiException e) {
				if (!e.getMessage().equals(lastErrors.put(stockCode, e.getMessage()))) {
					log.error("{} 종목 정보를 받지 못해 매매하지 않습니다. 계속 다시 시도합니다: {}", stockCode, e.getMessage());
				}
			}
		}
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock.withZone(KST));
	}
}
