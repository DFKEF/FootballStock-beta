-- 특별한 말 없으면 V1에서 모든 변경 사항을 적용할 것.
-- 만약 V2 이딴거 쳐 만들면 다라이에 펀치 날린다

-- 계정. 봇도 같은 테이블에 role=BOT으로 들어간다 (D9).
CREATE TABLE member
(
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    nickname        VARCHAR(20)  NOT NULL UNIQUE,
    role            VARCHAR(20)  NOT NULL,
    profile_img_url VARCHAR(255),
    created_at      DATETIME(6)  NOT NULL,
    withdrawn_at    DATETIME(6)  NULL,
    PRIMARY KEY (id)
);

-- 회원별 알림 수신 여부와 화면 설정. 설정이 없는 기존 회원은 기본값을 사용한다.
CREATE TABLE member_settings
(
    member_id                          BIGINT      NOT NULL,
    trade_notification_enabled         BOOLEAN     NOT NULL DEFAULT TRUE,
    dividend_notification_enabled      BOOLEAN     NOT NULL DEFAULT TRUE,
    fixture_notification_enabled       BOOLEAN     NOT NULL DEFAULT TRUE,
    player_status_notification_enabled BOOLEAN     NOT NULL DEFAULT FALSE,
    theme                              VARCHAR(10) NOT NULL DEFAULT 'LIGHT',
    default_chart                      VARCHAR(10) NOT NULL DEFAULT 'LINE',
    PRIMARY KEY (member_id),
    FOREIGN KEY (member_id) REFERENCES member (id)
);

CREATE TABLE wallet
(
    member_id      BIGINT NOT NULL,
    balance        BIGINT NOT NULL,
    locked_balance BIGINT NOT NULL,
    version        BIGINT NOT NULL,
    PRIMARY KEY (member_id),
    FOREIGN KEY (member_id) REFERENCES member (id)
);

-- 회원별 UI 알림. 읽음은 read_at으로 기록하고 삭제 요청은 행을 실제로 지운다 (D47).
CREATE TABLE notification
(
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    member_id   BIGINT       NOT NULL,
    type        VARCHAR(30)  NOT NULL,
    title       VARCHAR(100) NOT NULL,
    message     VARCHAR(500) NOT NULL,
    amount_unit BIGINT       NULL,
    source_key  VARCHAR(128) NOT NULL,
    player_count INT        NULL,
    read_at     DATETIME(6)  NULL,
    created_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification_source (member_id, type, source_key),
    INDEX idx_notification_member_created (member_id, created_at, id),
    FOREIGN KEY (member_id) REFERENCES member (id)
);

-- ERD에 추가해야함 (3)
-- 일별 마감 총자산 (D18) — 일일 리더보드의 분모와 대시보드 자산 추이가 같이 쓴다.
-- 마감은 UTC 00:00이고 snapshot_date는 그 직전 UTC 날짜다.
-- 시장조성 봇도 적재한다 — 순위에서만 빼고, 유동성 공급 비용 시계열은 남긴다 (D44).
CREATE TABLE member_daily_asset_snapshot
(
    member_id     BIGINT NOT NULL,
    snapshot_date DATE   NOT NULL,
    total_asset   BIGINT NOT NULL,
    PRIMARY KEY (member_id, snapshot_date),
    FOREIGN KEY (member_id) REFERENCES member (id)
);

CREATE TABLE player
(
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    external_player_id BIGINT       UNIQUE,
    external_team_id   BIGINT,
    name               VARCHAR(255) NOT NULL,
    photo_url          VARCHAR(255),
    team               VARCHAR(255) NOT NULL,
    position           VARCHAR(20)  NOT NULL,
    market_value_eur_k INT          NOT NULL,
    listing_price      BIGINT       NOT NULL,
    total_shares       BIGINT       NOT NULL,
    es0_baseline_milli BIGINT       NOT NULL,
    dividend_unit      BIGINT       NOT NULL,
    participation_baseline_ppm BIGINT NULL,
    bot_intensity      VARCHAR(10)  NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    trading_stop_reason VARCHAR(255) NULL,
    trading_stopped_at DATETIME(6)   NULL,
    listed_at          DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE holding
(
    member_id       BIGINT NOT NULL,
    player_id       BIGINT NOT NULL,
    quantity        BIGINT NOT NULL,
    locked_quantity BIGINT NOT NULL,
    total_cost      BIGINT NOT NULL,
    version         BIGINT NOT NULL,
    PRIMARY KEY (member_id, player_id),
    FOREIGN KEY (member_id) REFERENCES member (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

CREATE TABLE watchlist_folder
(
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    member_id  BIGINT      NOT NULL,
    name       VARCHAR(50) NOT NULL,
    sort_order INT         NOT NULL,
    PRIMARY KEY (id),
    FOREIGN KEY (member_id) REFERENCES member (id)
);

CREATE TABLE watchlist_folder_item
(
    folder_id  BIGINT      NOT NULL,
    player_id  BIGINT      NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (folder_id, player_id),
    FOREIGN KEY (folder_id) REFERENCES watchlist_folder (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

-- 수량 기반 MM 종목 상태. N(net_sold_quantity)은 실제 MM 체결로만 바뀐다.
CREATE TABLE mm_ladder_state
(
    player_id         BIGINT      NOT NULL,
    market_maker_id   BIGINT      NOT NULL,
    listing_price_pt  BIGINT      NOT NULL,
    step_quantity     BIGINT      NOT NULL,
    half_spread_pt    BIGINT      NOT NULL,
    step_pt           BIGINT      NOT NULL,
    net_sold_quantity BIGINT      NOT NULL,
    sell_reason       VARCHAR(30),
    buy_reason        VARCHAR(30),
    quote_reason_updated_at DATETIME(6),
    created_at        DATETIME(6) NOT NULL,
    PRIMARY KEY (player_id),
    FOREIGN KEY (player_id) REFERENCES player (id),
    FOREIGN KEY (market_maker_id) REFERENCES member (id)
);

-- Value 봇별로 마지막으로 반영한 전망과 BUY 잠금.
CREATE TABLE value_bot_state
(
    bot_id                         BIGINT      NOT NULL,
    player_id                      BIGINT      NOT NULL,
    observed_fixture_count         INT         NOT NULL,
    last_fixture_id                BIGINT,
    participation_ppm              BIGINT      NOT NULL,
    playing_dividend_unit          BIGINT      NOT NULL,
    expected_dividend_unit         BIGINT      NOT NULL,
    fair_value_pt                  BIGINT      NOT NULL,
    previous_fixture_fair_value_pt BIGINT      NOT NULL,
    buy_locked                     BOOLEAN     NOT NULL,
    hold_reason                    VARCHAR(40),
    updated_at                     DATETIME(6) NOT NULL,
    PRIMARY KEY (bot_id),
    FOREIGN KEY (bot_id) REFERENCES member (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

-- Value 매매 회차. 체결 수량·금액만 사용량으로 누적한다.
CREATE TABLE value_trading_cycle
(
    id                     BIGINT      NOT NULL AUTO_INCREMENT,
    bot_id                 BIGINT      NOT NULL,
    player_id              BIGINT      NOT NULL,
    cycle_type             VARCHAR(20) NOT NULL,
    status                 VARCHAR(20) NOT NULL,
    observed_fixture_count INT         NOT NULL,
    start_fair_value_pt    BIGINT      NOT NULL,
    budget_unit            BIGINT      NOT NULL,
    spent_unit             BIGINT      NOT NULL,
    target_quantity        BIGINT      NOT NULL,
    filled_quantity        BIGINT      NOT NULL,
    started_at             DATETIME(6) NOT NULL,
    closed_at              DATETIME(6),
    close_reason           VARCHAR(30),
    PRIMARY KEY (id),
    KEY idx_value_trading_cycle_bot (bot_id, player_id, status),
    FOREIGN KEY (bot_id) REFERENCES member (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

CREATE TABLE orders
(
    id                   BIGINT      NOT NULL AUTO_INCREMENT,
    member_id            BIGINT      NOT NULL,
    player_id            BIGINT      NOT NULL,
    side                 VARCHAR(10) NOT NULL,
    price                BIGINT      NOT NULL,
    quantity             BIGINT      NOT NULL,
    remaining_quantity   BIGINT      NOT NULL,
    status               VARCHAR(20) NOT NULL,
    -- 아직 살아있는 주문이면 1 — 조회 조건에서만 쓰므로 엔티티에는 매핑하지 않는다
    is_open              TINYINT(1) AS (status IN ('NEW', 'PARTIALLY_FILLED')) VIRTUAL,
    fee_rate_snapshot_bp INT         NOT NULL,
    created_at           DATETIME(6) NOT NULL,
    updated_at           DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_orders_matching (player_id, side, is_open, price, created_at, id),
    FOREIGN KEY (member_id) REFERENCES member (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

-- Value 회차 주문과 그 주문이 속한 회차를 잇는다. 주문 하나는 회차 하나에만 속한다.
CREATE TABLE value_trading_cycle_order
(
    order_id BIGINT NOT NULL,
    cycle_id BIGINT NOT NULL,
    PRIMARY KEY (order_id),
    KEY idx_value_trading_cycle_order_cycle (cycle_id),
    FOREIGN KEY (order_id) REFERENCES orders (id),
    FOREIGN KEY (cycle_id) REFERENCES value_trading_cycle (id)
);


CREATE TABLE trade
(
    id            BIGINT NOT NULL AUTO_INCREMENT,
    player_id     BIGINT NOT NULL,
    buy_order_id  BIGINT NOT NULL,
    sell_order_id BIGINT NOT NULL,
    price         BIGINT NOT NULL,
    quantity      BIGINT NOT NULL,
    buyer_id      BIGINT NOT NULL,
    seller_id              BIGINT NOT NULL,
    seller_cost_basis_unit BIGINT NOT NULL,
    executed_at            DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    FOREIGN KEY (player_id) REFERENCES player (id),
    FOREIGN KEY (buy_order_id) REFERENCES orders (id),
    FOREIGN KEY (sell_order_id) REFERENCES orders (id),
    FOREIGN KEY (buyer_id) REFERENCES member (id),
    FOREIGN KEY (seller_id) REFERENCES member (id)
);

CREATE TABLE bot_config
(
    bot_id            BIGINT      NOT NULL,
    player_id         BIGINT      NOT NULL,
    strategy          VARCHAR(20) NOT NULL,
    status            VARCHAR(30) NOT NULL,
    status_changed_at DATETIME(6) NOT NULL,
    params            JSON        NOT NULL,
    PRIMARY KEY (bot_id),
    FOREIGN KEY (bot_id) REFERENCES member (id),
    FOREIGN KEY (player_id) REFERENCES player(id)
);

CREATE TABLE account_transaction
(
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    group_id     VARCHAR(255) NOT NULL,
    account_type VARCHAR(20)  NOT NULL,
    member_id    BIGINT,
    player_id    BIGINT,
    cash_delta   BIGINT       NOT NULL,
    share_delta  BIGINT       NOT NULL,
    reason       VARCHAR(20)  NOT NULL,
    ref_id       BIGINT,
    created_at   DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    FOREIGN KEY (member_id) REFERENCES member (id),
    FOREIGN KEY (player_id) REFERENCES player (id),
    CHECK (
        (account_type = 'USER' AND member_id IS NOT NULL)
            OR
        (account_type <> 'USER' AND member_id IS NULL)
        )
);

-- 거래 기록은 추가만 한다 (D24). 정정은 반대 방향 항목을 새로 넣는 방식이라
-- UPDATE·DELETE가 필요 없고, 코드가 실수로 부르면 여기서 막힌다.
CREATE TRIGGER trg_account_transaction_no_update
    BEFORE UPDATE ON account_transaction
    FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'account_transaction is append-only';

CREATE TRIGGER trg_account_transaction_no_delete
    BEFORE DELETE ON account_transaction
    FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'account_transaction is append-only';

CREATE TABLE fixture
(
    id                           BIGINT       NOT NULL AUTO_INCREMENT,
    provider                     VARCHAR(30)  NOT NULL,
    external_fixture_id          VARCHAR(255) NOT NULL UNIQUE,
    external_competition_id      BIGINT,
    competition                  VARCHAR(100) NOT NULL,
    home_external_team_id        BIGINT,
    home_team                    VARCHAR(50)  NOT NULL,
    away_external_team_id        BIGINT,
    away_team                    VARCHAR(50)  NOT NULL,
    kickoff_at                   DATETIME(6) NOT NULL,
    home_win_odds_milli          BIGINT,
    draw_odds_milli              BIGINT,
    away_win_odds_milli          BIGINT,
    home_difficulty_weight_milli BIGINT,
    away_difficulty_weight_milli BIGINT,
    odds_source                  VARCHAR(30),
    odds_snapshotted_at          DATETIME(6),
    status                       VARCHAR(20)  NOT NULL,
    finished_at                  DATETIME(6),
    manual_roster_confirmed      BOOLEAN      NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id)
);

CREATE TABLE dividend_entitlement
(
    fixture_id     BIGINT NOT NULL,
    player_id      BIGINT NOT NULL,
    member_id      BIGINT NOT NULL,
    quantity_at_ft BIGINT NOT NULL,
    PRIMARY KEY (fixture_id, player_id, member_id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id),
    FOREIGN KEY (player_id) REFERENCES player (id),
    FOREIGN KEY (member_id) REFERENCES member (id)
);

CREATE TABLE dividend_payout
(
    id               BIGINT NOT NULL AUTO_INCREMENT,
    fixture_id       BIGINT NOT NULL,
    player_id        BIGINT NOT NULL,
    stat_score_milli BIGINT NOT NULL,
    per_share_amount BIGINT NOT NULL,
    settled_at       DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_dividend_payout (fixture_id, player_id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

CREATE TABLE player_match_event
(
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    provider            VARCHAR(30)  NOT NULL,
    external_event_id   VARCHAR(255) NOT NULL,
    fixture_id          BIGINT,
    -- 상장된 선수와 연결될 때만 채운다. 미상장 선수의 이벤트도 버리지 않고 null로 저장한다
    player_id           BIGINT,
    -- 경기 당시 이벤트 대상의 스냅샷. 미상장 선수 식별·폴링 diff·정정 연결에 쓴다
    external_player_id  BIGINT,
    -- 경기 당시 소속 팀 스냅샷. 뉴스 이벤트는 팀이 없으므로 null이다
    external_team_id    BIGINT,
    player_name         VARCHAR(255),
    event_type          VARCHAR(20)  NOT NULL,
    minute              INT,
    version             INT          NOT NULL,
    supersedes_event_id BIGINT       UNIQUE,
    received_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_provider_ex_event_id (provider, external_event_id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id),
    FOREIGN KEY (player_id) REFERENCES player (id),
    FOREIGN KEY (supersedes_event_id) REFERENCES player_match_event (id)
);

CREATE TABLE competition
(
    api_football_league_id BIGINT       NOT NULL,
    country_name           VARCHAR(60)  NOT NULL,
    name                   VARCHAR(100) NOT NULL,
    listing_supported      BOOLEAN      NOT NULL,
    fixture_supported      BOOLEAN      NOT NULL,
    PRIMARY KEY (api_football_league_id)
);

-- ERD에 추가해야함 (1)
CREATE TABLE team
(
    api_football_team_id BIGINT       NOT NULL,
    name                 VARCHAR(100) NOT NULL,
    logo_img_url         VARCHAR(255),
    current_league_id    BIGINT NULL,
    national             BOOLEAN      NOT NULL,
    PRIMARY KEY (api_football_team_id),
    FOREIGN KEY (current_league_id) REFERENCES competition (api_football_league_id)
);

CREATE TABLE competition_classification
(
    api_football_league_id BIGINT      NOT NULL,
    competition_type       VARCHAR(30) NOT NULL,
    PRIMARY KEY (api_football_league_id),
    FOREIGN KEY (api_football_league_id) REFERENCES competition (api_football_league_id)
);

CREATE TABLE league_strength_snapshot
(
    id                         BIGINT      NOT NULL AUTO_INCREMENT,
    source                     VARCHAR(30) NOT NULL,
    league_id                  BIGINT      NOT NULL,
    source_as_of_date          DATE        NOT NULL,
    league_rank                INT         NOT NULL,
    raw_source_score_milli     BIGINT      NOT NULL,
    strength_multiplier_milli  BIGINT      NOT NULL,
    fetched_at                 DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_league_strength_snapshot (source, league_id, source_as_of_date),
    FOREIGN KEY (league_id) REFERENCES competition (api_football_league_id)
);

-- ERD에 추가해야함 (2)
CREATE TABLE es0_season_input
(
    player_id                  BIGINT      NOT NULL,
    season_year                INT         NOT NULL,
    adjusted_score_sum_milli   BIGINT      NOT NULL,
    team_games                 INT         NOT NULL,
    -- p₀ 입력의 근거인 포함 대회 출전 수.
    appearances                INT         NULL,
    stats_provider             VARCHAR(30) NOT NULL,
    strength_source            VARCHAR(30) NOT NULL,
    strength_source_as_of_date DATE        NOT NULL,
    PRIMARY KEY (player_id, season_year),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

-- 시즌 점수 합(adjusted_score_sum_milli)에 넣은 대회. 한 행에 대회 하나다.
CREATE TABLE es0_season_competition
(
    player_id   BIGINT NOT NULL,
    season_year INT    NOT NULL,
    league_id   BIGINT NOT NULL,
    PRIMARY KEY (player_id, season_year, league_id),
    FOREIGN KEY (player_id, season_year) REFERENCES es0_season_input (player_id, season_year),
    FOREIGN KEY (league_id) REFERENCES competition (api_football_league_id)
);

CREATE TABLE player_match_stat
(
    fixture_id          BIGINT      NOT NULL,
    player_id           BIGINT      NOT NULL,
    minutes             INT         NOT NULL,
    goals               INT         NOT NULL,
    assists             INT         NOT NULL,
    rating_milli        INT         NOT NULL,
    red_cards           INT         NOT NULL,
    team_side           VARCHAR(10) NOT NULL,
    PRIMARY KEY (fixture_id, player_id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

CREATE TABLE fixture_listed_player
(
    fixture_id       BIGINT      NOT NULL,
    player_id        BIGINT      NOT NULL,
    team_side        VARCHAR(10) NOT NULL,
    external_team_id BIGINT      NOT NULL,
    PRIMARY KEY (fixture_id, player_id),
    FOREIGN KEY (fixture_id) REFERENCES fixture (id),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

-- 관리자가 업로드한 리플레이 경기 JSON. 경기 준비와 재생 시작이 file_name으로 다시 읽는다.
CREATE TABLE replay_fixture_file
(
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    file_name   VARCHAR(255) NOT NULL UNIQUE,
    content     JSON         NOT NULL,
    uploaded_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE price_candle
(
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    player_id       BIGINT      NOT NULL,
    candle_interval VARCHAR(20) NOT NULL,
    bucket_start    DATETIME(6) NOT NULL,
    open_price      BIGINT      NOT NULL,
    high_price      BIGINT      NOT NULL,
    low_price       BIGINT      NOT NULL,
    close_price     BIGINT      NOT NULL,
    volume          BIGINT      NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_price_candle (player_id, candle_interval, bucket_start),
    FOREIGN KEY (player_id) REFERENCES player (id)
);

CREATE TABLE market_config
(
    config_key   VARCHAR(100) NOT NULL,
    config_value VARCHAR(255) NOT NULL,
    PRIMARY KEY (config_key)
);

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

/*
    시장 운영 파라미터 시드 (PLAYER-EXCHANGE-DESIGN §3.5 초기값).
    수수료율 0.25% = 25bp, 선수당 발행량 10,000주, 대회 factor는 ×1,000 정수.
*/
INSERT INTO market_config (config_key, config_value)
VALUES ('fee_rate_bp', '25'),
       ('total_shares_value', '10000'),
       -- 저자산 충전 보너스가 보장하는 총자산 기준선(pt, D25).
       ('daily_bonus_threshold_pt', '20000'),
       -- 정정 유예(분) — FT 처리 뒤 이 시간이 지나야 최종 배당을 확정한다 (D23).
       ('settlement_grace_minutes', '1440'),
       -- 라이브 폴링 주기(ms) — 서버 기동 때 한 번 읽는다. 킥오프 전 대기 구간도 이 값이고, 1분 미만이면 1분이다.
       ('live_polling_interval_millis', '300000'),
       -- 미관리 봇 주문의 TTL. 모멘텀·패닉의 유효 관리 주문에는 적용하지 않는다. LOW는 신규 참여만 줄인다.
       ('bot_order_ttl_seconds', '60'),
       ('bot_low_tick_divisor', '2'),
       ('bot_low_quantity_percent', '50'),
       -- DOMESTIC_LEAGUE는 factor 값을 계산에 쓰지 않지만 조회 키는 항상 필요해 중립값 1000을 넣는다.
       ('DOMESTIC_LEAGUE', '1000'),
       ('DOMESTIC_SUPER_CUP', '1000'),
       ('DOMESTIC_CUP_PRIMARY', '900'),
       ('DOMESTIC_CUP_SECONDARY', '850'),
       ('UEFA_CHAMPIONS_LEAGUE', '1100'),
       ('UEFA_EUROPA_LEAGUE', '950'),
       ('UEFA_CONFERENCE_LEAGUE', '900'),
       -- 비UEFA 대륙 클럽대항전 — UEFA 3종과 같이 리그 강도를 쓰지 않고 factor만 쓴다.
       ('CONMEBOL_LIBERTADORES', '950'),
       ('AFC_CHAMPIONS_LEAGUE', '850'),
       ('CAF_CHAMPIONS_LEAGUE', '800'),
       ('CONCACAF_CHAMPIONS_CUP', '800'),
       ('OFC_CHAMPIONS_LEAGUE', '450'),
       -- FIFA 클럽월드컵 — 대륙 챔피언만 모이는 대회. 4년 주기라 대회마다 다시 본다.
       ('FIFA_CLUB_WORLD_CUP', '950');
