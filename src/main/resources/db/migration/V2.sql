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
