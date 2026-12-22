package com.kiwoom.trader.trading;

import java.util.List;

/**
 * 다시 시작한 결과.
 * @param started 거짓이면 아직 아무것도 시작하지 않았다. unconfirmed 를 사용자에게 확인받아 다시 부른다
 * @param unconfirmed 사용자가 아직 고르지 않은, 바로 나갈 주문
 * @param mismatched 실제 잔고와 기록이 달라 일시정지한 종목코드
 * @param withoutPrice 현재가를 아직 받지 못해 바로 주문될지 알 수 없는 종목코드
 */
public record RestartResult(boolean started, List<PendingOrder> unconfirmed, List<String> mismatched,
		List<String> withoutPrice) {
}
