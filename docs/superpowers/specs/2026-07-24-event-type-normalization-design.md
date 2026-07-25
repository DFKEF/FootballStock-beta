# Event Type Normalization Design

## 결론

`player_match_event`는 시간순으로 발생한 사건만 저장하고, 경기 후 집계값은
`player_match_stat`에만 저장한다.

- `EventType.RATING`을 제거한다. 평점의 정본은 `PlayerMatchStat.ratingMilli`다.
- `EventType.CARD`를 `YELLOW_CARD`와 `RED_CARD`로 분리한다.
- `PlayerMatchEvent.rawPayload`와 `NormalizedEvent.rawPayload`를 제거한다.
- 경기 이벤트 7종과 뉴스 이벤트 5종, 총 12종을 유지한다.

## 이벤트 계약

경기 이벤트는 다음 7종이다.

1. `GOAL`
2. `ASSIST`
3. `YELLOW_CARD`
4. `RED_CARD`
5. `SUB_IN`
6. `SUB_OUT`
7. `VAR_CANCEL`

뉴스 이벤트는 `TRANSFER_RUMOR`, `TRANSFER_CONFIRMED`, `INJURY`,
`SUSPENSION`, `RETURN` 5종이다.

API-Football의 카드 `detail`은 수집 어댑터에서 두 카드 타입 중 하나로 1:1
정규화한다. 경고 누적 퇴장은 공급자가 보내는 Yellow와 Red 두 이벤트를 그대로
각각 저장한다.

## 데이터 경계

- 실시간 타임라인·봇 반응·VAR 정정은 `PlayerMatchEvent`를 읽는다.
- 배당과 FT 성과 계산은 `PlayerMatchStat`을 읽는다.
- 리플레이의 원본은 디스크 JSON 픽스처다.
- 추후 뉴스 본문이 필요해지면 용도가 분명한 `description` 컬럼을 별도로 설계한다.
- 기존 `rawPayload`를 대신하는 범용 JSON 컬럼은 두지 않는다.

## 호환성과 검증

현재 이벤트 provider와 ingest는 미구현 상태이고 `CARD`·`RATING` 저장 데이터에
의존하는 운영 코드가 없다. 따라서 deprecated 호환 상수나 데이터 변환 계층 없이
계약을 즉시 교체한다.

검증은 `EventType.values()`의 정확한 12종 계약, 옐로카드 무시 테스트의 타입,
`NormalizedEvent` 생성자 컴파일, 전체 Gradle 테스트로 수행한다.
