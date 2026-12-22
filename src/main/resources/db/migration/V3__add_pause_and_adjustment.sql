ALTER TABLE watched_stock
    ADD COLUMN paused       BOOLEAN      NOT NULL DEFAULT FALSE COMMENT '일시정지. 매수, 매도, 손절을 모두 하지 않는다',
    ADD COLUMN pause_reason VARCHAR(200) NULL;

-- 사용자가 키움 앱에서 직접 매매해 달라진 수량을 기록에 맞춘 내역
CREATE TABLE position_adjustment (
    id             BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    stock_code     VARCHAR(12) NOT NULL,
    after_order_id BIGINT      NOT NULL COMMENT '이 주문까지 반영한 뒤에 맞췄다. 주문이 없었으면 0',
    quantity       BIGINT      NOT NULL COMMENT '맞춘 뒤의 보유 수량',
    average_price  BIGINT      NOT NULL COMMENT '그때 키움 잔고의 매입가(원). 보유가 없으면 0',
    adjusted_at    DATETIME(6) NOT NULL,
    INDEX ix_position_adjustment_stock (stock_code)
);
