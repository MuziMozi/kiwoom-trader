package com.kiwoom.trader.client;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("kiwoom")
record KiwoomProperties(String appKey, String secretKey, Duration minInterval) {

	boolean hasKeys() {
		return appKey != null && !appKey.isBlank() && secretKey != null && !secretKey.isBlank();
	}

	/** 로그에 키가 찍히지 않도록 값을 숨긴다. */
	@Override
	public String toString() {
		return "KiwoomProperties[hasKeys=" + hasKeys() + ", minInterval=" + minInterval + "]";
	}
}
