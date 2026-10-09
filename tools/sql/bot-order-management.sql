-- 기존 DB에만 적용하는 추가 DDL. 백업과 대상 스키마를 확인한 뒤 애플리케이션을 중지하고 실행한다.
-- V1 전체 재실행·기존 테이블 삭제·데이터 초기화·자산 재시드는 하지 않는다.
-- 네 테이블의 존재 여부와 SHOW CREATE TABLE을 먼저 확인한다. 이미 같은 구조면 다시 실행하지 않는다.
-- 모멘텀의 유지 경계와 실제 체결 검사 위치. 주문 시간 제한과 독립적으로 복구한다.
CREATE TABLE momentum_bot_state
(
    bot_id                    BIGINT       NOT NULL,
    player_id                 BIGINT       NOT NULL,
    direction                 VARCHAR(4)   NULL,
    boundary_pt               BIGINT       NOT NULL,
    boundary_applied_trade_id BIGINT       NULL,
    boundary_applied_at       DATETIME(6)  NULL,
    last_checked_trade_id     BIGINT       NULL,
    invalidated_at            DATETIME(6)  NULL,
    last_signal_key           VARCHAR(191) NULL,
    basis                     JSON         NULL,
    reason                    VARCHAR(80)  NULL,
    updated_at                DATETIME(6)  NOT NULL,
    PRIMARY KEY (bot_id),
    FOREIGN KEY (bot_id) REFERENCES bot_config (bot_id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

-- 취소·FT 이후에도 경기별 평점 관측과 사용한 계단을 유지한다.
CREATE TABLE panic_bot_state
(
    bot_id               BIGINT      NOT NULL,
    fixture_id           BIGINT      NOT NULL,
    player_id            BIGINT      NOT NULL,
    baseline_seen        BOOLEAN     NOT NULL,
    last_rating_milli    INT         NULL,
    buy_watermark_milli  INT         NOT NULL,
    sell_watermark_milli INT         NOT NULL,
    external_team_id     BIGINT      NULL,
    updated_at           DATETIME(6) NOT NULL,
    PRIMARY KEY (bot_id, fixture_id),
    FOREIGN KEY (bot_id) REFERENCES bot_config (bot_id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

-- 두 전략이 공유하는 고정 주문 의도·근거·실제 주문 연결. 체결 수량은 orders·trade가 정본이다.
CREATE TABLE bot_order_signal
(
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    bot_id      BIGINT       NOT NULL,
    player_id   BIGINT       NOT NULL,
    strategy    VARCHAR(16)  NOT NULL,
    signal_key  VARCHAR(191) NOT NULL,
    fixture_id  BIGINT       NULL,
    side        VARCHAR(4)   NULL,
    price_pt    BIGINT       NULL,
    quantity    BIGINT       NULL,
    budget_unit BIGINT       NOT NULL,
    status      VARCHAR(16)  NOT NULL,
    order_id    BIGINT       NULL,
    end_reason  VARCHAR(80)  NULL,
    evidence    JSON         NOT NULL,
    created_at  DATETIME(6)  NOT NULL,
    updated_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bot_order_signal_basis (bot_id, signal_key),
    UNIQUE KEY uk_bot_order_signal_order (order_id),
    KEY idx_bot_order_signal_pending (status, bot_id, player_id),
    FOREIGN KEY (bot_id) REFERENCES bot_config (bot_id),
    FOREIGN KEY (player_id) REFERENCES player (id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id),
    FOREIGN KEY (order_id) REFERENCES orders (id)
);

-- 관측 기록은 판단·의도와 같은 트랜잭션에서 저장한다.
CREATE TABLE bot_input_observation
(
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    bot_id      BIGINT       NOT NULL,
    input_kind  VARCHAR(16)  NOT NULL,
    input_key   VARCHAR(191) NOT NULL,
    fixture_id  BIGINT       NULL,
    received_at DATETIME(6)  NOT NULL,
    observed_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bot_input_observation_input (bot_id, input_kind, input_key),
    KEY idx_bot_input_observation_fixture (fixture_id, bot_id),
    FOREIGN KEY (bot_id) REFERENCES bot_config (bot_id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id)
);
