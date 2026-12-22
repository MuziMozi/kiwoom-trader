CREATE TABLE watched_stock (
    id            BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    stock_code    VARCHAR(12)   NOT NULL,
    name          VARCHAR(100)  NOT NULL,
    budget        BIGINT        NOT NULL COMMENT '전체 매수금액(원). 0이면 사지 않는다',
    trailing_stop DECIMAL(5, 2) NOT NULL COMMENT '1차 매도 체결가 대비 하락률(%)',
    stop_loss     DECIMAL(5, 2) NULL COMMENT '평균 매수가 대비 하락률(%). NULL이면 손절하지 않는다',
    CONSTRAINT uk_watched_stock_code UNIQUE (stock_code)
);

CREATE TABLE watched_stock_buy_phase (
    stock_id     BIGINT        NOT NULL,
    phase_index  INT           NOT NULL COMMENT '0이 1차',
    ratio        DECIMAL(5, 2) NOT NULL COMMENT '비율(%)',
    move_percent DECIMAL(5, 2) NULL COMMENT '직전 차수 체결가 대비 하락률(%). 1차는 NULL',
    PRIMARY KEY (stock_id, phase_index),
    CONSTRAINT fk_buy_phase_stock FOREIGN KEY (stock_id) REFERENCES watched_stock (id)
);

CREATE TABLE watched_stock_sell_phase (
    stock_id     BIGINT        NOT NULL,
    phase_index  INT           NOT NULL COMMENT '0이 1차',
    ratio        DECIMAL(5, 2) NOT NULL COMMENT '비율(%)',
    move_percent DECIMAL(5, 2) NULL COMMENT '직전 차수 체결가 대비 상승률(%). 1차는 NULL',
    PRIMARY KEY (stock_id, phase_index),
    CONSTRAINT fk_sell_phase_stock FOREIGN KEY (stock_id) REFERENCES watched_stock (id)
);
