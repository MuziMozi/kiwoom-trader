package com.kiwoom.trader.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;

import com.kiwoom.trader.strategy.Decision;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 주문 하나. 체결 수량과 금액은 키움의 체결 조회 결과로만 바뀐다. */
@Entity
@Table(name = "trade_order")
public class TradeOrder {

	private static final int MAX_TEXT = 500;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	private String stockCode;
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	private Decision.Type type;
	private int phase;
	private long quantity;
	private long estimatedAmount;
	private String reason;
	private LocalDate orderDate;
	private LocalDateTime requestedAt;
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	private OrderStatus status;
	private String statusReason;
	private String orderNumber;
	private long filledQuantity;
	private long filledAmount;
	private boolean cancelRequested;
	private int missingCount;

	protected TradeOrder() {
	}

	TradeOrder(String stockCode, Decision decision, long estimatedAmount, LocalDateTime now) {
		this.stockCode = stockCode;
		this.type = decision.type();
		this.phase = decision.phase();
		this.quantity = decision.quantity();
		this.estimatedAmount = estimatedAmount;
		this.reason = shorten(decision.reason());
		this.orderDate = now.toLocalDate();
		this.requestedAt = now;
		this.status = OrderStatus.REQUESTED;
	}

	void accept(String orderNumber) {
		this.orderNumber = orderNumber;
		change(OrderStatus.ACCEPTED, null);
	}

	void reject(String why) {
		change(OrderStatus.REJECTED, why);
	}

	void markUnknown(String why) {
		change(OrderStatus.UNKNOWN, why);
	}

	void requestCancel() {
		cancelRequested = true;
		missingCount = 0;
	}

	/** 조회한 체결 합계를 반영한다. 전량이면 끝난다. */
	void recordFills(long filledQuantity, long filledAmount) {
		this.filledQuantity = filledQuantity;
		this.filledAmount = filledAmount;
		if (filledQuantity == quantity) {
			change(OrderStatus.FILLED, null);
		}
	}

	void seenOpen() {
		missingCount = 0;
		change(OrderStatus.ACCEPTED, null);
	}

	int missedOnce() {
		return ++missingCount;
	}

	void finishCanceled() {
		change(OrderStatus.CANCELED, null);
	}

	private void change(OrderStatus status, String why) {
		this.status = status;
		this.statusReason = why == null ? null : shorten(why);
	}

	/** 하루 매수 한도에 더할 금액. 끝나지 않았으면 전량이 체결된다고 본다. */
	long amountForLimit() {
		return status.isFinished() ? filledAmount : Math.max(estimatedAmount, filledAmount);
	}

	private static String shorten(String text) {
		return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
	}

	/** 체결 평균가. 체결이 없으면 null */
	public BigDecimal averageFillPrice() {
		return filledQuantity == 0 ? null
				: BigDecimal.valueOf(filledAmount).divide(BigDecimal.valueOf(filledQuantity), 4, RoundingMode.HALF_UP);
	}

	public boolean isBuy() {
		return type == Decision.Type.BUY;
	}

	public Long getId() {
		return id;
	}

	public String getStockCode() {
		return stockCode;
	}

	public Decision.Type getType() {
		return type;
	}

	public int getPhase() {
		return phase;
	}

	public long getQuantity() {
		return quantity;
	}

	public LocalDate getOrderDate() {
		return orderDate;
	}

	LocalDateTime getRequestedAt() {
		return requestedAt;
	}

	public OrderStatus getStatus() {
		return status;
	}

	public String getStatusReason() {
		return statusReason;
	}

	public String getOrderNumber() {
		return orderNumber;
	}

	public long getFilledQuantity() {
		return filledQuantity;
	}

	public long getFilledAmount() {
		return filledAmount;
	}

	public boolean isCancelRequested() {
		return cancelRequested;
	}
}
