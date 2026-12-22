package com.kiwoom.trader.trading;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WatchedStockRepository extends JpaRepository<WatchedStock, Long> {
}
