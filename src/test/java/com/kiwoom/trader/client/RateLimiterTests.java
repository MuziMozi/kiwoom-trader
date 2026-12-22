package com.kiwoom.trader.client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTests {

	private long now;
	private final List<Duration> sleeps = new ArrayList<>();
	private final RateLimiter limiter = new RateLimiter(Duration.ofSeconds(1), () -> now, sleeps::add);

	@Test
	@DisplayName("같은 api-id를 연달아 부르면 1초 간격으로 줄을 세운다")
	void spacesCallsOfSameApi() {
		limiter.acquire("kt00018");
		limiter.acquire("kt00018");
		limiter.acquire("kt00018");

		assertThat(sleeps).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2));
	}

	@Test
	@DisplayName("다른 api-id이거나 1초가 지났으면 기다리지 않는다")
	void doesNotWaitWhenUnnecessary() {
		limiter.acquire("kt00018");
		limiter.acquire("au10001");
		now = Duration.ofSeconds(1).toNanos();
		limiter.acquire("kt00018");

		assertThat(sleeps).isEmpty();
	}
}
