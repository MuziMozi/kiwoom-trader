package com.kiwoom.trader.client;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KiwoomProperties.class)
class KiwoomClientConfiguration {

	/** 모의투자 서버. 설정으로 바꿀 수 없게 상수로 둔다. */
	static final String BASE_URL = "https://mockapi.kiwoom.com";

	@Bean
	KiwoomHttp kiwoomHttp(KiwoomProperties properties, JsonMapper jsonMapper) {
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		requestFactory.setReadTimeout(Duration.ofSeconds(10));
		return http(RestClient.builder().requestFactory(requestFactory), properties, jsonMapper,
				Sleeper::threadSleep);
	}

	@Bean
	KiwoomTokenProvider kiwoomTokenProvider(KiwoomHttp http, KiwoomProperties properties) {
		return new KiwoomTokenProvider(http, properties, Clock.systemUTC());
	}

	@Bean
	KiwoomQueryClient kiwoomQueryClient(KiwoomHttp http, KiwoomTokenProvider tokenProvider) {
		return new KiwoomQueryClient(http, tokenProvider, Sleeper::threadSleep);
	}

	@Bean
	KiwoomAccountClient kiwoomAccountClient(KiwoomQueryClient queryClient) {
		return new KiwoomAccountClient(queryClient);
	}

	@Bean
	KiwoomChartClient kiwoomChartClient(KiwoomQueryClient queryClient) {
		return new KiwoomChartClient(queryClient);
	}

	@Bean
	KiwoomStockClient kiwoomStockClient(KiwoomQueryClient queryClient) {
		return new KiwoomStockClient(queryClient);
	}

	@Bean
	KiwoomOrderClient kiwoomOrderClient(KiwoomHttp http, KiwoomQueryClient queryClient,
			KiwoomTokenProvider tokenProvider) {
		return new KiwoomOrderClient(http, queryClient, tokenProvider);
	}

	static KiwoomHttp http(RestClient.Builder builder, KiwoomProperties properties, JsonMapper jsonMapper,
			Sleeper sleeper) {
		RateLimiter rateLimiter = new RateLimiter(properties.minInterval(), System::nanoTime, sleeper);
		return new KiwoomHttp(builder.baseUrl(BASE_URL).build(), jsonMapper, rateLimiter);
	}
}
