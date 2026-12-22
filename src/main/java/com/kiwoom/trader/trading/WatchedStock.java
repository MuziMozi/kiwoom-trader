package com.kiwoom.trader.trading;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.kiwoom.trader.strategy.BuyPlan;
import com.kiwoom.trader.strategy.Phase;
import com.kiwoom.trader.strategy.SellPlan;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

/** 관심종목과 종목별 매매 설정. */
@Entity
@Table(name = "watched_stock")
public class WatchedStock {

	private static final BigDecimal DEFAULT_TRAILING_STOP = new BigDecimal("2");

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	private String stockCode;
	private String name;
	private long budget;
	private BigDecimal trailingStop;
	private BigDecimal stopLoss;
	private boolean paused;
	private String pauseReason;
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "watched_stock_buy_phase", joinColumns = @JoinColumn(name = "stock_id"))
	@OrderColumn(name = "phase_index")
	private List<PhaseSetting> buyPhases = new ArrayList<>();
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "watched_stock_sell_phase", joinColumns = @JoinColumn(name = "stock_id"))
	@OrderColumn(name = "phase_index")
	private List<PhaseSetting> sellPhases = new ArrayList<>();

	protected WatchedStock() {
	}

	/** 매수금액을 정하기 전에는 사지 않는다. */
	public WatchedStock(String stockCode, String name) {
		this.stockCode = stockCode;
		this.name = name;
		changeBuyPlan(new BuyPlan(0, List.of(Phase.first("100"))));
		changeSellPlan(new SellPlan(List.of(Phase.first("100")), DEFAULT_TRAILING_STOP, Optional.empty()));
	}

	public void changeBuyPlan(BuyPlan plan) {
		budget = plan.budget();
		buyPhases.clear();
		plan.phases().forEach(phase -> buyPhases.add(new PhaseSetting(phase)));
	}

	public void changeSellPlan(SellPlan plan) {
		trailingStop = plan.trailingStop();
		stopLoss = plan.stopLoss().orElse(null);
		sellPhases.clear();
		plan.phases().forEach(phase -> sellPhases.add(new PhaseSetting(phase)));
	}

	public BuyPlan buyPlan() {
		return new BuyPlan(budget, buyPhases.stream().map(PhaseSetting::toPhase).toList());
	}

	public SellPlan sellPlan() {
		return new SellPlan(sellPhases.stream().map(PhaseSetting::toPhase).toList(), trailingStop,
				Optional.ofNullable(stopLoss));
	}

	void pause(String reason) {
		paused = true;
		pauseReason = reason;
	}

	void unpause() {
		paused = false;
		pauseReason = null;
	}

	public boolean isPaused() {
		return paused;
	}

	public String getPauseReason() {
		return pauseReason;
	}

	public String getStockCode() {
		return stockCode;
	}

	public String getName() {
		return name;
	}
}
