CREATE TABLE trade_order (
    id                  BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    stock_code          VARCHAR(12)  NOT NULL,
    type                VARCHAR(20)  NOT NULL COMMENT 'BUY, SELL, TRAILING_STOP, STOP_LOSS',
    phase               INT          NOT NULL COMMENT '차수. 전부 파는 주문은 0',
    quantity            BIGINT       NOT NULL,
    estimated_amount    BIGINT       NOT NULL COMMENT '주문할 때의 현재가로 어림한 금액(원)',
    reason              VARCHAR(500) NOT NULL COMMENT '매매 판단의 근거',
    order_date          DATE         NOT NULL,
    requested_at        DATETIME(6)  NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    status_reason       VARCHAR(500) NULL,
    order_number        VARCHAR(20)  NULL COMMENT '키움 주문번호. 날마다 다시 쓰일 수 있다',
    filled_quantity     BIGINT       NOT NULL,
    filled_amount       BIGINT       NOT NULL,
    cancel_requested    BOOLEAN      NOT NULL,
    missing_count       INT          NOT NULL COMMENT '미체결 목록에서 연속으로 보이지 않은 횟수',
    unfinished_stock_code VARCHAR(12) GENERATED ALWAYS AS
        (CASE WHEN status IN ('REQUESTED', 'ACCEPTED', 'UNKNOWN') THEN stock_code END) STORED,
    CONSTRAINT uk_trade_order_unfinished UNIQUE (unfinished_stock_code),
    CONSTRAINT uk_trade_order_number UNIQUE (order_date, order_number),
    INDEX ix_trade_order_stock (stock_code, order_date)
);

CREATE TABLE trading_settings (
    id                   INT         NOT NULL PRIMARY KEY,
    stopped              BOOLEAN     NOT NULL COMMENT '긴급 정지',
    max_order_amount     BIGINT      NULL COMMENT '한 번의 매수 한도(원). 정하기 전에는 NULL',
    max_daily_buy_amount BIGINT      NULL COMMENT '하루 매수 한도(원). 정하기 전에는 NULL',
    changed_at           DATETIME(6) NOT NULL
);

-- 처음에는 정지 상태이고 매수 한도가 없다. 사용자가 정해야 주문이 나간다.
INSERT INTO trading_settings (id, stopped, changed_at) VALUES (1, TRUE, CURRENT_TIMESTAMP(6));
