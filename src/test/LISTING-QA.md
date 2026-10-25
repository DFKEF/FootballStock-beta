# 상장 QA 실행 보고서

> 상장 문제를 재현하는 테스트를 작성했다. 운영 동작 수정과 수정 후 전체 통과 확인은 남아 있다.

## 1. 현재 상태와 담당

QA 변경은 `src/test/**`에 한정한다. 작업 시작 때 이미 있던 운영 코드 변경과 다른 테스트의 사용자 변경은 보존했다.

B1~B4의 시간 타입, 관리자 선택 요청, 검토 결과 응답, 오류 코드가 제공되어 운영 코드와 기존·신규 테스트가 컴파일된다. 테스트 작성 전에 추가로 필요한 공개 타입은 없다.

백엔드 담당자는 아래 C1~C5 동작을 구현한다. QA는 기대값을 유지한 채 수정 후 재실행한다.

---

## 2. 백엔드가 수정할 동작

### C1. 원본 통계 파싱

- 출전 0회 기록의 팀·대회 문맥을 남긴다.
- 시간 null·누락과 명시적인 0분을 구분한다.
- 출전 수 결측을 0회나 빈 목록으로 바꾸지 않는다.
- 평점 null·누락·빈 문자열을 결측으로 보존한다. 실제 평점 0은 유효한 값이다.

### C2. 이적 기록 정규화

같은 날짜와 알려진 팀 ID가 유일한 정상 행에 대응할 때만 불완전 중복을 정리한다. 완전 행의 날짜·출발·도착 팀이 같은 중복도 합친다.

대응 없는 행과 충돌은 계속 거절한다. 다른 날짜의 이동, 임대, 복귀를 유지한다. 현재 소속 선택과 과거 소속 구간 계산에 모두 적용한다.

### C3~C5. 상장 정책과 관리자 선택

| 원본 항목 | 계산과 응답 |
|---|---|
| 정상 자료의 출전 0회 | 점수·출전 수 0, 메타데이터·G 유지 |
| 출전 양수·시간 결측 | 자동 제외, 계산용 출전 수 0, G 유지 |
| 출전 양수·시간 0 이상·평점 결측 | 시간 임계값 없이 관리자 선택 필요 |
| 중립 선택 | 원본 null 유지, 계산용 평점 6500, 나머지 성과·출전 수·G 유지 |
| 제외 선택 | 선택한 시즌·팀·대회의 점수·출전 수·G 함께 제외 |
| 실제 평점 0 | 정상 계산, 검토 항목으로 바꾸지 않음 |

국가대표·미분류·명시적 제외 대회는 먼저 거른다. 계산에서 제외된 통계도 소속 구간과 국내 컵의 리그 강도 식별에 필요한 문맥은 남긴다.

선택은 `seasonYear/teamId/leagueId`에만 적용한다. 중복 키, 없는 키, 다른 시즌, 정상 평점, 시간 결측 자동 제외, 미지원 항목과 null action을 거절한다. 실제 상장은 원본을 재조회하여 선택을 다시 검증한다.

- 미결정 미리보기: `valid=false`, 최종 E[S]₀·D null, 검토 항목 반환.
- 미결정 실제 상장: `LISTING_REVIEW_REQUIRED`.
- 적용할 수 없는 선택: `INVALID_LISTING_STAT_DECISION`.
- 계산 범위·G 소실, 확인된 두 시즌 무출전: `LISTING_DATA_INSUFFICIENT`.

최근 무출전 시즌을 과거 시즌으로 교체하거나 빈 응답을 무출전으로 만들지 않는다. 경기별 선수 통계 조회를 추가하지 않는다.

---

## 3. 선수별 연결 검증과 자료 범위

| 사례 | 보존한 관찰 필드 | 테스트가 요구하는 결과 |
|---|---|---|
| 돈나룸마 1622 | 2025-09-01 out=null→50 및 85→50 | 정상 이적으로 정리한 뒤 DB 상장 |
| 부슈코비치 387521 | 2025-06-01 out=null→47 및 608→47 | 정상 이동과 이적 당일 구간을 보존한 DB 상장 |
| 자케 367636 | 2025-02-04 out=null→94 및 99→94, 컵 1회·선발 1회·90분·평점 null | 관리자 제외로 선택한 컵 점수·출전·G만 제거 |
| 킨스키 265826 | 2025 UEFA 슈퍼컵 1회·선발 0회·시간 null·평점 null | 자동 제외하되 G 유지 |
| Kurt 7094 | 2016 리그 2회·4분, 컵 1회·0분, 모두 평점 null | 미결정 거절, 중립 선택 시 기본점 1000+500 |

관찰한 이상 필드를 고정한 JSON을 사용한다. 나머지 성적 필드, 프로필 일부, 달력·경기 일정은 합성 자료이며 테스트 주석에 구분했다. 전체 API 응답을 실측한 자료로 취급하지 않는다. 테스트 실행 중 실제 API-Football을 호출하지 않는다.

DB 테스트는 실제 API 어댑터, 상장 서비스 프록시, 저장소, 계산기, 봇 설정과 원장을 연결한다. HTTP 서버에 등록하지 않은 URL은 실패한다.

성공 경로에는 선수 동결값·시즌 입력·봇 기준값·원장 균형·중복 자금 배정 방지를 검증하는 assertion이 포함되어 있다. 현재 신규 상장 성공 사례는 운영 실패로 이 assertion까지 도달하지 못했다.

새 롤백 사례는 실제 원장 INSERT의 오류 메시지까지 도달해야 통과한다. 현재는 평점 처리에서 먼저 실패하므로 신규 선택 경로의 롤백은 아직 확인되지 않았다. 기존 정상 상장·롤백 연결 사례는 별도로 통과했다.

무출전의 고정 기대값은 이전 `120000milli/G40`, 최근 `0/G38`, 상장가 `100pt`에서 `E[S]₀=900milli`, `D=222unit`다.

---

## 4. 테스트 교체와 실행 환경

`skipsUnratedCompetitionWithoutAppearances`를 `preservesCompetitionContextWithoutAppearances`로 교체했다. 무출전 자료를 삭제하는 동작 대신 계산에 필요한 문맥을 검증한다.

기존 결측 평점·분류 소실 테스트는 일반 예외 확인에서 정해진 업무 오류 코드와 쓰기 없음 검증으로 수정했다. 평점 검토 중에도 G 조회 성공·실패를 독립적으로 확인한다.

일반 상장·미리보기·수동 요청의 생략/null/빈 선택 목록은 HTTP 테스트에 모았다. 수동 상장의 처리 정책은 실제 공통 서비스 경로에서 확인한다. HTTP 서비스 대역은 바인딩·응답·예외 처리·보안 계약을 검증하며 계산의 증거로 사용하지 않는다.

- JDK 25와 기존 MySQL 8.4 Testcontainers·`@ServiceConnection` 사용.
- 새 MySQL에서 V1·V2 실제 마이그레이션 적용. FK 검사나 스키마를 우회하지 않음.
- UEFA 슈퍼컵 분류는 CSV 파싱과 계산기로 검증. factor 1000은 실제 마이그레이션 값을 유지하여 조회.
- 리더보드의 원장 정리 `DELETE`를 전용 컨테이너의 `TRUNCATE`로 수정.
- 전체 실행의 힙 부족을 줄이도록 [spring.properties](<D:/BackendStudy/Project Files/FootballStock/src/test/resources/spring.properties:1>)에서 Spring 테스트 컨텍스트 캐시를 2개로 제한.

---

## 5. 최종 실행 결과

2026-10-11에 JDK 25로 기존 `test` task를 새로 실행했다. Docker 접근이 가능했고 MySQL 8.4 연결 검증도 실행했다. 과거 XML은 결과 근거로 사용하지 않았다.

| 구분 | 수 |
|---|---:|
| 발견한 실행 사례 | 1,159 |
| 실제 실행 | 1,158 |
| 통과 | 1,089 |
| 실패 | 69 |
| 비활성화 | 1 |

운영 코드·테스트 컴파일은 성공했다. 전체 task는 테스트 실패로 종료했다. 최종 실행에는 힙 부족이나 컨텍스트 초기화 실패가 없었다.

소스의 테스트 메서드는 112개 Java 파일에 880개다. 파라미터화된 실행 사례 수와 구분한다. 이번 QA 작업에서 변경한 Java 파일은 9개이며, 그 파일들의 테스트 메서드 수는 157개에서 194개로 37개 늘었다. 사용자 변경인 `AuthServiceTest`는 이 집계에서 제외했다.

### 실패 분포

| 클래스 | 실행 사례 | 실패 | 백엔드 확인 항목 |
|---|---:|---:|---|
| ApiFootballListingDataProviderTest | 77 | 10 | C2: 불완전 중복·완전 중복과 현재 소속 해석 |
| ApiFootballPlayerStatsProviderTest | 24 | 5 | C1: 무출전 문맥·시간 결측·출전 수 결측 |
| ListingServiceTest 및 nested 클래스 | 116 | 47 | C3~C5: 선택 적용·검토 응답·데이터 부족 오류 |
| ListingFlowIntegrationTest | 13 | 7 | 실제 어댑터와 DB를 연결한 신규 상장 경로 |

실패는 위 상장 영역에 한정된다. 호출부에서 먼저 거절된 사례는 뒤의 assertion까지 통과했다는 뜻이 아니다.

관련 통과 결과는 AdminPlayerControllerTest 33개, ListingRequestTest 8개, HistoricalScoreNormalizerTest 22개, CupCatalogImporterTest 6개, LeaderboardIntegrationTest 2개다. ListingFlowIntegrationTest의 기존 6개 사례도 통과했다.

비활성 1개는 기존 `RankingIUefaCoefficientProviderTest`의 외부 사이트 수동 조회다. 이번 작업에서 추가로 비활성화한 테스트는 없다.

실행 명령은 `JAVA_HOME=C:\Users\Gunho\.jdks\ms-25.0.3`을 지정한 `.\gradlew.bat test --console=plain`이다. 실행은 4분 47초에 끝났다. [전체 실행 HTML 보고서](<D:/BackendStudy/Project Files/FootballStock/build/reports/tests/test/index.html>)에서 사례별 예외와 기대값을 확인할 수 있다.

**전체 통과 완료 조건은 미충족이다.** 백엔드가 C1~C5를 수정한 뒤 신규 상장 완료, 저장된 동결값, 중복 지급 방지, 실제 원장 쓰기 후 롤백까지 다시 실행해야 한다. 실패 기대값을 약화하거나 테스트를 비활성화하지 않았다.

---

## 6. 변경한 테스트 메서드

아래는 실제 추가·교체·수정한 테스트와 정리 메서드다. 링크는 신규 메서드의 선언 또는 기존 메서드의 첫 변경 줄을 가리킨다. 준비용 HTTP JSON·DB helper는 같은 기존 클래스 안에 두었다.


### `ApiFootballPlayerStatsProviderTest`

- `preservesCompetitionContextWithoutAppearances()` 교체
  - [출전 0회라도 팀·대회 ID와 null 평점 보존 (130번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballPlayerStatsProviderTest.java:130>)

- `preservesMissingMinutes()` 추가
  - [null·누락 시간을 0분과 구분 (149번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballPlayerStatsProviderTest.java:149>)

- `preservesObservedAppearancesWithoutRating()` 추가
  - [Kurt 4분·0분과 자케 90분의 원본 전달 (172번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballPlayerStatsProviderTest.java:172>)

- `rejectsUnknownAppearanceCount()` 추가
  - [출전 수 결측을 무출전으로 바꾸지 않음 (194번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballPlayerStatsProviderTest.java:194>)

- `preservesActualZeroRating()` 추가
  - [실제 평점 0과 결측 구분 (207번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballPlayerStatsProviderTest.java:207>)


### `ApiFootballListingDataProviderTest`

- `resolvesObservedIncompleteDuplicateTransfers()` 추가
  - [세 선수의 정상·불완전 행, 응답 순서, 중복 (394번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballListingDataProviderTest.java:394>)

- `resolvesIncompleteDestinationWithUniqueCompleteTransfer()` 추가
  - [도착 팀이 빠진 행의 유일한 대응 (408번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballListingDataProviderTest.java:408>)

- `deduplicatesCompleteTransfersWithoutMergingDifferentDates()` 추가
  - [같은 날짜 중복 제거와 다른 날짜 보존 (419번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballListingDataProviderTest.java:419>)

- `preservesLoanAndReturnWhileResolvingIncompleteDuplicate()` 추가
  - [임대·복귀 이동 보존 (432번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballListingDataProviderTest.java:432>)

- `rejectsUnresolvedIncompleteTransfers()` 추가
  - [날짜·팀 불일치와 충돌 경로 거절 (447번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballListingDataProviderTest.java:447>)

- `currentClubSelectionUsesNormalizedObservedTransfer()` 추가
  - [현재 소속 선택에서 정규화된 이적 사용 (463번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/provider/ApiFootballListingDataProviderTest.java:463>)


### `ListingServiceTest`

- `rejectsMissingRatingInIncludedCompetition()` 수정
  - [미결정 오류 코드와 쓰기 없음 (556번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:556>)

- `rejectsListingWhenNoClassifiedCompetitionRemains()` 수정
  - [계산 범위 소실의 데이터 부족 오류 (574번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:574>)

- `listingRechecksClassificationAfterSuccessfulPreviewBeforeAnyWrites()` 수정
  - [상장 직전 분류 재검증의 오류 코드 (841번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:841>)

- `previewStillChecksTeamGamesWhenRatingIsMissing()` 수정
  - [평점 검토와 G 조회 성공·실패를 독립 확인 (909번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:909>)

- `autoExcludesMissingMinutesButKeepsFixturesAndRawValues()` 추가
  - [시간 결측 시 점수·출전 수 제외, G·원본 보존 (1414번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1414>)

- `missingRatingAlwaysRequiresReviewRegardlessOfMinutes()` 추가
  - [0~9000분에서 임계값 없이 검토 필요 (1449번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1449>)

- `neutralRatingOnlyReplacesTheRatingComponent()` 추가
  - [중립 평점만 적용, 득점·도움·퇴장·G 보존 (1479번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1479>)

- `zeroAppearancesKeepSeasonMetadataAndGamesWithoutRatingReview()` 추가
  - [무출전 시즌 유지와 E[S]₀=900·D=222 (1515번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1515>)

- `retainedDomesticLeagueMetadataSuppliesCupCoefficient()` 추가
  - [제외와 별개로 국내 컵의 소속 리그 문맥 유지 (1552번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1552>)

- `rejectsDecisionsOutsideUnresolvedIncludedRows()` 추가
  - [중복·없는 키·정상·자동 제외·미지원 선택 거절 (1597번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1597>)

- `rejectsTwoSeasonsWithoutEffectiveAppearances()` 추가
  - [두 시즌 무출전을 최종 하한으로 상장하지 않음 (1636번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1636>)

- `decisionOnlyResolvesItsSeasonTeamAndCompetitionKey()` 추가
  - [팀·시즌·대회별 선택 격리 (1659번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1659>)

- `keepsSelectedZeroSeasonInsteadOfFallingBackToOlderSeason()` 추가
  - [최근 무출전 시즌을 오래된 시즌으로 교체하지 않음 (1712번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1712>)

- `positiveAppearancesWithZeroScoresAreSufficient()` 추가
  - [유효 출전의 점수 0과 데이터 부족 구분 (1731번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1731>)

- `rejectsStaleDecisionWhenActualListingRefetchesAResolvedRating()` 추가
  - [상장 시 재조회한 자료로 선택 재검증 (1751번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1751>)

- `rejectsInsufficientSeasonDataWithoutInventingInputs()` 추가
  - [빈 통계·G 결측을 무출전 자료로 보충하지 않음 (1775번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1775>)

- `exclusionOnlyRemovesFixturesForTheSelectedTeamAndCompetition()` 추가
  - [같은 대회의 다른 팀 일정·성과 보존 (1797번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1797>)

- `manualListingUsesTheSameStatReviewPolicy()` 추가
  - [실제 수동 상장과 공통 서비스의 네 처리 정책 (1831번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/ListingServiceTest.java:1831>)


### `ListingFlowIntegrationTest`

- `recordedPartialTransferDoesNotPreventApiBackedListing()` 추가
  - [돈나룸마·부슈코비치의 실제 어댑터와 DB 상장 (364번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/ListingFlowIntegrationTest.java:364>)

- `jacquetExclusionDropsOnlyMatchingCupFixtures()` 추가
  - [자케 선택 항목의 점수·출전·G만 제외 (416번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/ListingFlowIntegrationTest.java:416>)

- `kinskyMissingMinutesAutomaticallyExcludeOnlyNumerator()` 추가
  - [킨스키 시간 결측 자동 제외와 G 유지 (472번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/ListingFlowIntegrationTest.java:472>)

- `kurtUnresolvedReviewPreviewAndDeniedListingWriteNothing()` 추가
  - [Kurt 검토 필요와 미리보기·거절의 무저장 (512번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/ListingFlowIntegrationTest.java:512>)

- `kurtNeutralDecisionsPreserveRawNullAndFreezeOnlyAppearanceBase()` 추가
  - [Kurt 기본점 1000+500·원본 null·동결값 일치 (540번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/ListingFlowIntegrationTest.java:540>)

- `apiBackedFinalFundingFailureRollsBackEveryListingWrite()` 추가
  - [실제 원장 INSERT 오류까지 도달한 뒤 전체 롤백 (567번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/integration/ListingFlowIntegrationTest.java:567>)


### `AdminPlayerControllerTest`

- `allListingEndpointsAcceptLegacyJsonWithoutDecisions()` 추가
  - [일반·미리보기·수동의 생략/null/[] 요청 (76번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/api/AdminPlayerControllerTest.java:76>)

- `allListingEndpointsBindDecisionsAndPreserveRawRatingInReviews()` 추가
  - [선택 JSON과 원본 null·계산용 6500 응답 (100번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/api/AdminPlayerControllerTest.java:100>)

- `allListingEndpointsRejectUnknownStatDecisionAction()` 추가
  - [알 수 없는 action을 HTTP 400으로 거절 (140번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/api/AdminPlayerControllerTest.java:140>)

- `listingErrorsExposeStableProblemDetailStatusAndCode()` 추가
  - [실제 예외 처리기의 422/400/422 계약 (155번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/api/AdminPlayerControllerTest.java:155>)

- `actualSecurityChainProtectsAllListingEndpoints()` 추가
  - [실제 보안 필터의 401·403·관리자 접근 (177번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/api/AdminPlayerControllerTest.java:177>)


### `ListingRequestTest`

- `preservesStatDecisionInJsonRoundTrip()` 추가
  - [선택 키·action의 JSON 입력과 출력 (23번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/dto/ListingRequestTest.java:23>)


### `HistoricalScoreNormalizerTest`

- `continentalCompetitionUsesOnlyCompetitionFactor()` 수정
  - [UEFA 슈퍼컵을 리그 강도와 무관한 대회에 포함 (105번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/HistoricalScoreNormalizerTest.java:105>)

- `uefaSuperCupKeepsItsOwnFactor()` 추가
  - [factor 1000으로 성과 11000 유지 (108번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/HistoricalScoreNormalizerTest.java:108>)


### `CupCatalogImporterTest`

- `importsOnlyRequiredCupColumns()` 수정
  - [기존 CSV 파싱 사례에 UEFA 슈퍼컵 분류 추가 (38번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/player/service/CupCatalogImporterTest.java:38>)


### `LeaderboardIntegrationTest`

- `clearFixtures()` 수정
  - [전용 테스트 컨테이너의 append-only 원장을 TRUNCATE로 정리 (79번째 줄)](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/market/integration/LeaderboardIntegrationTest.java:79>)



