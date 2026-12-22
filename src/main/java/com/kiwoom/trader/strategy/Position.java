package com.kiwoom.trader.strategy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * 한 종목의 매매 진행 상태. 체결이 확인됐을 때만 새 상태를 만든다.
 * @param buysDone 끝난 매수 차수
 * @param sellsDone 끝난 매도 차수
 * @param quantity 지금 가진 수량
 * @param boughtQuantity 지금까지 산 수량
 * @param boughtAmount 지금까지 산 금액
 * @param closedOn 전량 매도한 날. 보유 중이거나 산 적이 없으면 null
 */
public record Position(int buysDone, int sellsDone, long quantity, long boughtQuantity, BigDecimal boughtAmount,
		BigDecimal lastBuyPrice, BigDecimal firstSellPrice, BigDecimal lastSellPrice, LocalDate closedOn) {

	public static Position none() {
		return new Position(0, 0, 0, 0, BigDecimal.ZERO, null, null, null, null);
	}

	/** 매수 한 차수의 체결이 끝났다. 전량 매도했던 종목이면 처음부터 다시 시작한다. */
	public Position bought(BigDecimal averagePrice, long filledQuantity) {
		requireFill(averagePrice, filledQuantity);
		Position before = closedOn == null ? this : none();
		return new Position(before.buysDone + 1, before.sellsDone, before.quantity + filledQuantity,
				before.boughtQuantity + filledQuantity,
				before.boughtAmount.add(averagePrice.multiply(BigDecimal.valueOf(filledQuantity))), averagePrice,
				before.firstSellPrice, before.lastSellPrice, null);
	}

	/** 매도 한 차수의 체결이 끝났다. */
	public Position sold(BigDecimal averagePrice, long filledQuantity, LocalDate date) {
		requireFill(averagePrice, filledQuantity);
		if (filledQuantity > quantity) {
			throw new IllegalArgumentException("가진 수량보다 많이 팔 수 없습니다");
		}
		long remaining = quantity - filledQuantity;
		return new Position(buysDone, sellsDone + 1, remaining, boughtQuantity, boughtAmount, lastBuyPrice,
				firstSellPrice == null ? averagePrice : firstSellPrice, averagePrice, remaining == 0 ? date : null);
	}

	boolean isHolding() {
		return quantity > 0;
	}

	/** 화면과 로그에 보여 줄 평균 매수가. 판단에는 반올림하지 않은 값을 쓴다. */
	public BigDecimal averageBuyPrice() {
		return boughtAmount.divide(BigDecimal.valueOf(boughtQuantity), 2, RoundingMode.HALF_UP);
	}

	/** 현재가가 평균 매수가보다 percent % 이상 낮은가 */
	boolean isBelowAverageBy(long price, BigDecimal percent) {
		BigDecimal valueAtPrice = BigDecimal.valueOf(price).multiply(BigDecimal.valueOf(boughtQuantity));
		return valueAtPrice.multiply(Percent.HUNDRED)
			.compareTo(boughtAmount.multiply(Percent.HUNDRED.subtract(percent))) <= 0;
	}

	private static void requireFill(BigDecimal averagePrice, long filledQuantity) {
		if (averagePrice.signum() <= 0 || filledQuantity <= 0) {
			throw new IllegalArgumentException("체결된 가격과 수량이 있어야 합니다");
		}
	}
}
