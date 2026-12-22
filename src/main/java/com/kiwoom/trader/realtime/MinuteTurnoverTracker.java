package com.kiwoom.trader.realtime;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** 체결로 1분 거래금액을 계산한다. 규칙은 docs/spec/minute-turnover.md 에 있다. */
public class MinuteTurnoverTracker implements RealtimeListener {

	private static final LocalTime FIRST_MINUTE = LocalTime.of(9, 0);
	private static final LocalTime LAST_MINUTE = LocalTime.of(15, 30);

	/**
	 * @param sequence 새 체결이 올 때마다 커지는 번호
	 * @param minute 체결이 들어 있는 1분. 구간 전체를 보지 못했으면 비어 있다
	 */
	public record LatestTrade(long price, LocalDateTime tradedAt, long sequence, Optional<MinuteTurnover> minute) {
	}

	private final Map<String, State> states = new HashMap<>();
	private final List<Consumer<MinuteTurnover>> minuteListeners = new CopyOnWriteArrayList<>();
	private long sequence;

	/** 처음부터 끝까지 지켜본 1분이 끝날 때마다 알린다. 다음 구간의 첫 체결이 와야 끝난 것을 안다. */
	public void onMinuteClosed(Consumer<MinuteTurnover> listener) {
		minuteListeners.add(listener);
	}

	@Override
	public synchronized void onTrade(TradeTick tick) {
		LocalDateTime minute = tick.tradedAt().truncatedTo(ChronoUnit.MINUTES);
		if (minute.toLocalTime().isBefore(FIRST_MINUTE) || minute.toLocalTime().isAfter(LAST_MINUTE)) {
			return;
		}
		State state = states.get(tick.stockCode());
		if (state == null || !state.minute.toLocalDate().equals(minute.toLocalDate())) {
			states.put(tick.stockCode(), new State(minute, tick, ++sequence));
			return;
		}
		if (minute.isBefore(state.minute)) {
			return;
		}
		if (tick.cumulativeVolume() < state.lastVolume) {
			// 같은 구간이면 순서가 바뀐 체결이고, 다음 구간인데 줄었으면 기준을 믿을 수 없다
			if (minute.isAfter(state.minute)) {
				states.put(tick.stockCode(), new State(minute, tick, ++sequence));
			}
			return;
		}
		if (minute.isAfter(state.minute)) {
			latest(tick.stockCode()).ifPresent(closed -> minuteListeners.forEach(listener -> listener.accept(closed)));
			state.startMinute(minute);
		}
		state.lastVolume = tick.cumulativeVolume();
		state.lastPrice = tick.price();
		state.lastTradedAt = tick.tradedAt();
		state.sequence = ++sequence;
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

	/** 연결이 끊긴 뒤 아직 체결이 없으면 비어 있다. */
	public synchronized Optional<LatestTrade> latestTrade(String stockCode) {
		return Optional.ofNullable(states.get(stockCode))
			.map(state -> new LatestTrade(state.lastPrice, state.lastTradedAt, state.sequence, latest(stockCode)));
	}

	private static class State {

		private LocalDateTime minute;
		private long volumeBefore;
		private long lastVolume;
		private long lastPrice;
		private LocalDateTime lastTradedAt;
		private long sequence;
		private long previousClose;
		private boolean fullyObserved;

		State(LocalDateTime minute, TradeTick first, long sequence) {
			this.minute = minute;
			this.lastVolume = first.cumulativeVolume();
			this.lastPrice = first.price();
			this.lastTradedAt = first.tradedAt();
			this.sequence = sequence;
		}

		void startMinute(LocalDateTime next) {
			minute = next;
			volumeBefore = lastVolume;
			previousClose = lastPrice;
			fullyObserved = true;
		}
	}
}
