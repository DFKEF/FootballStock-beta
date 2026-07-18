# Player Listing Skeleton Design

## 목적

상장 서비스의 실제 트랜잭션 로직을 구현하기 전에, MVP의 `E[S]₀` 계산 계약이
`ListingRequest`부터 `Es0Calculator`까지 끊기지 않도록 player 골격을 정리한다.

이번 변경은 골격과 계약만 다룬다. 외부 API 호출, JPA 저장, 원장 기록, 상장
트랜잭션은 구현하지 않는다.

## 상장 입력 계약

MVP는 최근 2시즌 데이터가 모두 있는 선수만 지원한다. 관리자는 최종
`es0BaselineMilli`를 직접 입력하지 않고 다음 네 값을 입력한다.

- 직전 시즌 `ΣS* × 1,000`
- 직전 시즌 소속팀 전체 공식 경기 수
- 지지난 시즌 `ΣS* × 1,000`
- 지지난 시즌 소속팀 전체 공식 경기 수

`ListingRequest`는 합계에 `@PositiveOrZero`, 경기 수에 `@Positive`를 적용한다.
`ListingService`는 이 네 값을 `Es0Calculator.calculateMilli`에 전달해 최종
`E[S]₀ × 1,000`을 얻는 책임을 갖는다.

경기별 원시 스탯을 요청 DTO에 넣지 않는다. `S → S* → ΣS*` 집계는 상장 요청보다
앞선 수집·집계 경계의 책임이며, 부분 데이터와 신인 경로는 v1.1 범위다.

## 계산기 계약

`Es0Calculator`는 DB나 외부 API를 모르는 순수 계산기로 유지한다.

- 두 시즌 경기 수는 모두 양수여야 한다.
- 두 시즌 `ΣS*`는 0 이상이어야 한다.
- 통분 후 마지막 한 번만 내림한다.
- 유효한 입력의 계산 결과에만 500 milli 하한을 적용한다.
- 매개변수 이름과 Javadoc은 입력이 환산 완료된 `ΣS*`임을 명시한다.

## 국가계수 provider 계약

`AssociationCoefficientProvider`는 파싱된 협회 목록만 반환하지 않는다. 동기화
서비스가 D41 검증과 감사 필드를 채울 수 있도록 다음을 묶은 결과 record를 반환한다.

- 응답의 `baseYear`
- 응답 원문 해시
- 협회별 원본 계수 목록

provider는 외부 응답을 가져오고 내부 형식으로 변환한다. 50개국 이상, rank 1
유일성, 최대 계수 일치, 양수·중복 검사는 `LeagueStrengthSyncService`의 책임으로
유지한다.

## 문서와 Javadoc

현재 계약과 어긋나는 다음 설명을 정리한다.

- 4제곱근과 `[600, 1100]` 잔재를 제곱근과 `[600, 1000]`으로 수정
- 잉글랜드 고정 기준 표현을 해당 시즌 UEFA 계수 1위 리그 기준으로 수정
- 이미 확정된 `Es0Calculator` 시그니처 TODO 제거
- `FORMULAS.md`의 구현 상태 표를 현재 코드 상태와 일치시킴
- 수정하는 public API와 record component의 Javadoc을 완성

## 테스트 경계

Spring과 JPA 없이 다음 순수 계산 계약을 검증한다.

- `Es0Calculator`: 정상 통분, 500 하한, 0점 합계, 0·음수 경기 수, 음수 합계
- `LeagueStrengthCalculator`: 1위 리그, 제곱근 표본, 600 하한, 잘못된 계수
- `HistoricalScoreNormalizer.adjustedTotalMilli`: 생산 항에만 계수 적용, 출전점과
  퇴장 페널티 불변, 최종 0 하한

아직 TODO인 `coefficientFor`, provider HTTP 호출, 동기화 저장, 상장 트랜잭션의
구현 테스트는 이번 범위에 포함하지 않는다.
