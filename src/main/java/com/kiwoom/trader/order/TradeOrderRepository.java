package com.kiwoom.trader.order;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface TradeOrderRepository extends JpaRepository<TradeOrder, Long> {

	List<TradeOrder> findByStatusIn(Collection<OrderStatus> statuses);

	List<TradeOrder> findByStockCodeAndStatusInOrderById(String stockCode, Collection<OrderStatus> statuses);

	boolean existsByStockCodeAndStatusIn(String stockCode, Collection<OrderStatus> statuses);

	List<TradeOrder> findByStockCodeAndOrderDateAndStatus(String stockCode, LocalDate orderDate, OrderStatus status);

	List<TradeOrder> findByOrderDate(LocalDate orderDate);
}
