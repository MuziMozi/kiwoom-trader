package com.kiwoom.trader.realtime;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** docs/spec/minute-turnover.md 의 규칙을 확인한다. */
class MinuteTurnoverTrackerTests {

	private static final String STOCK = "000001";

	private final MinuteTurnoverTracker tracker = new MinuteTurnoverTracker();

	@Test
	@DisplayName("1분 거래금액은 그 1분의 거래량에 현재가를 곱한 값이다")
	void multipliesMinuteVolumeByPrice() {
		trade("09:59:50", 9_900, 1_000);
		trade("10:00:20", 10_000, 1_300);

		assertThat(tracker.latest(STOCK)).hasValueSatisfying(turnover -> {
			assertThat(turnover.minute()).isEqualTo("2026-12-22T10:00:00");
			assertThat(turnover.volume()).isEqualTo(300);
			assertThat(turnover.amount()).isEqualTo(3_000_000);
			assertThat(turnover.previousClose()).isEqualTo(9_900);
		});
	}

	@Test
	@DisplayName("같은 1분 안에서는 쌓이고, 다음 1분이 되면 새로 시작한다")
	void startsOverEveryMinute() {
		trade("09:59:50", 10_000, 1_000);
		trade("10:00:00", 10_000, 1_100);
		trade("10:00:59", 10_100, 1_500);
		assertThat(volume()).isEqualTo(500);

		trade("10:01:00", 10_200, 1_510);
		assertThat(volume()).isEqualTo(10);
		assertThat(tracker.latest(STOCK).orElseThrow().previousClose()).isEqualTo(10_100);
	}

	@Test
	@DisplayName("체결이 없는 1분이 끼어 있어도 이전 거래량이 섞이지 않는다")
	void handlesMinutesWithoutTrades() {
		trade("10:00:10", 10_000, 1_000);
		trade("10:05:10", 10_000, 1_200);

		assertThat(volume()).isEqualTo(200);
	}

	@Test
	@DisplayName("첫 체결이 들어온 1분은 금액을 내지 않는다")
	void skipsFirstMinute() {
		assertThat(tracker.latest(STOCK)).isEmpty();
		trade("10:00:10", 10_000, 1_000);
		trade("10:00:50", 10_000, 9_000);

		assertThat(tracker.latest(STOCK)).isEmpty();
	}

	@Test
	@DisplayName("연결이 끊긴 동안의 거래량을 한 구간에 몰아넣지 않는다")
	void restartsAfterInterruption() {
		trade("10:00:10", 10_000, 1_000);
		trade("10:01:10", 10_000, 1_100);
		tracker.onInterrupted(Set.of(STOCK));
		trade("10:05:10", 10_000, 90_000);
		assertThat(tracker.latest(STOCK)).isEmpty();

		trade("10:06:10", 10_000, 90_050);
		assertThat(volume()).isEqualTo(50);
	}

	@Test
	@DisplayName("늦게 도착한 체결과 순서가 바뀐 체결은 무시한다")
	void ignoresLateTrades() {
		trade("10:00:10", 10_000, 1_000);
		trade("10:01:10", 10_000, 1_300);
		trade("10:00:59", 5_000, 1_200);
		trade("10:01:09", 5_000, 1_250);

		assertThat(volume()).isEqualTo(300);
		assertThat(tracker.latest(STOCK).orElseThrow().price()).isEqualTo(10_000);
	}

	@Test
	@DisplayName("날짜가 바뀌면 어제 거래량을 기준으로 쓰지 않는다")
	void restartsOnNewDay() {
		trade("15:29:10", 10_000, 1_000);
		trade("15:30:10", 10_000, 1_100);
		tracker.onTrade(new TradeTick(STOCK, LocalDateTime.parse("2026-12-23T09:00:10"), 10_000, 5_000));

		assertThat(tracker.latest(STOCK)).isEmpty();
	}

	@Test
	@DisplayName("정규장 밖의 체결은 무시한다")
	void ignoresTradesOutsideRegularSession() {
		trade("08:59:59", 10_000, 1_000);
		trade("09:00:10", 10_000, 9_000);
		assertThat(tracker.latest(STOCK)).isEmpty();

		trade("15:30:10", 10_000, 9_100);
		trade("15:40:00", 20_000, 9_900);
		assertThat(volume()).isEqualTo(100);
	}

	@Test
	@DisplayName("처음부터 지켜본 1분이 끝나면 그 1분의 최종 값을 알린다")
	void notifiesClosedMinutes() {
		List<MinuteTurnover> closed = new ArrayList<>();
		tracker.onMinuteClosed(closed::add);
		trade("10:00:10", 10_000, 1_000);
		trade("10:01:10", 10_100, 1_300);
		trade("10:01:50", 10_200, 1_400);
		assertThat(closed).isEmpty();

		trade("10:02:10", 10_300, 1_500);

		assertThat(closed).containsExactly(new MinuteTurnover(STOCK, LocalDateTime.parse("2026-12-22T10:01:00"), 400,
				10_200, 10_000));
	}

	private long volume() {
		return tracker.latest(STOCK).orElseThrow().volume();
	}

	private void trade(String time, long price, long cumulativeVolume) {
		tracker.onTrade(new TradeTick(STOCK, LocalDateTime.parse("2026-12-22T" + time), price, cumulativeVolume));
	}
}
