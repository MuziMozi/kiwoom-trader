package com.kiwoom.trader.trading;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WatchedStockRepository extends JpaRepository<WatchedStock, Long> {

	Optional<WatchedStock> findByStockCode(String stockCode);
}
