package com.kiwoom.trader.order;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 매수 한도(원). 매도에는 적용하지 않는다.
 * @param maxOrderAmount 한 번의 주문
 * @param maxDailyBuyAmount 하루 매수 합계
 */
@Validated
@ConfigurationProperties("trading.limits")
public record OrderLimits(@Positive long maxOrderAmount, @Positive long maxDailyBuyAmount) {
}
