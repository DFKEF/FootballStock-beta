# Event Type Normalization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 타임라인 이벤트 계약을 7개 사건 타입으로 정리하고 평점·범용 JSON 페이로드를 스탯 모델과 분리한다.

**Architecture:** `EventType`이 provider와 ingest가 공유하는 타입 계약의 정본이다. `NormalizedEvent`와 `PlayerMatchEvent`는 사건 식별·정정에 필요한 구조만 유지하며, 평점은 `PlayerMatchStat.ratingMilli`에만 저장한다.

**Tech Stack:** Java 25, Spring Boot, JPA, JUnit 5, Gradle, MySQL/Flyway, Markdown

## Global Constraints

- 경기 이벤트는 `GOAL`, `ASSIST`, `YELLOW_CARD`, `RED_CARD`, `SUB_IN`, `SUB_OUT`, `VAR_CANCEL` 7종이다.
- 뉴스 이벤트 5종을 포함한 `EventType` 전체는 정확히 12종이다.
- `RATING`, `CARD`, `rawPayload` 호환 계층은 남기지 않는다.
- 배당은 `PlayerMatchStat`만 읽고 이벤트 타임라인을 계산 입력으로 사용하지 않는다.

---

### Task 1: 이벤트 타입 계약 고정

**Files:**
- Create: `src/test/java/com/dfkef/footballstock/feed/domain/EventTypeTest.java`
- Modify: `src/main/java/com/dfkef/footballstock/feed/domain/EventType.java`
- Modify: `src/test/java/com/dfkef/footballstock/bot/strategy/ValueInvestorStrategyTest.java`

**Interfaces:**
- Consumes: `EventType.values()`
- Produces: 7개 경기 이벤트와 5개 뉴스 이벤트의 enum 계약

- [ ] **Step 1: 정확한 enum 목록을 단언하는 실패 테스트 작성**

```java
assertArrayEquals(new EventType[]{
        GOAL, ASSIST, YELLOW_CARD, RED_CARD, SUB_IN, SUB_OUT, VAR_CANCEL,
        TRANSFER_RUMOR, TRANSFER_CONFIRMED, INJURY, SUSPENSION, RETURN
}, EventType.values());
```

- [ ] **Step 2: 테스트 컴파일 실패 확인**

Run: `./gradlew test --tests com.dfkef.footballstock.feed.domain.EventTypeTest`
Expected: `YELLOW_CARD`와 `RED_CARD`를 찾지 못해 컴파일 실패

- [ ] **Step 3: enum과 옐로카드 테스트 픽스처 수정**

```java
GOAL, ASSIST, YELLOW_CARD, RED_CARD, SUB_IN, SUB_OUT, VAR_CANCEL,
TRANSFER_RUMOR, TRANSFER_CONFIRMED, INJURY, SUSPENSION, RETURN
```

`ValueInvestorStrategyTest`의 `EventType.CARD`는 `EventType.YELLOW_CARD`로 바꾼다.

- [ ] **Step 4: 이벤트 타입 테스트 통과 확인**

Run: `./gradlew test --tests com.dfkef.footballstock.feed.domain.EventTypeTest`
Expected: PASS

### Task 2: 범용 JSON 페이로드 제거

**Files:**
- Modify: `src/main/java/com/dfkef/footballstock/feed/domain/PlayerMatchEvent.java`
- Modify: `src/main/java/com/dfkef/footballstock/feed/provider/NormalizedEvent.java`
- Modify: `src/test/java/com/dfkef/footballstock/feed/service/EventIngestServiceTest.java`
- Modify: `src/main/resources/db/migration/V1__create_member.sql`

**Interfaces:**
- Consumes: `NormalizedEvent(provider, externalEventId, fixtureId, playerId, eventType, minute, supersedesExternalEventId)`
- Produces: 타입 없는 원문 JSON에 의존하지 않는 정규화 이벤트 계약

- [ ] **Step 1: 모든 `NormalizedEvent` 테스트 픽스처에서 마지막 raw payload 인자 제거**

```java
new NormalizedEvent("REPLAY", externalEventId, 10L, 7L, EventType.GOAL, 67, null)
```

- [ ] **Step 2: 기존 8개 인자 record 때문에 컴파일 실패 확인**

Run: `./gradlew compileTestJava`
Expected: 생성자 인자 개수 불일치로 컴파일 실패

- [ ] **Step 3: record와 엔티티에서 rawPayload 제거**

```java
public record NormalizedEvent(
        String provider,
        String externalEventId,
        Long fixtureId,
        long playerId,
        EventType eventType,
        Integer minute,
        String supersedesExternalEventId
) {}
```

`PlayerMatchEvent`의 `rawPayload` 필드와 설명을 삭제하고, V1의 남은 주석도 삭제한다.

- [ ] **Step 4: feed 테스트 컴파일 확인**

Run: `./gradlew compileTestJava`
Expected: PASS

### Task 3: 설계 문서 동기화와 회귀 검증

**Files:**
- Modify: `D:/BackendStudy/Markdown/Project/FootballStock/DOMAIN-MODEL-MAP.md`
- Modify: `D:/BackendStudy/Markdown/Project/FootballStock/PLAYER-EXCHANGE-DESIGN.md`
- Verify: `D:/BackendStudy/Markdown/Project/FootballStock/System Structure.md`

**Interfaces:**
- Consumes: 확정된 `EventType`과 `NormalizedEvent` 계약
- Produces: 코드와 일치하는 프로젝트 정본 문서

- [ ] **Step 1: 도메인 맵의 rawPayload 행과 CARD·RATING 항목 삭제 및 두 카드 타입 추가**

경기 이벤트 설명은 배당 입력이 아니라 타임라인·봇 반응용임을 명시한다.

- [ ] **Step 2: D45와 데이터 모델에서 정본 경계 수정**

`ratingMilli`·`redCards`는 `PlayerMatchStat`의 정형 필드이고, `raw_payload`는 저장하지
않는다는 문장으로 통일한다. 라이브 평점 누락은 `RATING` 이벤트가 아니라 정정 유예
안의 `PlayerMatchStat` 갱신으로 처리한다.

- [ ] **Step 3: 남은 이전 계약 검색**

Run: `rg -n "EventType\\.CARD|\\bRATING\\b|rawPayload|raw_payload|event_type\(.*CARD" src D:/BackendStudy/Markdown/Project/FootballStock`
Expected: 이전 계약을 주장하는 코드나 문서 결과 0건

- [ ] **Step 4: 관련 테스트 실행**

Run: `./gradlew test --tests com.dfkef.footballstock.feed.domain.EventTypeTest --tests com.dfkef.footballstock.feed.service.EventIngestServiceTest --tests com.dfkef.footballstock.bot.strategy.ValueInvestorStrategyTest`
Expected: PASS 또는 기존 `@Disabled` 테스트는 SKIPPED, 실패 0건

- [ ] **Step 5: 전체 회귀 테스트 실행**

Run: `./gradlew test`
Expected: BUILD SUCCESSFUL
