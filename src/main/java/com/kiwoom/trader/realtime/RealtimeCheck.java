package com.kiwoom.trader.realtime;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 실행할 때 --kiwoom.check-realtime=005930 처럼 종목을 주면 1분 거래금액을 10초마다 로그에 보여 준다. */
@Component
@ConditionalOnProperty("kiwoom.check-realtime")
class RealtimeCheck implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(RealtimeCheck.class);

	private final KiwoomRealtimeClient client;
	private final MinuteTurnoverTracker tracker;
	private final List<String> stockCodes;
	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

	RealtimeCheck(KiwoomRealtimeClient client, MinuteTurnoverTracker tracker,
			@Value("${kiwoom.check-realtime}") List<String> stockCodes) {
		this.client = client;
		this.tracker = tracker;
		this.stockCodes = stockCodes;
	}

	@Override
	public void run(ApplicationArguments args) {
		client.setStocks(stockCodes);
		scheduler.scheduleWithFixedDelay(() -> stockCodes.forEach(this::print), 10, 10, TimeUnit.SECONDS);
	}

	private void print(String stockCode) {
		tracker.latest(stockCode)
			.ifPresentOrElse(
					turnover -> log.info("{} {} 1분 거래금액 {}원 (거래량 {}주 × 현재가 {}원)", stockCode,
							turnover.minute().toLocalTime(), turnover.amount(), turnover.volume(), turnover.price()),
					() -> log.info("{} 아직 계산할 체결이 없습니다", stockCode));
	}

	@PreDestroy
	void stop() {
		scheduler.shutdownNow();
	}
}
