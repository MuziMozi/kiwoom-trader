package com.kiwoom.trader.trading;

import java.time.Clock;

import com.kiwoom.trader.client.KiwoomAccountClient;
import com.kiwoom.trader.client.KiwoomStockClient;
import com.kiwoom.trader.order.OrderService;
import com.kiwoom.trader.realtime.KiwoomRealtimeClient;
import com.kiwoom.trader.realtime.MinuteTurnoverTracker;
import com.kiwoom.trader.strategy.TradingStrategy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 시세 확인(kiwoom.check-realtime)으로 실행하면 자동 매매를 켜지 않는다. 같은 실시간 연결을 쓰기 때문이다. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "kiwoom.check-realtime", havingValue = "false", matchIfMissing = true)
@EnableConfigurationProperties(TradingRules.class)
class TradingConfiguration {

	@Bean
	DailyStockInfo dailyStockInfo(KiwoomStockClient client) {
		return new DailyStockInfo(client, Clock.systemUTC());
	}

	@Bean
	Positions positions(OrderService orderService, PositionAdjustmentRepository adjustments) {
		return new Positions(orderService, adjustments);
	}

	@Bean
	TradingControl tradingControl(WatchedStockRepository watchedStocks, OrderService orderService,
			KiwoomAccountClient accountClient, TradingEngine engine, Positions positions) {
		return new TradingControl(watchedStocks, orderService, accountClient, engine, positions, Clock.systemUTC());
	}

	@Bean
	TradingEngine tradingEngine(WatchedStockRepository watchedStocks, OrderService orderService,
			KiwoomRealtimeClient realtimeClient, MinuteTurnoverTracker tracker, DailyStockInfo stockInfo,
			TradingRules rules, Positions positions) {
		return new TradingEngine(watchedStocks, orderService, realtimeClient, tracker, stockInfo,
				rules.thresholds().map(TradingStrategy::new), positions, Clock.systemUTC());
	}
}
