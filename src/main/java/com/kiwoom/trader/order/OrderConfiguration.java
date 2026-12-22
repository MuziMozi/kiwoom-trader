package com.kiwoom.trader.order;

import java.time.Clock;

import com.kiwoom.trader.client.KiwoomOrderClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class OrderConfiguration {

	@Bean
	OrderService orderService(TradeOrderRepository orders, TradingSettingsRepository settings,
			KiwoomOrderClient client) {
		return new OrderService(orders, settings, client, Clock.systemUTC());
	}

	@Bean
	OrderTracker orderTracker(OrderService orderService, KiwoomOrderClient client) {
		return new OrderTracker(orderService, client);
	}
}
