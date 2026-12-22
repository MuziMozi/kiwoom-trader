package com.kiwoom.trader.client;

import java.time.LocalDateTime;

/** 키움이 제공하는 1분봉. 가격은 원, 거래량은 주. */
public record MinuteBar(LocalDateTime time, long closePrice, long volume) {
}
