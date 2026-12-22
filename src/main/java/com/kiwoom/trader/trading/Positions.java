package com.kiwoom.trader.trading;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.kiwoom.trader.order.OrderService;
import com.kiwoom.trader.order.TradeOrder;
import com.kiwoom.trader.strategy.Position;

/**
 * 끝난 주문의 체결 기록과 사용자가 맞춘 수량을 순서대로 따라가 지금의 매매 상태를 만든다.
 * 상태를 따로 저장하지 않아 기록과 어긋나지 않는다.
 */
class Positions {

	private final OrderService orderService;
	private final PositionAdjustmentRepository adjustments;

	Positions(OrderService orderService, PositionAdjustmentRepository adjustments) {
		this.orderService = orderService;
		this.adjustments = adjustments;
	}

	Position read(String stockCode) {
		List<PositionAdjustment> all = adjustments.findByStockCodeOrderById(stockCode);
		Position position = Position.none();
		int next = 0;
		for (TradeOrder order : orderService.finishedOrders(stockCode)) {
			while (next < all.size() && all.get(next).getAfterOrderId() < order.getId()) {
				position = all.get(next++).applyTo(position);
			}
			if (order.getFilledQuantity() > 0) {
				position = apply(position, order);
			}
		}
		for (PositionAdjustment adjustment : all.subList(next, all.size())) {
			position = adjustment.applyTo(position);
		}
		return position;
	}

	/** 끝나지 않은 주문이 없을 때만 부른다. */
	void adjust(String stockCode, long quantity, long averagePrice, LocalDateTime now) {
		List<TradeOrder> orders = orderService.finishedOrders(stockCode);
		long lastOrderId = orders.isEmpty() ? 0 : orders.get(orders.size() - 1).getId();
		adjustments.save(new PositionAdjustment(stockCode, lastOrderId, quantity, averagePrice, now));
	}

	private static Position apply(Position position, TradeOrder order) {
		BigDecimal price = order.averageFillPrice();
		long filled = order.getFilledQuantity();
		long remaining = order.getQuantity() - filled;
		return switch (order.getType()) {
			case BUY -> remaining == 0 ? position.bought(price, filled) : position.partlyBought(price, filled, remaining);
			case SELL -> remaining == 0 ? position.sold(price, filled, order.getOrderDate())
					: position.partlySold(price, filled, remaining, order.getOrderDate());
			case TRAILING_STOP, STOP_LOSS -> position.liquidated(filled, order.getOrderDate());
			case WAIT -> throw new IllegalStateException("주문이 아닌 기록입니다: " + order.getId());
		};
	}
}
