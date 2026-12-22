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
 * @param unfinished 일부만 체결된 채 취소된 차수. 없으면 null
 */
public record Position(int buysDone, int sellsDone, long quantity, long boughtQuantity, BigDecimal boughtAmount,
		BigDecimal lastBuyPrice, BigDecimal firstSellPrice, BigDecimal lastSellPrice, LocalDate closedOn,
		Unfinished unfinished) {

	/**
	 * 일부만 체결된 채 취소된 차수. 조건이 다시 맞으면 남은 수량만 주문한다.
	 * @param remaining 더 주문할 수량
	 */
	public record Unfinished(boolean buy, long filledQuantity, BigDecimal filledAmount, long remaining) {
	}

	public static Position none() {
		return new Position(0, 0, 0, 0, BigDecimal.ZERO, null, null, null, null, null);
	}

	/** 매수 한 차수의 체결이 끝났다. 전량 매도했던 종목이면 처음부터 다시 시작한다. */
	public Position bought(BigDecimal averagePrice, long filledQuantity) {
		requireFill(averagePrice, filledQuantity);
		Position before = closedOn == null ? this : none();
		return before.addBought(averagePrice, filledQuantity, before.buysDone + 1,
				before.phasePrice(true, averagePrice, filledQuantity), null);
	}

	/** 매수 한 차수가 일부만 체결되고 취소됐다. 차수는 끝나지 않는다. */
	public Position partlyBought(BigDecimal averagePrice, long filledQuantity, long remaining) {
		requireFill(averagePrice, filledQuantity);
		Position before = closedOn == null ? this : none();
		return before.addBought(averagePrice, filledQuantity, before.buysDone, before.lastBuyPrice,
				before.addUnfinished(true, averagePrice, filledQuantity, remaining));
	}

	private Position addBought(BigDecimal averagePrice, long filledQuantity, int buysDone, BigDecimal lastBuyPrice,
			Unfinished unfinished) {
		return new Position(buysDone, sellsDone, quantity + filledQuantity, boughtQuantity + filledQuantity,
				boughtAmount.add(averagePrice.multiply(BigDecimal.valueOf(filledQuantity))), lastBuyPrice,
				firstSellPrice, lastSellPrice, null, unfinished);
	}

	/** 매도 한 차수의 체결이 끝났다. */
	public Position sold(BigDecimal averagePrice, long filledQuantity, LocalDate date) {
		requireFill(averagePrice, filledQuantity);
		BigDecimal price = phasePrice(false, averagePrice, filledQuantity);
		return reduce(filledQuantity, date, sellsDone + 1, firstSellPrice == null ? price : firstSellPrice, price,
				null);
	}

	/** 매도 한 차수가 일부만 체결되고 취소됐다. 차수는 끝나지 않는다. */
	public Position partlySold(BigDecimal averagePrice, long filledQuantity, long remaining, LocalDate date) {
		requireFill(averagePrice, filledQuantity);
		return reduce(filledQuantity, date, sellsDone, firstSellPrice, lastSellPrice,
				addUnfinished(false, averagePrice, filledQuantity, remaining));
	}

	/** 손절이나 트레일링 스탑으로 팔았다. 차수와 관계없이 수량만 준다. */
	public Position liquidated(long filledQuantity, LocalDate date) {
		return reduce(filledQuantity, date, sellsDone, firstSellPrice, lastSellPrice, unfinished);
	}

	/**
	 * 직접 매매해 달라진 실제 수량에 맞춘다. 차수는 그대로 둔다.
	 * @param averagePrice 늘어난 수량을 산 가격으로 볼 값. 줄었으면 쓰지 않는다
	 */
	public Position adjustedTo(long actualQuantity, BigDecimal averagePrice, LocalDate date) {
		if (actualQuantity == quantity) {
			return this;
		}
		if (actualQuantity < quantity) {
			return liquidated(quantity - actualQuantity, date);
		}
		requireFill(averagePrice, actualQuantity - quantity);
		Position before = closedOn == null ? this : none();
		return before.addBought(averagePrice, actualQuantity - quantity, before.buysDone, before.lastBuyPrice,
				before.unfinished);
	}

	private Position reduce(long filledQuantity, LocalDate date, int sellsDone, BigDecimal firstSellPrice,
			BigDecimal lastSellPrice, Unfinished unfinished) {
		if (filledQuantity <= 0 || filledQuantity > quantity) {
			throw new IllegalArgumentException("가진 수량보다 많이 팔 수 없습니다");
		}
		long left = quantity - filledQuantity;
		return new Position(buysDone, sellsDone, left, boughtQuantity, boughtAmount, lastBuyPrice, firstSellPrice,
				lastSellPrice, left == 0 ? date : null, left == 0 ? null : unfinished);
	}

	private Unfinished addUnfinished(boolean buy, BigDecimal averagePrice, long filledQuantity, long remaining) {
		Unfinished before = unfinished(buy);
		return new Unfinished(buy, before.filledQuantity() + filledQuantity,
				before.filledAmount().add(averagePrice.multiply(BigDecimal.valueOf(filledQuantity))), remaining);
	}

	/** 나눠 주문한 차수의 체결가는 앞서 체결된 수량까지 합친 평균이다. */
	private BigDecimal phasePrice(boolean buy, BigDecimal averagePrice, long filledQuantity) {
		Unfinished before = unfinished(buy);
		if (before.filledQuantity() == 0) {
			return averagePrice;
		}
		return before.filledAmount()
			.add(averagePrice.multiply(BigDecimal.valueOf(filledQuantity)))
			.divide(BigDecimal.valueOf(before.filledQuantity() + filledQuantity), 4, RoundingMode.HALF_UP);
	}

	private Unfinished unfinished(boolean buy) {
		return unfinished != null && unfinished.buy() == buy ? unfinished
				: new Unfinished(buy, 0, BigDecimal.ZERO, 0);
	}

	/** 이번 차수에 더 주문할 수량. 취소된 차수가 없으면 0 */
	long remainingToOrder(boolean buy) {
		return unfinished(buy).remaining();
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
