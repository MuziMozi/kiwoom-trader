package com.kiwoom.trader.realtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomChartClient;
import com.kiwoom.trader.client.MinuteBar;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 실행할 때 --kiwoom.check-realtime=005930 처럼 종목을 주면 1분 거래금액을 기록하고,
 * 장이 끝난 뒤 키움 1분봉과 비교해 logs 폴더에 결과를 남긴다.
 */
@Component
@ConditionalOnProperty("kiwoom.check-realtime")
class RealtimeCheck implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(RealtimeCheck.class);
	private static final LocalTime COMPARE_AFTER = LocalTime.of(15, 35);
	private static final int MAX_DIFFERENCES = 10;

	private final KiwoomRealtimeClient client;
	private final MinuteTurnoverTracker tracker;
	private final KiwoomChartClient chartClient;
	private final List<String> stockCodes;
	private final Path directory;
	private final Clock clock;
	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
	/** scheduler 스레드에서만 읽고 바꾼다. */
	private final List<MinuteTurnover> minutes = new ArrayList<>();

	@Autowired
	RealtimeCheck(KiwoomRealtimeClient client, MinuteTurnoverTracker tracker, KiwoomChartClient chartClient,
			@Value("${kiwoom.check-realtime}") List<String> stockCodes) {
		this(client, tracker, chartClient, stockCodes, Path.of("logs"), Clock.system(ZoneId.of("Asia/Seoul")));
	}

	RealtimeCheck(KiwoomRealtimeClient client, MinuteTurnoverTracker tracker, KiwoomChartClient chartClient,
			List<String> stockCodes, Path directory, Clock clock) {
		this.client = client;
		this.tracker = tracker;
		this.chartClient = chartClient;
		this.stockCodes = stockCodes;
		this.directory = directory;
		this.clock = clock;
	}

	@Override
	public void run(ApplicationArguments args) {
		checkChart();
		tracker.onMinuteClosed(minute -> scheduler.execute(() -> record(minute)));
		client.setStocks(stockCodes);
		scheduler.scheduleWithFixedDelay(this::compareIfClosed, 1, 1, TimeUnit.MINUTES);
	}

	/** 장이 끝난 뒤에야 비교가 안 된다는 것을 알게 되지 않도록 시작할 때 1분봉을 한 번 조회한다. */
	private void checkChart() {
		try {
			int count = chartClient.getMinuteBars(stockCodes.get(0), LocalDate.now(clock)).size();
			log.info("1분봉 조회 확인 완료: {} 오늘 {}개", stockCodes.get(0), count);
		}
		catch (KiwoomApiException e) {
			log.error("1분봉 조회 실패: {}", e.getMessage());
		}
	}

	void record(MinuteTurnover minute) {
		minutes.add(minute);
		log.info("{} {} 1분 거래금액 {}원 (거래량 {}주 × 현재가 {}원)", minute.stockCode(), minute.minute().toLocalTime(),
				minute.amount(), minute.volume(), minute.price());
		append("realtime-check-" + minute.minute().toLocalDate() + ".csv", List.of("%s,%s,%d,%d,%d".formatted(
				minute.stockCode(), minute.minute(), minute.volume(), minute.price(), minute.amount())));
	}

	void compareIfClosed() {
		LocalDateTime now = LocalDateTime.now(clock);
		if (minutes.isEmpty() || now.toLocalTime().isBefore(COMPARE_AFTER)) {
			return;
		}
		LocalDate date = minutes.get(minutes.size() - 1).minute().toLocalDate();
		List<String> lines = new ArrayList<>();
		lines.add("== " + date + " 1분 거래금액 비교 (" + now.withNano(0) + ")");
		try {
			for (String stockCode : stockCodes) {
				compare(stockCode, date, lines);
			}
		}
		catch (KiwoomApiException e) {
			log.error("1분봉과 비교하지 못했습니다. 1분 뒤 다시 시도합니다: {}", e.getMessage());
			return;
		}
		minutes.clear();
		lines.forEach(log::info);
		append("realtime-check-result.txt", lines);
	}

	/** 키움 봉의 시각이 구간의 시작인지 끝인지 명세에 없어 두 경우를 모두 보여 준다. */
	private void compare(String stockCode, LocalDate date, List<String> lines) {
		List<MinuteTurnover> ours = minutes.stream()
			.filter(minute -> minute.stockCode().equals(stockCode) && minute.minute().toLocalDate().equals(date))
			.toList();
		List<MinuteBar> bars = chartClient.getMinuteBars(stockCode, date);
		ChartComparison sameTime = ChartComparison.of(ours, bars, Duration.ZERO);
		ChartComparison oneMinuteLater = ChartComparison.of(ours, bars, Duration.ofMinutes(1));
		lines.add(stockCode + " 기록 " + ours.size() + "분, 키움 봉 " + bars.size() + "개");
		lines.add("  봉 시각이 구간 시작이면: " + sameTime.summary());
		lines.add("  봉 시각이 구간 끝이면: " + oneMinuteLater.summary());
		ChartComparison better = sameTime.volumeMatches() >= oneMinuteLater.volumeMatches() ? sameTime
				: oneMinuteLater;
		better.differences().stream().limit(MAX_DIFFERENCES).forEach(line -> lines.add("  차이: " + line));
	}

	private void append(String fileName, List<String> lines) {
		try {
			Files.createDirectories(directory);
			Files.write(directory.resolve(fileName), lines, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
		catch (IOException e) {
			log.error("{} 에 기록하지 못했습니다", fileName, e);
		}
	}

	@PreDestroy
	void stop() {
		scheduler.shutdownNow();
	}
}
