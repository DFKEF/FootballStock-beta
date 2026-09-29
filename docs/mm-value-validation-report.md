# MM·Value 독립 검증 보고

## 1. 구현 불변식

`OrderFlowIntegrationTest`의 실제 체결에 지정가 범위, 양쪽 체결 전 잔량, 양수 수량, maker 가격 검증을 연결했다. 테스트마다 이전 체결·주문·자산을 비운 뒤 초기 상태를 다시 만들며 실제 커밋·정산 경로는 유지한다. 세 테스트는 묶음 실행과 각각의 단독 실행에서 통과했다. `TradeInvariantAssertionsTest`도 매도 지정가 7,125pt보다 낮은 6,624pt 체결 샘플을 검증기가 거부하는지 실행해 통과했다. MM 순판매량, 국고 이관, Value 회차, FT 중복 및 재시작 불변식은 새 구현이 없어 **미검증**이다.

## 2. 원래 두 문제

현재 `MarketMakerStrategy`는 최근 체결가와 재고 skew로 호가를 계산하며, `OrderService.placePostOnlyOrder`가 교차 주문을 보류한다. 새 MM 계산기·종목별 상태·정합화 경로가 현재 작업 트리에 없어 체결 가능한 매도 폐기와 기계적 상승 증폭의 변화는 **판단 보류**다.

## 3. Value 전망

현재 `ValueInvestorStrategy`는 `FairValueCalculator`와 틱 기준가를 사용한다. `RAW_SCORE_FORECAST_V1`의 p·q·μ·F 계산, FT 관측, 회차 상태 구현이 없어 초기 종속성·결장 민감도·c/w 가정의 실제 관측 결과는 없다.

## 4. 대표 시장 흐름

상승→매도→정체/하락→회수 시나리오는 새 MM·Value와 BotEngine을 연결해 실행하지 못했다. 대표 체결 흐름이나 경제적 결과를 추정값으로 기록하지 않는다.

## 5. 재현과 실행 상태

- 최초 시도는 `JAVA_HOME` 미설정으로 테스트 시작 전 종료했다. 이후 설치된 Java 25와 Docker에 접근해 재실행했다.
- `OrderFlowIntegrationTest` 전체: `BUILD SUCCESSFUL`. 세 메서드를 각각 필터링한 단독 실행도 모두 종료 코드 0.
- `TradeInvariantAssertionsTest`: `BUILD SUCCESSFUL`.
- 새 MM·Value의 계산·통합·시나리오 테스트: 대상 구현과 상태 스키마가 없어 작성·실행하지 못함.

## 6. 시장 목적 충족 판정

**판단 보류.** 구현 불변식 테스트와 실제 봇 시장 시나리오의 통과 근거가 아직 없다.
