package com.kiwoom.trader.order;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.kiwoom.trader.client.KiwoomApiException;
import com.kiwoom.trader.client.KiwoomOrderClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

/** 끝나지 않은 주문이 있을 때만 키움에 체결을 확인한다. */
class OrderTracker {

	private static final Logger log = LoggerFactory.getLogger(OrderTracker.class);

	private final OrderService orderService;
	private final KiwoomOrderClient client;
	private String lastError;

	OrderTracker(OrderService orderService, KiwoomOrderClient client) {
		this.orderService = orderService;
		this.client = client;
	}

	@EventListener(ApplicationReadyEvent.class)
	void recover() {
		orderService.recoverInterrupted();
	}

	@Scheduled(fixedDelay = 1000)
	void track() {
		List<Long> ids = orderService.trackableIds();
		if (ids.isEmpty()) {
			return;
		}
		try {
			// 순서가 중요하다. 미체결에서 사라진 주문의 체결은 그 뒤에 조회해야 빠지지 않는다
			Set<String> open = new HashSet<>(client.openOrderNumbers());
			orderService.applyTracking(ids, open, client.fills());
			lastError = null;
		}
		catch (KiwoomApiException e) {
			// 1초마다 같은 오류를 남기지 않는다
			if (!e.getMessage().equals(lastError)) {
				log.error("체결을 확인하지 못했습니다. 계속 다시 시도합니다: {}", e.getMessage());
				lastError = e.getMessage();
			}
		}
	}
}
