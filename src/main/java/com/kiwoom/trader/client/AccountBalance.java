package com.kiwoom.trader.client;

import java.math.BigDecimal;
import java.util.List;

/** 계좌 평가 잔고. 금액은 원, 수익률은 %. */
public record AccountBalance(long totalPurchaseAmount, long totalEvaluationAmount, long totalProfitLoss,
		BigDecimal totalReturnRate, List<Holding> holdings) {

	public record Holding(String stockCode, String stockName, long quantity, long tradableQuantity,
			long averagePurchasePrice, long currentPrice, long profitLoss, BigDecimal returnRate) {
	}
}
