package com.kiwoom.trader.client;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** 같은 api-id 의 호출 사이에 최소 간격을 둔다. */
class RateLimiter {

	private final long intervalNanos;
	private final LongSupplier nanoTime;
	private final Sleeper sleeper;
	private final Map<String, Long> nextSlots = new HashMap<>();

	RateLimiter(Duration minInterval, LongSupplier nanoTime, Sleeper sleeper) {
		this.intervalNanos = minInterval.toNanos();
		this.nanoTime = nanoTime;
		this.sleeper = sleeper;
	}

	void acquire(String apiId) {
		long waitNanos = reserve(apiId);
		if (waitNanos > 0) {
			sleeper.sleep(Duration.ofNanos(waitNanos));
		}
	}

	private synchronized long reserve(String apiId) {
		long now = nanoTime.getAsLong();
		Long next = nextSlots.get(apiId);
		long slot = next == null || next - now < 0 ? now : next;
		nextSlots.put(apiId, slot + intervalNanos);
		return slot - now;
	}
}
