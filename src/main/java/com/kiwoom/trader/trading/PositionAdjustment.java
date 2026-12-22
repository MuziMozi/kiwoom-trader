package com.kiwoom.trader.trading;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.kiwoom.trader.strategy.Position;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 사용자가 키움 앱에서 직접 매매한 수량을 기록에 반영한 내역. */
@Entity
@Table(name = "position_adjustment")
class PositionAdjustment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	private String stockCode;
	private long afterOrderId;
	private long quantity;
	private long averagePrice;
	private LocalDateTime adjustedAt;

	protected PositionAdjustment() {
	}

	PositionAdjustment(String stockCode, long afterOrderId, long quantity, long averagePrice, LocalDateTime now) {
		this.stockCode = stockCode;
		this.afterOrderId = afterOrderId;
		this.quantity = quantity;
		this.averagePrice = averagePrice;
		this.adjustedAt = now;
	}

	long getAfterOrderId() {
		return afterOrderId;
	}

	Position applyTo(Position position) {
		return position.adjustedTo(quantity, BigDecimal.valueOf(averagePrice), adjustedAt.toLocalDate());
	}
}
