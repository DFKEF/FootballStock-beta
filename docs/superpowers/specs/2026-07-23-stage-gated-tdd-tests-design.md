# FootballStock 단계별 TDD 테스트 정리 설계

> 현재 구현 범위는 `System Structure.md`의 1단계 순수 계산 커널이다. 미래 단계 테스트는 삭제하지 않고 `@Disabled`로 보관하며, 기본 테스트 실행에서는 현재 단계만 평가한다.

## 1. 목표

- 구현된 1단계 테스트는 계속 실행한다.
- 2단계 이후 테스트는 컴파일 가능한 TDD 명세로 보존하되 실행하지 않는다.
- `UnsupportedOperationException("TODO ...")`가 넓은 예외 단언을 만족시키는 거짓 양성을 제거한다.
- 문서가 정하지 않은 반올림 방식이나 API를 테스트가 임의로 확정하지 않게 한다.
- 운영 코드는 수정하지 않는다.

---

## 2. 테스트 실행 경계

### 현재 활성 범위

> 1단계 순수 계산 테스트만 기본 실행한다.

- `MoneyTest`
- `LeagueStrengthCalculatorTest`
- `Es0CalculatorTest`
- `HistoricalScoreNormalizerTest`
- `StatScoreCalculatorTest`의 `seasonAggregateMilli`와 `StatScore.totalMilli` 영역

`HistoricalScoreNormalizerTest.cherkiLigue1FullChain`은 필요한 `coefficientFor`가 구현되어 있으므로 활성 상태를 유지한다.

### 미래 단계 보관

| 단계 | 테스트 영역 |
|---|---|
| 2단계 | Spring Context, JPA, MySQL 부트 테스트 |
| 3단계 | 거래 기록, 재생 검증, 리그 계수 동기화, 시장 설정, 상장 조립 |
| 4단계 | 주문 검증·접수·매칭·체결 정산 |
| 5단계 | 경기별 점수, odds 가중치, 배당, 이벤트 수집, 리플레이, 봇 |
| 6단계 | 선수·지갑·시장 조회와 캔들 집계 |
| 7단계 | 회원가입·로그인·JWT |

각 테스트 클래스에는 구현 단계와 활성화 조건을 설명하는 `@Disabled`를 붙인다.

`StatScoreCalculatorTest`는 1단계와 5단계가 섞여 있으므로 경기별 `calculateMilli` 중첩 클래스에만 `@Disabled`를 붙인다.

---

## 3. 테스트 결함 수정

### 거짓 양성 차단

> TODO 예외가 검증 실패 테스트를 통과시키면 TDD의 RED 단계가 사라진다.

- `LeagueStrengthSyncServiceTest`의 입력 검증 실패 테스트는 `UnsupportedOperationException`을 성공으로 인정하지 않는다.
- `MarketConfigServiceTest.missingKeyThrows`도 같은 방식으로 TODO 예외를 제외한다.
- 현재 API로 의미 있는 결과를 관찰할 수 없는 테스트에는 메서드 수준의 추가 `@Disabled`를 남긴다.

### Mockito 구성 오류 수정

- `MarketQueryServiceTest`는 `thenReturn(...)` 인자를 계산하는 도중 `tradeOf()`가 다시 `when(...)`을 호출해 `UnfinishedStubbingException`을 일으킬 수 있다.
- `Trade` mock을 먼저 만든 뒤 repository 반환값에 넣어 stubbing 단계를 분리한다.

### 문서에 없는 반올림 규칙 제거

- `FairValueCalculatorTest`가 임의로 확정한 내림 전용 사례를 제거한다.
- `FixtureWeightCalculatorTest`가 임의로 확정한 round-half-up과 `929` 기대값을 제거한다.
- 정확한 나눗셈 예시, 항등성, 비례 관계, clamp와 마진 제거 성질은 유지한다.

### 중복·취약 테스트 정리

- `AuthServiceTest`는 테스트 전용 운영 메서드와 평문 비밀번호 저장 경로에 의존한다. 올바른 미래 명세인 `AuthServiceSpecTest`가 있으므로 중복 파일만 제거한다.
- `AuthServiceSpecTest`는 비밀번호 해시가 `null` 또는 빈 문자열이어도 통과하지 못하게 강화한다.
- `TransactionReplayVerifierTest`의 시스템 계정인 `DIVIDEND_POOL` 행은 `member == null`로 고친다.

---

## 4. 검증 기준

1. 테스트 소스 전체가 컴파일된다.
2. 1단계 순수 계산 테스트가 모두 통과한다.
3. 미래 단계 테스트가 `SKIPPED`로 집계된다.
4. 기본 `gradlew test`가 Docker나 외부 API 없이 성공한다.
5. 운영 코드에는 변경을 만들지 않는다.
