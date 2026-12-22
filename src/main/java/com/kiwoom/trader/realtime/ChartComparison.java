package com.kiwoom.trader.realtime;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.kiwoom.trader.client.MinuteBar;

/** 직접 계산한 1분 거래를 키움 1분봉과 비교한 결과. */
record ChartComparison(int compared, int volumeMatches, int priceMatches, long ourVolume, long chartVolume,
		List<String> differences) {

	/** @param barOffset 키움 봉의 시각이 구간의 시작보다 얼마나 뒤인지 */
	static ChartComparison of(List<MinuteTurnover> minutes, List<MinuteBar> bars, Duration barOffset) {
		Map<LocalDateTime, MinuteBar> barsByMinute = bars.stream()
			.collect(Collectors.toMap(bar -> bar.time().minus(barOffset), bar -> bar, (first, second) -> first));
		List<MinuteTurnover> comparable = minutes.stream()
			.filter(minute -> barsByMinute.containsKey(minute.minute()))
			.toList();
		int volumeMatches = 0;
		int priceMatches = 0;
		long ourVolume = 0;
		long chartVolume = 0;
		List<String> differences = new ArrayList<>();
		for (MinuteTurnover minute : comparable) {
			MinuteBar bar = barsByMinute.get(minute.minute());
			boolean sameVolume = minute.volume() == bar.volume();
			boolean samePrice = minute.price() == bar.closePrice();
			volumeMatches += sameVolume ? 1 : 0;
			priceMatches += samePrice ? 1 : 0;
			ourVolume += minute.volume();
			chartVolume += bar.volume();
			if (!sameVolume || !samePrice) {
				differences.add("%s 거래량 %d / 봉 %d, 종가 %d / 봉 %d".formatted(minute.minute().toLocalTime(),
						minute.volume(), bar.volume(), minute.price(), bar.closePrice()));
			}
		}
		return new ChartComparison(comparable.size(), volumeMatches, priceMatches, ourVolume, chartVolume, differences);
	}

	String summary() {
		return "비교 %d분, 거래량 일치 %d분, 종가 일치 %d분, 거래량 합계 %d / 봉 %d".formatted(compared, volumeMatches,
				priceMatches, ourVolume, chartVolume);
	}
}
