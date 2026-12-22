package com.kiwoom.trader.order;

import java.time.LocalDateTime;
import java.util.Optional;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 모든 종목에 적용하는 설정. 한 줄만 있다. */
@Entity
@Table(name = "trading_settings")
class TradingSettings {

	static final int ID = 1;

	@Id
	private int id;
	private boolean stopped;
	/** 한도 두 개는 함께 정하며, 정하기 전에는 둘 다 null */
	private Long maxOrderAmount;
	private Long maxDailyBuyAmount;
	private LocalDateTime changedAt;

	protected TradingSettings() {
	}

	boolean isStopped() {
		return stopped;
	}

	Optional<BuyLimits> buyLimits() {
		return maxOrderAmount == null || maxDailyBuyAmount == null ? Optional.empty()
				: Optional.of(new BuyLimits(maxOrderAmount, maxDailyBuyAmount));
	}

	void changeStopped(boolean stopped, LocalDateTime now) {
		this.stopped = stopped;
		this.changedAt = now;
	}

	void changeBuyLimits(BuyLimits limits, LocalDateTime now) {
		this.maxOrderAmount = limits.perOrder();
		this.maxDailyBuyAmount = limits.perDay();
		this.changedAt = now;
	}
}
