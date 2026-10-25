/*
    UEFA 슈퍼컵은 국내 리그 강도를 곱하지 않고 대회 factor 1.00을 적용한다.
    factor는 ×1,000 정수이며 이미 상장된 선수의 동결값은 변경하지 않는다.
*/
INSERT INTO market_config (config_key, config_value)
VALUES ('UEFA_SUPER_CUP', '1000')
ON DUPLICATE KEY UPDATE config_value = '1000';

UPDATE competition_classification
SET competition_type = 'UEFA_SUPER_CUP'
WHERE api_football_league_id = 531;

-- 오늘 평가와 하루 마감은 같은 회원·날짜 행을 사용한다. 과거 마감 총자산은 보존한다.
ALTER TABLE member
    ADD UNIQUE KEY uk_member_id_role (id, role);

ALTER TABLE member_daily_asset_snapshot
    ADD COLUMN member_role VARCHAR(20) NULL,
    ADD COLUMN leaderboard_eligible BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN daily_return_bp BIGINT NULL,
    ADD COLUMN daily_dividend_unit BIGINT NULL,
    ADD COLUMN evaluated_at DATETIME(6) NULL,
    ADD COLUMN closed_at DATETIME(6) NULL;

-- 기존 행의 역할은 실제 회원에서 가져온다. 알 수 없는 과거 순위 지표는 만들지 않는다.
UPDATE member_daily_asset_snapshot AS snapshot
    JOIN member ON member.id = snapshot.member_id
SET snapshot.member_role = member.role,
    snapshot.closed_at = CASE
        WHEN snapshot.snapshot_date < UTC_DATE()
            THEN TIMESTAMP(DATE_ADD(snapshot.snapshot_date, INTERVAL 1 DAY))
        ELSE NULL
    END;

-- V1의 이름 없는 단일 FK를 실제 스키마에서 찾아 복합 FK로 교체한다.
SET @snapshot_member_fk_ddl = NULL;
SELECT CONCAT('ALTER TABLE member_daily_asset_snapshot DROP FOREIGN KEY `',
              constraint_name, '`')
INTO @snapshot_member_fk_ddl
FROM information_schema.key_column_usage
WHERE constraint_schema = DATABASE()
  AND table_name = 'member_daily_asset_snapshot'
  AND referenced_table_name = 'member'
GROUP BY constraint_name
HAVING COUNT(*) = 1 AND MAX(column_name) = 'member_id';

PREPARE snapshot_member_fk_statement FROM @snapshot_member_fk_ddl;
EXECUTE snapshot_member_fk_statement;
DEALLOCATE PREPARE snapshot_member_fk_statement;

ALTER TABLE member_daily_asset_snapshot
    MODIFY COLUMN member_role VARCHAR(20) NOT NULL,
    ADD CONSTRAINT fk_asset_snapshot_member_role
        FOREIGN KEY (member_id, member_role) REFERENCES member (id, role)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    ADD KEY idx_asset_snapshot_return
        (snapshot_date, leaderboard_eligible, daily_return_bp DESC, member_id ASC),
    ADD KEY idx_asset_snapshot_role_return
        (snapshot_date, leaderboard_eligible, member_role, daily_return_bp DESC, member_id ASC),
    ADD KEY idx_asset_snapshot_dividend
        (snapshot_date, leaderboard_eligible, daily_dividend_unit DESC, member_id ASC),
    ADD KEY idx_asset_snapshot_role_dividend
        (snapshot_date, leaderboard_eligible, member_role, daily_dividend_unit DESC, member_id ASC);

ALTER TABLE account_transaction
    ADD KEY idx_account_transaction_member_reason_created (member_id, reason, created_at);

-- FT 가계산은 완료 시각 없이 저장하고, 최종 지급 후 같은 결과 행을 확정한다.
ALTER TABLE dividend_payout
    MODIFY COLUMN settled_at DATETIME(6) NULL;
