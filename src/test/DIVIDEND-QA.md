# FT 가계산 배당 QA 결과

> QA 테스트 코드를 반영하고 전체 `test`를 실행했다. 백엔드 동작 구현과 전체 통과 조건은 아직 충족되지 않았다.

QA 변경은 테스트 코드 9개 파일과 이 보고서다. 작업 시작 시 제공되어 있던 DTO·저장소 계약 변경, `AuthServiceTest`, `LISTING-QA.md` 등의 기존 변경은 보존했다. 운영 코드·마이그레이션·정본 문서는 QA에서 수정하지 않았다.

## 실행 결과

검증일: 2026-10-13 KST. JDK 25, 기존 Gradle `test`, MySQL 8.4 Testcontainers와 실제 Flyway 마이그레이션을 사용했다. Docker 연결은 정상 동작했다.

| 범위 | 총 사례 | 실제 실행 | 통과 | 실패 | 비활성화 |
|---|---:|---:|---:|---:|---:|
| 최종 전체 `test` | 1,225 | 1,224 | 1,168 | 56 | 1 |
| 변경한 9개 테스트 클래스 | 142 | 142 | 86 | 56 | 0 |

- `compileTestJava`: 성공.
- 전체 `test`: 종료 코드 1. 실패를 보존했다.
- 변경한 클래스의 테스트 메서드: 66개 → 92개, **26개 추가**.
- 파라미터 실행 등을 포함한 사례: 76개 → 142개, **66개 증가**. 메서드 수와 실행 사례 수는 별개다.
- 비활성화 1개는 기존 `RankingIUefaCoefficientProviderTest.fetchByBaseYear`다. 외부 개인 운영 사이트를 직접 호출하는 수동 재현 테스트이며, 이번에 비활성화한 테스트는 없다.
- 이전 선별 실행 188개 통과는 기존 동작의 기준이다. 새 가계산 계약의 통과 증거로 사용하지 않았다.

| 클래스 | 사례 | 통과 | 실패 |
|---|---:|---:|---:|
| `DividendServiceTest` | 20 | 10 | 10 |
| `DividendPayoutFlowTest` | 2 | 0 | 2 |
| `FixtureSettlementServiceSupplementTest` | 10 | 7 | 3 |
| `ReplayMarketFlowIntegrationTest` | 14 | 0 | 14 |
| `ApiFixtureLifecycleIntegrationTest` | 7 | 4 | 3 |
| `PlayerDiscoveryIntegrationTest` | 38 | 21 | 17 |
| `PlayerServiceTest` | 28 | 24 | 4 |
| `HoldingQueryIntegrationTest` | 7 | 4 | 3 |
| `AdminFixtureControllerTest` | 16 | 16 | 0 |

최종 근거: [전체 Gradle HTML 보고서](<D:/BackendStudy/Project Files/FootballStock/build/reports/tests/test/index.html>), [전체 테스트 XML 디렉터리](<D:/BackendStudy/Project Files/FootballStock/build/test-results/test>).

### 실패 구분

- **스키마 관련 19개**: null `settled_at` INSERT가 막힌 18개와 실제 컬럼의 NULL 허용 검사 1개. SQL 조회·합산 검증에 도달하기 전에 차단된 사례를 포함한다.
- **새 행동·응답 계약 관련 37개**: FT 가계산 미저장, pending을 완료로 오판, 종료 후 조회 재계산, 기존 명단 보완에서 수량 재수집, 상태 매핑 누락 등.
- 최종 실행의 실패는 변경한 테스트 클래스 8곳에 있다. 다른 테스트 클래스에서 추가 실패는 없었다.

테스트 준비 오류는 별도로 수정했다. Mockito 미완성 stubbing을 정리했고, 명시적 `save()` 호출 횟수 대신 실제 결과를 검증하도록 바꿨다. VAR 정정 이벤트는 자기참조 FK를 지키며 후속 이벤트부터 삭제한다. MySQL DATETIME 준비 데이터는 UTC로 바인딩한다.

UTC 준비 데이터 수정 전 전체 실행은 59개 실패였다. 수정 후에는 56개 실패이며, 완료 이력의 시각 경계·정렬 3개 사례가 통과했다. 이 차이는 QA 준비 데이터 수정 결과이고 백엔드 행동 수정 결과가 아니다.

---

## 백엔드가 연결할 작업

DTO 필드·생성자 호환과 저장소 조회 선언은 제공되어 테스트가 컴파일된다. 아래는 실패 테스트 이후에 필요한 실제 동작 수정이다.

### 1. 미정산 행 영속화

V2에서 `dividend_payout.settled_at`을 nullable로 변경하고 [DividendPayout 매핑](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/economy/domain/DividendPayout.java:52>)을 맞춘다. 점수·금액의 NOT NULL과 경기·선수별 UNIQUE는 유지한다.

[DividendService.onFullTime](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/economy/service/DividendService.java:177>)에서 계산 가능한 결과를 저장한다. FT 상태·수량·가계산은 같은 트랜잭션으로 처리하며, FT 현금과 배당 거래 기록은 변하지 않아야 한다.

현재 실제 스키마는 `IS_NULLABLE=NO`이고, FT는 계산값을 로그에만 남겨 가계산 조회가 비어 있다. 실제 계산 0과 계산 불가를 구분해야 한다.

### 2. 완료 여부와 같은 ID 정산

[isPlayerSettled](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/economy/service/DividendService.java:248>)와 [settle](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/economy/service/DividendService.java:280>)은 `settledAt`이 있을 때만 완료로 판단한다. 경기 잠금 안에서 완료 여부를 재확인하고, 가계산 행을 같은 ID로 확정한다.

최종 스탯·FT 수량으로 지급하고 지갑·거래 기록·완료 시각·경기 완료를 같은 트랜잭션에서 반영한다. 실제 0원은 완료 시각을 저장하되 0원 거래 기록을 만들지 않는다.

현재 pending 행만 있어도 완료로 판정하여 정산을 건너뛰는 실패가 재현됐다. 정산 시 명시적 `save()`와 JPA 변경 감지 모두 허용하며, 테스트는 최종 값과 ID를 확인한다.

### 3. 스탯·odds 보완의 공통 잠금

[StatIngestService.ingest](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/feed/service/StatIngestService.java:64>)에서 입력 목록 검증 후, 스탯 조회·저장과 배당 조회보다 먼저 경기 행을 잠근다. 순서는 경기 → 선수이며, 여러 선수 잠금은 ID 오름차순이다.

스탯 저장과 가계산 갱신은 같은 트랜잭션이다. 기존 odds 저장의 경기 잠금 안에서도 가계산을 갱신한다. 지급 전 FINISHED·SETTLEMENT_HELD만 갱신하고 완료 행·취소 결과는 보존한다.

수기·Replay 호출자마다 잠금을 따로 추가하지 않는다. 새로운 서비스나 버전 컬럼 없이 기존 공통 경로와 경기 잠금을 사용한다.

### 4. 기존 명단의 빈 FT 수량 보존

[supplementPlayer](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/feed/service/FixtureSettlementService.java:258>)에서 명단을 새로 추가하는 경우만 수량을 준비한다. 기존 명단 선수의 빈 수량은 FT 보유자 0명으로 보존하고, 필요한 가계산만 갱신한다.

현재 기존 명단 보완이 `onFullTime`을 다시 호출하여 FT 이후 보유자를 수령자로 넣는 문제가 실제 DB에서 재현됐다. 반복 FT의 기존 경기 상태 가드는 유지한다.

### 5. 조회·응답 연결

| 사용처 | 필요한 기준 |
|---|---|
| `settle` / `isPlayerSettled` | `settledAt`이 있을 때만 완료 |
| `findPlayerDividendHistory` | 가계산·보류·취소·완료 모두 반환, 경기 상태 SELECT 및 DTO 매핑 |
| `findSettledExpectationHistoryByPlayerIdIn` | 기존 완료 필터·틱 시각 경계 유지 |
| `findForDiscovery` | 요청 대회의 EXISTS에 `payout.settled_at IS NOT NULL` 추가 |
| 관리자 미리보기 | FT 이후 저장 결과 일괄 조회, 행이 없으면 결과 null |

[사용자 배당 이력](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/economy/repository/DividendPayoutRepository.java:74>)과 [선수 대회 필터](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/player/repository/PlayerRepository.java:63>)를 수정하고, `PlayerService`의 상태 매핑을 연결한다.

[관리자 미리보기](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/economy/service/DividendService.java:93>)는 FT 전 계산을 유지하고, FT 이후에는 저장 값과 상태를 반환한다. 현재 저장 점수 1000 대신 최신 스탯의 9000을 다시 계산하는 실패가 재현됐다.

누적 배당은 실제 지급 거래 기록 합산을 유지한다. HTTP 직렬화 통과는 실제 서비스·SQL 통과와 구분한다.

### 6. 취소와 중복 지급 근거

취소는 기존 보류 상태에서만 허용하며 가계산·FT 수량을 남긴다. 완료 시각을 넣거나 금액을 0으로 바꾸지 않는다.

UNIQUE는 결과 행 중복을 막는다. 지급 중복 방지는 경기 잠금 안의 완료 재확인과 지급 트랜잭션으로 설명한다. 도메인·정산 주석과 System Structure의 FT·정산 설명을 백엔드에서 맞춘다.

---

## 작성했지만 검증 단계에 도달하지 못한 부분

> 실패한 테스트 메서드가 실행됐다는 사실과, 메서드 안의 모든 검증을 수행했다는 사실은 다르다.

- 수기 우선·정산 우선·중복 정산의 **3개 경합 사례**: FT 가계산 행 존재 검사에서 실패하여 스레드 실행·잠금 대기·한 번 지급 검증까지 도달하지 못했다.
- 최종 정산의 같은 ID, 0원 완료, 지급 이후 결과 보존, 취소 후 결과 보존: FT 가계산 생성 또는 조회 계약 단계가 먼저 막힌 사례가 있다.
- 두 선수 정산 롤백: FT 가계산 미저장으로 정정 커밋·실제 두 지급 뒤 오류 주입·최신 가계산 복구 단계까지 도달하지 못했다.
- API 최종 확인 실패·재시도: FT 가계산 검사에서 막힌 사례는 이후 최종 확인·최종 지급 검증을 완료하지 못했다.
- 미정산 행을 섞은 사용자 이력·기간·대회 필터·봇 이력·누적 배당: null INSERT에 실패한 18개 사례는 SQL 검증 전에 막혔다.
- FT 쓰기 후 실패 테스트는 기존 수량과 경기 상태 롤백을 수행했으나, 오류 주입 전 가계산까지 저장됐다는 조건은 실패했다.

기존 완료 이력의 봇 시각 경계·정렬, 완료 0원 대회 검색, 실제 거래 기록 기반 누적 배당의 완료 사례와 HTTP 직렬화는 통과했다. 이 결과를 미정산 혼합 사례의 통과로 확장하지 않는다.

백엔드 수정 후 변경 영역을 먼저 실행하고, 전체 `test`를 다시 실행해야 한다. 생성자 의존성이 달라지면 QA 준비 코드를 새 주입 구조에 맞추되 기대 동작은 유지한다. 백엔드 수정 후 통과 결과는 아직 없다.

---

## 변경 지도

기존 “FT 후 배당 행 없음” 검증은 저장 점수·금액·완료 시각 null·현금 불변·같은 ID로 교체했다. 새 테스트를 비활성화하지 않았으며, FK 검사나 테스트 전용 스키마 우회는 없다.

### `DividendServiceTest`

- `previewUsesStoredRosterStatsWithoutPaying()` 수정 — [FT 전 LIVE 자료는 기존 계산 경로로 미리보기](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:94>).
- `previewKeepsUncollectedStatsUnknown()` 수정 — [FT 전 미수집 통계는 null 유지](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:118>).
- `settleSkipsWhenAlreadySettled()` 수정 — [정산 완료된 0원도 재지급 차단](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:167>).
- `snapshotsAvailableAndLockedSharesAtFullTime()` 수정 — [FT 수량과 score=1000·주당100·미정산 결과 저장](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:192>).
- `repeatedFullTimePreservesFirstEntitlementSnapshot()` 수정 — [반복 처리에서 기존 수량 유지](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:231>).
- `settlementUpdatesPendingPayoutWithSameId()` 추가 — [양수·0원 최종 정산에서 같은 ID와 실제 도메인 값 검증](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:340>).
- `provisionalPayoutIsNotSettled()` 추가 — [가계산 행 존재를 지급 완료로 오판하지 않음](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:328>).
- `fullTimeDoesNotPersistFakeZeroForIncompleteInputs()` 추가 — [스탯·난이도 결측을 가짜 0원으로 저장하지 않음](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:383>).
- `fullTimePersistsKnownZeroAsProvisional()` 추가 — [실제 0원 가계산 저장](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:400>).
- `postFullTimePreviewUsesPersistedPayoutWithoutRecalculation()` 추가 — [저장 값과 다른 최신 스탯으로 재계산하지 않음](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:419>).
- `postFullTimePreviewKeepsMissingPayoutUnknown()` 추가 — [저장 행이 없으면 계산 결과 null 유지](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendServiceTest.java:438>).

### `DividendPayoutFlowTest`

- `paysFinalDividendOnceFromFullTimeQuantity()` 수정 — [FT 임시 행을 같은 ID로 확정하고 FT 10주로 지급](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendPayoutFlowTest.java:164>).
- `settlesProvisionalZeroOnceWithoutCashMovement()` 추가 — [0원 임시 행도 완료하며 현금·거래 기록 이동 없음](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/DividendPayoutFlowTest.java:210>).

### `FixtureSettlementServiceSupplementTest`

- `existingRosterSupplementDoesNotRecaptureFullTimeHolders()` 추가 — [기존 명단 선수 보완은 수량 재수집 없이 상태에 맞게 처리](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/service/FixtureSettlementServiceSupplementTest.java:134>).

### `ReplayMarketFlowIntegrationTest`

- `replaysOneFixtureFromListingToDividend()` 수정 — [FT 무행 검증을 저장값·완료 시각·현금 불변·동일 ID 검증으로 교체](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:503>).
- `secondPlayerLedgerFailureRollsBackWholeFixtureBeforeIdempotentRetry()` 수정 — [6.8 정정 커밋 후 두 실제 지급 실패와 최신 가계산 복구 검증](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:694>).
- `manualCorrectionRefreshesProvisionalAmountAndPreservesFullTimeQuantity()` 추가 — [수기 정정·관리자 저장 조회·FT 10주 지급·완료 결과 보존](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:787>).
- `missingInputsCreateProvisionalOnlyAfterStatsOrOddsAreFilled()` 추가 — [스탯·odds 보완 후 가계산 생성, 수량 불변](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:837>).
- `existingRosterWithNoFullTimeHoldersNeverCapturesLaterBuyers()` 추가 — [FT 보유자 0명은 odds 유무와 무관하게 후발 매수자 제외](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:873>).
- `zeroProvisionalDividendCompletesWithoutMoneyMovement()` 추가 — [실제 DB의 0원 가계산·완료 전환](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:902>).
- `staleSettlementCandidateCannotPayHeldOrCanceledFixture()` 추가 — [조회 뒤 보류·취소된 대상의 지급 차단, 해제·취소 상태 검증](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:926>).
- `fullTimeFailureRollsBackProvisionalEntitlementsAndFixtureState()` 추가 — [실제 FT 쓰기 뒤 오류 주입으로 상태·수량·가계산 롤백](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:969>).
- `manualCorrectionAndSettlementAreSerializedWithoutReopeningPayout()` 추가 — [수기 우선·정산 우선·중복 정산을 독립 트랜잭션과 latch로 제어](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:1002>).
- `assertStoredPreview()` 추가 — [실제 관리자 서비스의 반복 조회에서 재계산·금액 변경 없음](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:1077>).
- `clearDatabase()` 수정 — [정정 이벤트의 자기참조 FK를 지켜 후속 이벤트부터 정리](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java:1310>).

### `ApiFixtureLifecycleIntegrationTest`

- `failedApiFinalCheckPaysNothingThenRetriesThroughRealDividendTransaction()` 수정 — [API 실패 중 가계산 보존, 최종 확인 정정과 같은 ID 정산](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ApiFixtureLifecycleIntegrationTest.java:391>).
- `rawPlayerStatsReachFullTimeAndSingleDividend()` 수정 — [실제 API 어댑터의 FT 저장·정확한 유예 경계·같은 ID 지급](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ApiFixtureLifecycleIntegrationTest.java:538>).

### `PlayerDiscoveryIntegrationTest`

- `provisionalDividendSettledAtColumnIsNullable()` 추가 — [실제 MySQL의 settled_at NULL 허용 계약](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:302>).
- `providesProvisionalAndCompletedZeroDividendHistory()` 추가 — [native projection·DTO의 상태·완료 시각·결측·실제 0](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:319>).
- `preservesDividendRangesWithProvisionalRows()` 추가 — [최근 10경기·이번 시즌·전체의 범위·정렬·페이지 유지](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:368>).
- `discoveryRequiresCompletedDividendInRequestedCompetition()` 추가 — [대회 필터에서 미정산 제외, 완료 0원 포함](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:401>).
- `completedOtherCompetitionDoesNotQualifyProvisionalCompetition()` 추가 — [다른 대회 완료 행으로 요청 대회 미정산을 통과시키지 않음](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:419>).
- `settledExpectationHistoryUsesCompletedTimestampOnly()` 추가 — [봇 이력의 미정산 제외와 기준 시각 직전·정확한 시각·직후](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:438>).
- `settledExpectationHistoryKeepsPlayerKickoffAndPayoutIdOrder()` 추가 — [선수·킥오프·지급 ID 기준 순서](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:461>).
- `insertDividendPayout()` 수정 — [DATETIME 준비 데이터를 UTC LocalDateTime으로 바인딩](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/PlayerDiscoveryIntegrationTest.java:725>).

### `PlayerServiceTest`

- `mapsDividendHistoryStateAndSettlementTimeWithoutReplacingMissingOrZeroStats()` 추가 — [실제 서비스의 네 상태 매핑과 null·0 보존](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/PlayerServiceTest.java:195>).
- `returnsDividendStateAndSettlementTimeThroughPlayerHttp()` 추가 — [선수 배당 HTTP JSON의 상태·완료 시각과 기존 필드](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/PlayerServiceTest.java:248>).

### `HoldingQueryIntegrationTest`

- `cumulativeDividendUsesCashLedgerInsteadOfPayoutEstimates()` 추가 — [누적 배당은 실제 지급 거래 기록만 합산](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/market/integration/HoldingQueryIntegrationTest.java:128>).

### `AdminFixtureControllerTest`

- `returnsDividendPreviewStateSettlementTimeAndNullableEstimateAsJson()` 추가 — [관리자 HTTP JSON의 상태·완료 시각·null 예상액·실제 0](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/api/AdminFixtureControllerTest.java:204>).

---

## 재실행

프로젝트 디렉터리에서 JDK 25를 사용한다.

```powershell
$env:JAVA_HOME = 'C:\Users\Gunho\.jdks\ms-25.0.3'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\gradlew.bat compileTestJava
.\gradlew.bat test
```

최종 검증: 테스트 컴파일 성공, 전체 1,225개 중 통과 1,168·실패 56·비활성화 1. **전체 통과 완료 조건은 미충족이다.**

