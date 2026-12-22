package com.kiwoom.trader.order;

import java.util.EnumSet;
import java.util.Set;

public enum OrderStatus {
	/** 기록했고 아직 응답을 받지 못함 */
	REQUESTED,
	/** 키움이 접수함. 체결은 아니다 */
	ACCEPTED,
	/** 접수나 체결 여부를 알 수 없어 사람이 확인해야 함 */
	UNKNOWN,
	/** 전량 체결 */
	FILLED,
	/** 남은 수량이 취소됨. 일부 체결됐을 수 있다 */
	CANCELED,
	/** 키움이 거부함 */
	REJECTED;

	/** V1 마이그레이션의 unfinished_stock_code 와 같아야 한다. */
	static final Set<OrderStatus> UNFINISHED = EnumSet.of(REQUESTED, ACCEPTED, UNKNOWN);
	static final Set<OrderStatus> FINISHED = EnumSet.complementOf(EnumSet.copyOf(UNFINISHED));

	public boolean isFinished() {
		return !UNFINISHED.contains(this);
	}
}
