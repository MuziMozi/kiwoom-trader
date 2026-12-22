package com.kiwoom.trader.order;

import java.time.Clock;

import com.kiwoom.trader.client.KiwoomOrderClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(OrderLimits.class)
class OrderConfiguration {

	@Bean
	OrderService orderService(TradeOrderRepository orders, TradingSwitchRepository switches, KiwoomOrderClient client,
			OrderLimits limits) {
		return new OrderService(orders, switches, client, limits, Clock.systemUTC());
	}

	@Bean
	OrderTracker orderTracker(OrderService orderService, KiwoomOrderClient client) {
		return new OrderTracker(orderService, client);
	}
}
