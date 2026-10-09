-- 기존 DB용 추가 DDL. 애플리케이션을 중지하고 대상 스키마와 백업을 확인한다.
-- SHOW CREATE TABLE member와 player로 컬럼 존재 여부를 먼저 확인한다.
-- 이미 반영된 항목은 실행하지 않는다. V1 전체 재실행·데이터 초기화는 하지 않는다.

ALTER TABLE member
    ADD COLUMN withdrawn_at DATETIME(6) NULL AFTER created_at;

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

ALTER TABLE player
    ADD COLUMN trading_stop_reason VARCHAR(255) NULL AFTER status,
    ADD COLUMN trading_stopped_at DATETIME(6) NULL AFTER trading_stop_reason;
