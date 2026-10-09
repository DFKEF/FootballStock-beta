-- 기존 DB의 notification 테이블에만 적용한다. 신규 DB는 V1에 같은 구조가 있다.
-- 대상 스키마와 백업을 확인하고 애플리케이션을 중지한 상태에서 실행한다.
-- SHOW CREATE TABLE notification으로 두 컬럼과 UNIQUE 제약이 없는지 먼저 확인한다.
-- 이미 반영된 DB에는 다시 실행하지 않는다. V1 전체를 재실행하거나 기존 알림을 삭제하지 않는다.

ALTER TABLE notification
    ADD COLUMN source_key VARCHAR(128) NULL AFTER amount_unit,
    ADD COLUMN player_count INT NULL AFTER source_key;

-- 기존 알림은 서로 다른 원본 키를 부여해 내용을 유지하고 새 사건과 구분한다.
UPDATE notification
SET source_key = CONCAT('legacy:', id)
WHERE source_key IS NULL;

ALTER TABLE notification
    MODIFY COLUMN source_key VARCHAR(128) NOT NULL,
    ADD UNIQUE KEY uk_notification_source (member_id, type, source_key);
