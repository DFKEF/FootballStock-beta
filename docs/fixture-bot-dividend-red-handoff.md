# 경기 수집·봇·배당 RED 인계서

공통 실행 환경은 Java 25이며, 모든 명령은 프로젝트 루트에서 실행한다.

```powershell
$env:JAVA_HOME='C:\Users\Gunho\.jdks\ms-25.0.3'
.\gradlew.bat test --tests '<완전한 테스트 클래스.메서드>' --no-daemon
```

## GREEN으로 전환된 선행 RED

### 0분·0점 미출전 평점 제외

- 테스트: `LiveEventPollingSchedulerTest.excludesZeroMinuteZeroRatingFromBotRating`
- 입력: `minutes=0`, `ratingMilli=0`인 API 스탯 행
- 요구: 스탯·이벤트 처리는 유지하되 봇 평점에는 공급하지 않는다.
- 최초 실제: `BotContextFactory.updateRating(1, 306, 50, 0, API_FOOTBALL|1001|..., ...)` 호출
- 최초 실패: `NeverWantedButInvoked`
- 동일 테스트 재실행: GREEN

## 현재 RED

### 평점 경계

- 테스트: `PanicStrategyTest.ratingBoundariesProduceRequiredDirection`
- 입력/기대: `6499 → SELL`, `6500 → NONE`, `6999 → NONE`, `7000 → BUY`
- 실제: 6500·6999는 빈 주문으로 기대와 일치하지만 6499·7000도 빈 주문이다.
- 실패: 6499와 7000 각각 `java.util.NoSuchElementException`

### 평점 연속 흐름

- 테스트: `PanicStrategyTest.reactsToRatingRiseReturnAndFall`
- 입력/기대: 충분한 자산, 상충 이벤트 없음, `6800 → NONE`, `7800 → BUY`, `6800 → NONE`, `6000 → SELL`
- 실제: 마지막 6000에서 주문이 없다.
- 실패: `java.util.NoSuchElementException`

### 매뉴얼 보충 뒤 API 복구 중복

- 테스트: `BotContextFactoryTest.deduplicatesSameIncidentAcrossManualAndApiRecovery`
- 입력: 같은 경기·선수·팀·GOAL 사건을 수기 ID 10과 복구 API ID 11로 순서대로 관측
- 기대: 의미상 같은 사건을 봇에 한 번만 노출
- 실제: 2건 노출
- 실패: `expected: <1> but was: <2>`

### 새 평점 없는 틱의 경기·팀 유지

- 테스트: `BotContextFactoryTest.retainsFixtureTeamForOpponentGoalWithoutNewRating`
- 입력: 첫 틱에 담당 선수 팀 50·평점 6.8, 다음 틱에 새 평점 없이 상대 팀 51의 GOAL
- 기대: 팀 50을 유지하고 `PanicStrategy`가 SELL 판단
- 실제: `externalTeamId=null`
- 실패: `expected: <50> but was: <null>`

### FT 임시 주당 배당

- 테스트: `DividendServiceTest.fullTimeCalculatesProvisionalPerShareDividend`
- 입력: FT 보유량 스냅샷 대상과 당시 선수 스탯
- 기대: 지갑 지급 없이 당시 스탯을 읽어 임시 주당 배당을 계산·저장
- 실제: FT 경로가 `PlayerMatchStatRepository`를 전혀 읽지 않으며 임시 계산 결과 저장 모델도 없다.
- 실패: `WantedButNotInvoked`, 실제 mock interaction 0회

### 리플레이 이벤트 저장 실패 재시도

- 테스트: `ReplayProviderTest.retriesFailedEventWithoutLosingReplayInput`
- 입력: 첫 이벤트 저장에서 예외, 다음 틱은 성공
- 기대: 같은 사건을 두 번째 틱에서 재시도하고 이후 FT 처리
- 실제: 실패한 사건이 큐에서 제거되어 총 1회만 호출
- 실패: `Wanted 2 times ... But was 1 time`, `ReplayProvider.java:276`

### 리플레이 최종 스탯 저장 실패 재시도

- 테스트: `ReplayProviderTest.retriesFinalStatsWithoutLosingReplaySession`
- 입력: 첫 최종 스탯 저장에서 예외, 다음 틱은 성공
- 기대: 같은 최종 스탯 저장 2회 시도 후 FT 처리
- 실제: 세션이 먼저 제거되어 총 1회만 호출
- 실패: `Wanted 2 times ... But was 1 time`, `ReplayProvider.java:291`

### 리플레이 FT 실패 재시도

- 테스트: `ReplayProviderTest.retriesFullTimeWithoutLosingReplaySession`
- 입력: 첫 `onFullTime`에서 예외, 다음 틱은 성공
- 기대: FT 2회 시도, closing은 성공 뒤 1회
- 실제: 세션이 먼저 제거되어 FT가 총 1회만 호출
- 실패: `Wanted 2 times ... But was 1 time`, `ReplayProvider.java:295`

### 최종 확인 부분 응답

- 테스트: `FixtureSettlementServiceFinalCheckTest.partialFinalStatsDoNotOverwriteMissingPlayerAsAbsent`
- 입력: 정산 명단 2명, 최종 API 정규화 스탯 1명
- 기대: 불완전 응답으로 보고 저장·정산을 보류
- 실제: 경기 ID 2를 정산 가능 결과에 포함
- 실패: `expected: <[]> but was: <[2]>`

### FT 저장 롤백 뒤 봇 평점 잔존

- 테스트: `LiveEventPollingSchedulerTest.statSaveFailureDoesNotPublishRatingToBot`
- 입력: FT 스탯 정규화 성공, `StatIngestService.ingest` 저장 실패
- 기대: 커밋되지 않은 평점을 봇 메모리에 공개하지 않음
- 실제: `BotContextFactory.updateRating`이 저장 성공 전에 호출됨
- 실패: `NeverWantedButInvoked`

## 관련 회귀 결과

- 비-DB 관련 15개 테스트 클래스: 163개 실행, 152개 GREEN, 위 요구 RED 11개
- 봇 엔진·모든 전략: 107개 실행, 104개 GREEN, 평점 요구 RED 3개만 동일하게 재현
- 전체 테스트: 107개까지 실행 후 Docker/Testcontainer 구간에서 무기한 대기하여 중단; 요구 RED로 계산하지 않음
- DB 하루 경계 테스트: Testcontainer 대기로 미실행 처리
