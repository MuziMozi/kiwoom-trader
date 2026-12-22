package com.kiwoom.trader.client;

import java.time.Duration;

@FunctionalInterface
interface Sleeper {

	void sleep(Duration duration);

	static void threadSleep(Duration duration) {
		try {
			Thread.sleep(duration.toMillis() + 1);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("대기 중에 중단되었습니다", e);
		}
	}
}
