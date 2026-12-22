package com.kiwoom.trader.order;

import java.time.Clock;
import java.util.List;
import java.util.Set;

import com.kiwoom.trader.client.KiwoomOrderClient;
import com.kiwoom.trader.client.KiwoomOrderClient.Fill;
import org.springframework.boot.test.context.TestComponent;

/** 다른 패키지의 테스트가 실제 주문 서비스를 쓰게 해 준다. */
@TestComponent
public class OrderTestSupport {

	private final TradeOrderRepository orders;
	private final TradingSettingsRepository settings;
	private OrderService service;

	OrderTestSupport(TradeOrderRepository orders, TradingSettingsRepository settings) {
		this.orders = orders;
		this.settings = settings;
	}

	public void clear() {
		orders.deleteAll();
	}

	public OrderService service(KiwoomOrderClient client, Clock clock) {
		service = new OrderService(orders, settings, client, clock);
		return service;
	}

	/** 키움에서 이 결과를 조회했다고 본다. */
	public void track(List<String> openNumbers, List<Fill> fills) {
		service.applyTracking(service.trackableIds(), Set.copyOf(openNumbers), fills);
	}
}
