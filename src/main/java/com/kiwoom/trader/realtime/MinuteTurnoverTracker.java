package com.kiwoom.trader.realtime;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 체결로 1분 거래금액을 계산한다. 규칙은 docs/spec/minute-turnover.md 에 있다. */
public class MinuteTurnoverTracker implements RealtimeListener {

	private static final LocalTime FIRST_MINUTE = LocalTime.of(9, 0);
	private static final LocalTime LAST_MINUTE = LocalTime.of(15, 30);

	private final Map<String, State> states = new HashMap<>();

	@Override
	public synchronized void onTrade(TradeTick tick) {
		LocalDateTime minute = tick.tradedAt().truncatedTo(ChronoUnit.MINUTES);
		if (minute.toLocalTime().isBefore(FIRST_MINUTE) || minute.toLocalTime().isAfter(LAST_MINUTE)) {
			return;
		}
		State state = states.get(tick.stockCode());
		if (state == null || !state.minute.toLocalDate().equals(minute.toLocalDate())) {
			states.put(tick.stockCode(), new State(minute, tick));
			return;
		}
		if (minute.isBefore(state.minute)) {
			return;
		}
		if (tick.cumulativeVolume() < state.lastVolume) {
			// 같은 구간이면 순서가 바뀐 체결이고, 다음 구간인데 줄었으면 기준을 믿을 수 없다
			if (minute.isAfter(state.minute)) {
				states.put(tick.stockCode(), new State(minute, tick));
			}
			return;
		}
		if (minute.isAfter(state.minute)) {
			state.startMinute(minute);
		}
		state.lastVolume = tick.cumulativeVolume();
		state.lastPrice = tick.price();
	}

	@Override
	public synchronized void onInterrupted(Set<String> stockCodes) {
		stockCodes.forEach(states::remove);
	}

	/** 가장 최근에 체결된 구간. 구간 전체를 보지 못했으면 비어 있다. */
	public synchronized Optional<MinuteTurnover> latest(String stockCode) {
		State state = states.get(stockCode);
		if (state == null || !state.fullyObserved) {
			return Optional.empty();
		}
		return Optional.of(new MinuteTurnover(stockCode, state.minute, state.lastVolume - state.volumeBefore,
				state.lastPrice, state.previousClose));
	}

	private static class State {

		private LocalDateTime minute;
		private long volumeBefore;
		private long lastVolume;
		private long lastPrice;
		private long previousClose;
		private boolean fullyObserved;

		State(LocalDateTime minute, TradeTick first) {
			this.minute = minute;
			this.lastVolume = first.cumulativeVolume();
			this.lastPrice = first.price();
		}

		void startMinute(LocalDateTime next) {
			minute = next;
			volumeBefore = lastVolume;
			previousClose = lastPrice;
			fullyObserved = true;
		}
	}
}
