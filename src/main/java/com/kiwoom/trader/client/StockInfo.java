package com.kiwoom.trader.client;

/**
 * @param previousClose 오늘의 기준가(원). 권리락 같은 조정이 없으면 전일 종가와 같다
 * @param marketCap 전일 시가총액(억원). 1억원 미만은 버린다
 */
public record StockInfo(String stockCode, String name, long previousClose, long marketCap) {
}
