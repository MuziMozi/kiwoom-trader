package com.kiwoom.trader.order;

import java.time.LocalDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 긴급 정지 상태. 한 줄만 있다. */
@Entity
@Table(name = "trading_switch")
class TradingSwitch {

	static final int ID = 1;

	@Id
	private int id;
	private boolean stopped;
	private LocalDateTime changedAt;

	protected TradingSwitch() {
	}

	boolean isStopped() {
		return stopped;
	}

	void change(boolean stopped, LocalDateTime now) {
		this.stopped = stopped;
		this.changedAt = now;
	}
}
