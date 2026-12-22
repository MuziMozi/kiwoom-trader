package com.kiwoom.trader.realtime;

import java.util.Set;

interface RealtimeListener {

	void onTrade(TradeTick tick);

	/** 이 종목들의 체결을 빠짐없이 받았다고 볼 수 없게 되었다. (연결 끊김, 등록 변경) */
	void onInterrupted(Set<String> stockCodes);
}
