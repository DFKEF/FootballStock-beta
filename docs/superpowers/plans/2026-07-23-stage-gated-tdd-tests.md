# FootballStock 단계별 TDD 테스트 정리 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 현재 구현된 1단계 순수 계산 테스트만 기본 실행하고, 이후 단계 테스트는 구현 순서를 안내하는 컴파일 가능한 `@Disabled` 명세로 보관한다.

**Architecture:** 테스트 클래스의 책임이 속한 단계에 따라 JUnit 5 `@Disabled`를 적용한다. 한 클래스에 현재 단계와 미래 단계가 섞인 경우에는 미래 기능을 담당하는 중첩 클래스만 비활성화하고, 거짓 양성·Mockito 구성 오류·문서에 없는 반올림 규칙처럼 테스트 자체의 결함도 함께 바로잡는다.

**Tech Stack:** Java 25, Spring Boot, Gradle, JUnit 5, AssertJ, Mockito

## Global Constraints

- 기준 문서는 `Markdown/Project/FootballStock` 아래 전체 문서이며, 충돌 시 `PLAYER-EXCHANGE-DESIGN.md`를 우선한다.
- 운영 코드는 수정하지 않는다.
- 1단계 순수 계산 테스트에는 `@Disabled`를 붙이지 않는다.
- 2~7단계 테스트는 삭제하지 않고 단계와 활성화 조건을 설명하는 `@Disabled`로 보관한다.
- 올바른 미래 명세와 중복되며 테스트 전용 운영 API에 의존하는 `AuthServiceTest`만 삭제한다.
- 사용자의 다른 변경이 섞인 dirty worktree이므로 커밋하지 않는다.

---

## 파일 구조

### 현재 활성 테스트

- `src/test/java/com/dfkef/footballstock/global/common/MoneyTest.java`
- `src/test/java/com/dfkef/footballstock/player/service/LeagueStrengthCalculatorTest.java`
- `src/test/java/com/dfkef/footballstock/player/service/Es0CalculatorTest.java`
- `src/test/java/com/dfkef/footballstock/player/service/HistoricalScoreNormalizerTest.java`
- `src/test/java/com/dfkef/footballstock/player/service/StatScoreCalculatorTest.java`의 1단계 영역

### 단계별 비활성 테스트

- 2단계: `FootballstockApplicationTests`
- 3단계: `AccountTransactionServiceTest`, `TransactionReplayVerifierTest`, `MarketConfigServiceTest`, `LeagueStrengthSyncServiceTest`, `ListingServiceTest`
- 4단계: `MatchingEngineTest`, `OrderServiceTest`, `OrderValidatorTest`, `TradeSettlerTest`
- 5단계: bot 전략 테스트 5개, `DividendServiceTest`, `FixtureWeightCalculatorTest`, feed 테스트 3개, `StatScoreCalculatorTest.PerMatch`
- 6단계: `CandleAggregatorTest`, `MarketQueryServiceTest`, `PlayerServiceTest`, `WalletServiceTest`
- 7단계: `JwtTokenProviderTest`, `AuthServiceSpecTest`

### 제거 테스트

- `src/test/java/com/dfkef/footballstock/user/service/AuthServiceTest.java`

---

### Task 1: 단계별 실행 경계 설정

**Files:** 위 단계별 비활성 테스트 26개와 `StatScoreCalculatorTest.java`

**Interfaces:**

- Consumes: JUnit 5 `org.junit.jupiter.api.Disabled`
- Produces: 기본 `test` 실행에서 1단계만 실행되는 테스트 경계

- [x] **Step 1: 미래 단계 테스트 클래스에 단계 설명을 추가한다**

```java
import org.junit.jupiter.api.Disabled;

@Disabled("3단계: 거래 기록과 재생 검증 구현 후 활성화")
class TransactionReplayVerifierTest {
}
```

- [x] **Step 2: 혼합 클래스는 미래 중첩 영역만 비활성화한다**

```java
@Nested
@Disabled("5단계: 경기별 스탯 점수 계산 구현 후 활성화")
class PerMatch {
}
```

- [x] **Step 3: 아직 결과를 관찰할 API가 없는 테스트에 추가 활성화 조건을 기록한다**

```java
@Test
@Disabled("거래 구간 조회와 캔들 UPSERT 계약을 추가한 뒤 실제 입출력으로 검증")
void noTradesCreatesNoCandle() {
}
```

적용 대상은 빈 주문장만 확인하는 `MatchingEngineTest`, 결과 없는 `CandleAggregatorTest`, no-op도 통과하는 bot·feed 테스트다.

- [x] **Step 4: 테스트 컴파일을 확인한다**

Run: `gradlew.bat testClasses --no-daemon`

Expected: `BUILD SUCCESSFUL`

---

### Task 2: 거짓 양성과 Mockito 구성 오류 제거

**Files:**

- Modify: `src/test/java/com/dfkef/footballstock/player/service/LeagueStrengthSyncServiceTest.java`
- Modify: `src/test/java/com/dfkef/footballstock/global/common/MarketConfigServiceTest.java`
- Modify: `src/test/java/com/dfkef/footballstock/market/service/MarketQueryServiceTest.java`

**Interfaces:**

- Consumes: 현재 TODO 구현이 던지는 `UnsupportedOperationException`
- Produces: TODO 예외가 검증 성공으로 오인되지 않는 미래 명세

- [x] **Step 1: 광범위 예외 검증에서 TODO 예외를 제외한다**

```java
private static void assertRejectedWithoutTodoException(ThrowingCallable action) {
    RuntimeException exception = assertThrows(RuntimeException.class, action);
    assertFalse(exception instanceof UnsupportedOperationException,
            "TODO 예외가 입력 검증 성공으로 처리되면 안 된다");
}
```

구체적인 도메인 예외가 문서에 정해지지 않았으므로 임의의 예외 타입까지 고정하지 않는다.

- [x] **Step 2: Mockito 중첩 stubbing을 분리한다**

```java
Trade firstTrade = tradeOf(1_000L, 10L);
Trade secondTrade = tradeOf(1_100L, 20L);
when(tradeRepository.findAllByOrderByExecutedAtDesc())
        .thenReturn(List.of(firstTrade, secondTrade));
```

`thenReturn(...)` 인자를 계산하는 도중 `tradeOf()`가 다시 `when(...)`을 호출하지 않게 한다.

- [x] **Step 3: 해당 미래 테스트를 단독 실행해 예상된 skip 상태를 확인한다**

Run: `gradlew.bat test --tests '*LeagueStrengthSyncServiceTest' --tests '*MarketConfigServiceTest' --tests '*MarketQueryServiceTest' --no-daemon`

Expected: 클래스 단계 `@Disabled`로 모두 `SKIPPED`, 컴파일 오류 없음

---

### Task 3: 문서에 없는 반올림 계약 제거

**Files:**

- Modify: `src/test/java/com/dfkef/footballstock/bot/strategy/FairValueCalculatorTest.java`
- Modify: `src/test/java/com/dfkef/footballstock/economy/service/FixtureWeightCalculatorTest.java`

**Interfaces:**

- Consumes: 설계 문서에 명시된 수식, clamp, 단조성
- Produces: 반올림 정책을 임의로 고정하지 않는 수학 명세

- [x] **Step 1: Fair Value의 내림 전용 사례를 제거한다**

정확히 나누어떨어지는 예시, 동일 계수에서의 항등성, 배율 변화에 따른 관계는 유지한다. `flooringOnInexactDivision`과 내림을 규칙으로 선언하는 설명은 삭제한다.

- [x] **Step 2: Fixture Weight의 round-half-up 전용 사례를 제거한다**

`manCityAwayIsUnderdog`의 `929` 기대값과 round-half-up 설명은 삭제한다. 문서에 확정된 exact case, 하한·상한 clamp, 단조성은 유지한다.

- [x] **Step 3: 테스트 컴파일을 확인한다**

Run: `gradlew.bat testClasses --no-daemon`

Expected: `BUILD SUCCESSFUL`

---

### Task 4: 중복·취약 명세 정리

**Files:**

- Delete: `src/test/java/com/dfkef/footballstock/user/service/AuthServiceTest.java`
- Modify: `src/test/java/com/dfkef/footballstock/user/service/AuthServiceSpecTest.java`
- Modify: `src/test/java/com/dfkef/footballstock/economy/service/TransactionReplayVerifierTest.java`

**Interfaces:**

- Consumes: 회원 비밀번호 해시 계약, 시스템 계정의 `memberId == null` 계약
- Produces: 테스트 전용 운영 메서드가 필요 없는 인증 명세와 도메인에 맞는 재생 명세

- [x] **Step 1: 잘못된 중복 인증 테스트를 삭제한다**

`AuthServiceTest`는 운영 코드의 `testSignUp()`·`findByEmail()`에 의존하고 평문 비밀번호 저장 경로를 테스트하므로 제거한다. 7단계의 올바른 미래 명세는 `AuthServiceSpecTest`에 남긴다.

- [x] **Step 2: 비밀번호 해시 검증의 공백을 막는다**

```java
assertThat(savedMember.getPasswordHash()).isNotNull();
assertThat(savedMember.getPasswordHash()).isNotBlank();
assertThat(savedMember.getPasswordHash()).isNotEqualTo(rawPassword);
```

- [x] **Step 3: 시스템 배당 풀 행의 회원 참조를 제거한다**

```java
row(2L, AccountType.DIVIDEND_POOL, null, 1_000L)
```

- [x] **Step 4: 테스트 컴파일을 확인한다**

Run: `gradlew.bat testClasses --no-daemon`

Expected: `BUILD SUCCESSFUL`

---

### Task 5: 전체 회귀 검증

**Files:** 모든 테스트 파일과 Gradle 테스트 리포트

**Interfaces:**

- Consumes: Tasks 1~4의 단계 경계와 명세 수정
- Produces: Docker·외부 API 없이 통과하는 기본 테스트 실행

- [x] **Step 1: 1단계 테스트를 명시적으로 실행한다**

Run:

```powershell
gradlew.bat test `
  --tests '*MoneyTest' `
  --tests '*LeagueStrengthCalculatorTest' `
  --tests '*Es0CalculatorTest' `
  --tests '*HistoricalScoreNormalizerTest' `
  --tests '*StatScoreCalculatorTest' `
  --no-daemon
```

Expected: 활성 1단계 테스트 전부 `PASSED`; `StatScoreCalculatorTest.PerMatch`만 `SKIPPED`

- [x] **Step 2: 전체 테스트를 실행한다**

Run: `gradlew.bat test --no-daemon`

Expected: `BUILD SUCCESSFUL`, 실패 0건, 미래 단계 테스트는 `SKIPPED`

- [x] **Step 3: XML 리포트에서 실행·skip·실패 수를 집계한다**

Run: `Select-String -Path 'build/test-results/test/TEST-*.xml' -Pattern '<testsuite'`

Expected: `failures="0"`, `errors="0"`; 미래 단계에 해당하는 skipped 항목 존재

- [x] **Step 4: 변경 범위를 검토한다**

Run: `git diff -- src/test docs/superpowers`

Expected: 운영 코드 변경 없음, 승인된 테스트와 설계·계획 문서만 변경
