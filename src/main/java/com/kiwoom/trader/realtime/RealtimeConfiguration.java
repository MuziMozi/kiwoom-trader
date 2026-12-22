package com.kiwoom.trader.realtime;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;

import com.kiwoom.trader.client.KiwoomTokenProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class RealtimeConfiguration {

	/** 모의투자 서버. 설정으로 바꿀 수 없게 상수로 둔다. */
	private static final URI WEBSOCKET_URI = URI.create("wss://mockapi.kiwoom.com:10000/api/dostk/websocket");

	@Bean
	MinuteTurnoverTracker minuteTurnoverTracker() {
		return new MinuteTurnoverTracker();
	}

	@Bean
	KiwoomRealtimeClient kiwoomRealtimeClient(KiwoomTokenProvider tokenProvider, JsonMapper jsonMapper,
			MinuteTurnoverTracker tracker) {
		return new KiwoomRealtimeClient(WEBSOCKET_URI, tokenProvider,
				new RealtimeMessages(jsonMapper, Clock.systemUTC()), tracker,
				new KiwoomRealtimeClient.Timing(Duration.ofSeconds(1), Duration.ofMinutes(1), Duration.ofSeconds(30),
						Duration.ofSeconds(90)));
	}
}
