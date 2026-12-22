package com.kiwoom.trader.trading;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface PositionAdjustmentRepository extends JpaRepository<PositionAdjustment, Long> {

	List<PositionAdjustment> findByStockCodeOrderById(String stockCode);
}
