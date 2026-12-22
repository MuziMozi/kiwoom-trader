package com.kiwoom.trader.order;

import org.springframework.data.jpa.repository.JpaRepository;

interface TradingSettingsRepository extends JpaRepository<TradingSettings, Integer> {
}
