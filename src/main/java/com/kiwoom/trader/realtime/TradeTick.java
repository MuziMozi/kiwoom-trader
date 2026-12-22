package com.kiwoom.trader.realtime;

import java.time.LocalDateTime;

/** 실시간 체결 한 건. 시각은 한국 시간, 가격은 원, 거래량은 주. */
public record TradeTick(String stockCode, LocalDateTime tradedAt, long price, long cumulativeVolume) {
}
