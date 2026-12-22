package com.kiwoom.trader.realtime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomApiException.Reason;
import com.kiwoom.trader.client.KiwoomChartClient;
import com.kiwoom.trader.client.MinuteBar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RealtimeCheckTests {

	private static final String STOCK = "000001";
	private static final LocalDate DATE = LocalDate.parse("2026-12-23");

	private final KiwoomChartClient chartClient = mock(KiwoomChartClient.class);

	@TempDir
	Path directory;

	@Test
	@DisplayName("장이 끝나면 기록한 1분을 키움 1분봉과 비교해 결과 파일을 남긴다")
	void comparesAfterClose() throws Exception {
		RealtimeCheck check = checkAt("2026-12-23T15:36:00+09:00");
		check.record(minute("10:00", 300, 10_000));
		check.record(minute("10:01", 200, 10_100));
		when(chartClient.getMinuteBars(STOCK, DATE)).thenReturn(List.of(bar("10:01", 250, 10_100), bar("10:00", 300, 10_000)));

		check.compareIfClosed();
		check.compareIfClosed();

		assertThat(Files.readString(directory.resolve("realtime-check-result.txt")))
			.containsOnlyOnce("봉 시각이 구간 시작이면: 비교 2분, 거래량 일치 1분, 종가 일치 2분, 거래량 합계 500 / 봉 550")
			.contains("차이: 10:01 거래량 200 / 봉 250");
		assertThat(Files.readAllLines(directory.resolve("realtime-check-2026-12-23.csv")))
			.containsExactly("000001,2026-12-23T10:00,300,10000,3000000", "000001,2026-12-23T10:01,200,10100,2020000");
	}

	@Test
	@DisplayName("키움 봉이 구간 끝 시각으로 표시되는 경우도 맞춰 본다")
	void comparesBarsLabeledWithEndTime() throws Exception {
		RealtimeCheck check = checkAt("2026-12-23T15:36:00+09:00");
		check.record(minute("10:00", 300, 10_000));
		when(chartClient.getMinuteBars(STOCK, DATE)).thenReturn(List.of(bar("10:01", 300, 10_000)));

		check.compareIfClosed();

		assertThat(Files.readString(directory.resolve("realtime-check-result.txt")))
			.contains("봉 시각이 구간 끝이면: 비교 1분, 거래량 일치 1분, 종가 일치 1분")
			.doesNotContain("차이:");
	}

	@Test
	@DisplayName("장이 끝나기 전에는 비교하지 않는다")
	void waitsUntilClose() {
		RealtimeCheck check = checkAt("2026-12-23T15:34:59+09:00");
		check.record(minute("10:00", 300, 10_000));

		check.compareIfClosed();

		verifyNoInteractions(chartClient);
	}

	@Test
	@DisplayName("1분봉 조회에 실패하면 기록을 버리지 않고 다음에 다시 비교한다")
	void retriesComparison() {
		RealtimeCheck check = checkAt("2026-12-23T15:36:00+09:00");
		check.record(minute("10:00", 300, 10_000));
		when(chartClient.getMinuteBars(STOCK, DATE))
			.thenThrow(new KiwoomApiException("ka10080", Reason.OTHER, "test"))
			.thenReturn(List.of(bar("10:00", 300, 10_000)));

		check.compareIfClosed();
		assertThat(directory.resolve("realtime-check-result.txt")).doesNotExist();
		check.compareIfClosed();
		assertThat(directory.resolve("realtime-check-result.txt")).exists();
	}

	private RealtimeCheck checkAt(String time) {
		return new RealtimeCheck(null, new MinuteTurnoverTracker(), chartClient, List.of(STOCK), directory,
				Clock.fixed(Instant.parse(time), ZoneId.of("Asia/Seoul")));
	}

	private static MinuteTurnover minute(String time, long volume, long price) {
		return new MinuteTurnover(STOCK, LocalDateTime.parse(DATE + "T" + time), volume, price, price);
	}

	private static MinuteBar bar(String time, long volume, long price) {
		return new MinuteBar(LocalDateTime.parse(DATE + "T" + time), price, volume);
	}
}
