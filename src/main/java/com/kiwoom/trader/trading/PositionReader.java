package com.kiwoom.trader.trading;

import java.math.BigDecimal;
import java.util.List;

import com.kiwoom.trader.order.TradeOrder;
import com.kiwoom.trader.strategy.Position;

/** 끝난 주문의 체결 기록을 순서대로 따라가 지금의 매매 상태를 만든다. 상태를 따로 저장하지 않아 어긋나지 않는다. */
final class PositionReader {

	private PositionReader() {
	}

	/** @param orders 한 종목의 끝난 주문. 오래된 것부터 */
	static Position read(List<TradeOrder> orders) {
		Position position = Position.none();
		for (TradeOrder order : orders) {
			if (order.getFilledQuantity() > 0) {
				position = apply(position, order);
			}
		}
		return position;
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
