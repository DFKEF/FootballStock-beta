# FootballStock 독립 테스트 지시문

> 작업 에이전트: `executing-plans`, `systematic-debugging`, `test-driven-development`, `verification-before-completion`, `systems-thinking`을 적용한다. 다른 에이전트를 자동 생성하지 않는다.

**목표:** 새 MM과 Value 구현이 명세대로 실제 거래하는지 확인하고, 구현 오류와 경제 모델의 한계를 구분해서 보고한다.

**구조:** 순수 계산 단위 테스트, 실제 MySQL 주문·정산 통합 테스트, 실제 BotEngine·경기 입력을 사용하는 시나리오를 순서대로 검증한다. 매칭 규칙을 다시 만든 별도 toy simulator를 최종 근거로 쓰지 않는다.

**환경:** Java 25, Gradle, JUnit 5, 기존 MySQL Testcontainers. 외부 축구 API는 고정 fixture 또는 기존 replay 자료로 대체한다. 실제 주문 서비스·매칭·정산·지갑·회계는 통합 검증에서 대체하지 않는다.

## 0. 시작 조건과 작업 범위

- 저장소: `D:/BackendStudy/Project Files/FootballStock`
- 문서: `D:/BackendStudy/Markdown/Project/FootballStock`
- 반드시 읽을 공통 명세: `D:/BackendStudy/Project Files/FootballStock/docs/superpowers/plans/2026-09-24-footballstock-02-backend-instructions.md` 전체, 특히 §1~4.
- 문서 작업 명세: 같은 폴더의 `2026-09-24-footballstock-01-document-instructions.md`.
- 백엔드 작업이 끝난 실제 diff와 최종 문서를 읽고 시작한다. 이 대화의 과거 시뮬레이션 숫자를 정답으로 사용하지 않는다.
- 저장소 AGENTS와 `System Structure.md` §0·§7.3, 해당 봇 문서를 읽는다.
- 사용자 변경을 되돌리지 않는다. 테스트·fixture·검증 보고서가 주 작업 대상이다. 실패를 없애려고 제품의 임계값·수식·지정가 규칙을 바꾸지 않는다.
- 운영 DB·CSV 원본을 변경하지 않는다. CSV는 원래 실행 버전과 초기 보유가 다를 수 있으므로 관측 증거와 회귀 fixture의 차이를 기록한다.
- 백엔드 결함이 나오면 실패하는 최소 테스트와 원인을 남긴다. 테스트 기대값을 구현에 맞춰 완화하지 않는다.

## 1. 두 종류의 판정을 분리

### 1.1 반드시 통과해야 하는 구현 불변식

- 지정가보다 불리한 체결이 없음.
- 대기 주문 가격과 가격시간우선 준수.
- 현금·주식·예약금·회계 보존.
- MM 순판매량 N과 실제 체결 수량 일치.
- 국고 이관은 N을 바꾸지 않음.
- MM 호가 유지·보충 시점 준수.
- Value 시작 조건·예산·부분 매도 목표·회차 유지 준수.
- FT·정정·재시작 중복 처리 없음.

### 1.2 결과를 관측해야 하는 경제적 질문

- 뉴스 없는 작은 매수로 얼마나 증폭되는가.
- 가격이 움직이지 않을 때도 양쪽에 거래 가능한 호가가 남는가.
- 충분한 실적 개선을 가격이 반영할 수 있는가.
- 실적 악화·투매 때 실제 매도와 매수 회수가 일어나는가.
- 같은 실력이 반복돼도 초기 c 보정·p 갱신·패닉 반응 때문에 추정과 가격이 한쪽으로 이동하는가.
- 주식·현금이 어느 주체에게 집중되고 어느 시점에 상대 수요가 사라지는가.

불변식 테스트 통과를 경제적 성공으로 바꾸지 않는다. 경제적 질문은 관측 결과와 판단 근거를 보고하며, 근거 없는 고점·저점 상한을 테스트에 하드코딩하지 않는다.

## 2. 기존 테스트 구조와 새 파일 위치

다음을 먼저 읽고 fixture/Clock/컨테이너/청소 방식을 재사용한다.

- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/market/integration/OrderFlowIntegrationTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/feed/integration/ReplayMarketFlowIntegrationTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/engine/BotEngineTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MarketMakerStrategyTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/ValueInvestorStrategyTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/economy/service/TransactionReplayVerifierTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/TestcontainersConfiguration.java`

새 테스트가 필요하면 다음 위치를 사용한다. 백엔드 담당자가 이미 같은 테스트를 만들었다면 중복하지 않고 보완한다.

- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MarketMakerLadderCalculatorTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/ValueForecastCalculatorTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/service/ValueTradingCycleTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/market/integration/MarketMakerLadderFlowIntegrationTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/integration/ValueTradingCycleFlowIntegrationTest.java`
- `D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/integration/BotMarketScenarioIntegrationTest.java`

메서드·생성자 이름은 실제 구현의 공개 경계를 사용한다. 문서와 구현 사이에서 이름만 다른 경우에는 이름을 맞추되, 행동 기대값을 바꾸지 않는다.

## 3. 모든 통합 시나리오에 붙일 공통 검증

각 체결마다 다음을 검증한다. 마지막 가격만 확인하는 테스트로 대체하지 않는다.

```text
sellOrder.limitPrice <= trade.price <= buyOrder.limitPrice
trade.quantity > 0
trade.quantity <= 체결 전 양쪽 잔량
trade.price == 해당 체결에서 대기하던 주문 가격

모든 지갑의 사용 가능 잔액과 예약 잔액 >= 0
모든 보유의 사용 가능 수량과 예약 수량 >= 0
국고 + 모든 실제 보유 주식 == 총발행량
예약 수량을 보유에 이중으로 더하지 않음 (실제 엔티티 의미 확인)

N == 초기 N + MM 시장 매도 수량 합 - MM 시장 매수 수량 합
국고 이관으로 인한 N 변화 == 0
```

현금은 수수료·배당·초기 funding을 회계 항목으로 구분한다. 모두 합쳐져야 할 범위를 기존 `TransactionReplayVerifier`와 계정 모델로 정의한다. 초기 발행 포인트가 있는 게임에 현금 합계가 무조건 상수라는 잘못된 단언을 넣지 않는다.

추가 검증:

- MM 활성 주문 수량이 실제 예약 자산과 일치.
- Value의 실제 사용액+남은 예약액≤시작 예산.
- 취소·정정·재시작은 같은 거래를 두 번 사용량에 더하지 않음.
- 실패 트랜잭션은 거래·회계·N·회차·예약을 함께 원복.
- 실제 자산 부족과 내부 예외 때문에 호가가 빈 상태를 구분.

테스트 harness에 잘못된 trade 샘플(SELL limit=7,125, trade=6,624)을 직접 주면 공통 검증기가 실패하는지도 별도로 확인한다. 운영 매칭에 그 가짜 trade를 넣으라는 뜻이 아니다.

## 4. 계산 단위 테스트

### 4.1 MM 수식·경계

P₀=6,000, Q=30, H=36, Δ=60, G=72를 사용한다.

| 검증 | 기대값 |
|---|---|
| A(0), A(29), A(30) | 6,036 / 6,036 / 6,096 |
| A(-1), A(-30), A(-31) | 5,976 / 5,976 / 5,916 |
| N=0의 매수 첫 단계 | 5,904에 30주 |
| N=1의 매수 첫 단계 | 5,964에 1주, 다음 5,904 |
| N=36의 매도 첫 단계 | 6,096에 24주 |
| N=36의 매수 첫 두 단계 | 6,024에 6주, 5,964에 30주 |
| N=16의 매도 첫 단계 | 6,036에 14주 |
| N=-1의 매도 첫 단계 | 5,976에 1주 |

- [ ] 음수 나눗셈이 Java `/`로 구현되면 실패하는 경계 테스트.
- [ ] 가격 하한에서도 bid≥1, ask>bid, 보유·현금 한도 내 유한한 단계만 생성.
- [ ] 마지막 체결가만 바꾸고 N·P₀·프로필은 같게 두면 수식 가격이 변하지 않음. 접수 밴드에 따른 게시 가능 범위는 별도로 검사.
- [ ] 수수료 때문에 매수 가능 수량이 1주 줄어드는 경계.
- [ ] 아주 큰 P₀·수량에서 오버플로가 음수 호가로 이어지지 않음.

### 4.2 Value 수식·단위

계산 fixture는 실제 케인의 미확인 D를 흉내 내지 말고 아래처럼 명시적으로 둔다.

```text
p=800,000ppm (80%)
q=15,000unit (15pt)
D=2,000unit/점
alphaP=alphaQ=1,500bp
requiredYield=20bp
```

| 사건 | 기대값 |
|---|---|
| 초기 | μ=12,000unit, F=6,000pt |
| 확정 결장 한 번 | p=680,000, q=15,000, μ=10,200, F=5,100 |
| 출전, S=12.5점 | p=830,000, q=16,500, μ=13,695, F=6,847pt |
| 자료 없음 | p·q·관측 버전 모두 유지 |
| 같은 FT 재수신 | 한 번 반영한 결과와 동일 |

F=6,847은 pt 정수 내림 결과다. 실수 계산 6,847.5와 비교해 테스트를 임의 반올림하지 않는다.

- [ ] q 관측은 S×D이며 w를 곱하지 않음.
- [ ] 같은 p·q에서 경기 예측 μ×w와 실제 지급 S×D×w를 분리 검증.
- [ ] p₀=0 또는 자료 미비는 새 주문 보류. 첫 검증 출전으로 복구할 때 한 경기를 두 번 반영하지 않음.
- [ ] 불완전 응답·명단 누락·확정 결장을 구분.
- [ ] 과거 경기 정정 후 시간순 재계산 결과가 깨끗한 이력에서 처음부터 계산한 결과와 동일.
- [ ] 새 FT마다 갱신하며 배당 settledAt을 기다리지 않음. 같은 Clock 시점에 중복 갱신하지 않음.
- [ ] p·q의 α를 별도로 바꾸는 계산 경계.
- [ ] 초기 F=P₀ 관계는 정수 오차를 포함해 검사. 이를 독립 적정가 추정 성공으로 표시하지 않음.

## 5. 주문·회계 통합 테스트

### T01. 체결 가능한 MM 매도를 버리지 않음

- [ ] MM 호가가 없는 복구 fixture에 반대 BUY 6,000pt 8주를 먼저 준비한다. MM 스냅샷은 N=-30, 주식·현금 충분으로 명시한다. 이 테스트의 초기 N=-30을 실제 실행 중 새로 발생한 거래라고 세지 않는다.
- [ ] 새 MM을 정합화하면 가격표에 따른 SELL 5,976pt 30주가 공통 주문 경로로 제출되어야 한다.
- [ ] 8주가 대기 BUY 가격 6,000에 체결되고, 나머지 22주가 5,976에 남는지 확인한다. N은 -22다.
- [ ] 주문 전량 폐기·예약 누락·N 누락이 없어야 한다. post-only 제거만으로 고점이 낮아진다는 단언은 하지 않는다.

### T02. 최초 매수와 남은 호가 유지

- [ ] 신규 MM에서 유저 1주 BUY limit=6,036을 실제 OrderService로 제출.
- [ ] 이후 5개 계좌가 각각 7주 BUY limit=6,217을 제출. 이는 지정된 주문 시나리오이며 모멘텀 판단 자체는 별도 테스트.
- [ ] 총 30주@6,036 + 6주@6,096, N=36을 확인.
- [ ] 6,096의 나머지 24주가 남고 다음 틱에도 가격과 가능한 기존 시간 우선권이 유지됨.
- [ ] 6,217을 체결가로 억지 적용하지 않음.

### T03. 되사기와 낮은 매도 복원

- [ ] T02 상태에서 주식을 실제 보유한 계좌가 SELL 20주, limit=5,900을 제출.
- [ ] 6주@6,024 + 14주@5,964, N=16.
- [ ] 다음 매도 6,036에 14주가 복원되고, 자산·예약·회계 일치.
- [ ] 테스트 계좌의 초기 주식을 국고와 별개로 생성해 총발행량을 늘리지 않음.

### T04. 500주 주문과 깊이

- [ ] 외부 매물 없이 충분한 자산이 있는 초기 MM에서 BUY 500주, limit=7,000.
- [ ] 사전 게시된 일반 호가가 500주를 처리하고 마지막 20주는 6,996에 체결되어야 함.
- [ ] 총 체결 대금은 수수료 전 3,253,200pt. 테스트의 기대값은 생산 계산기를 호출해 만들지 말고 이 독립 산술값과 대조.
- [ ] 다음 틱을 기다리며 380주가 7,000에 남았다가 뒤늦게 MM에 체결되는 예전 4칸 경로가 아님.
- [ ] 자원이 실제로 부족한 별도 fixture에서는 미체결 잔량을 허용하고 정확한 소진 reason을 확인.

### T05. 패닉 지정가 보존

- [ ] 기준가 7,500, dumpRate=5%에서 생성한 패닉 주문 limit=7,125를 저장.
- [ ] MM BUY를 7,404/7,344/7,284/7,224/7,164/7,104에 각각 30주 준비한다. N=750인 가격표와 일치하며, 7,104 이하에는 이 주문이 체결되지 않음.
- [ ] 7,125 이상 호가만 150주라면 최대 그 150주만 체결되고 나머지는 대기.
- [ ] 매 체결 후 최근가×0.95로 동일 주문 가격을 고치는 모형이 실패하도록 검증.
- [ ] 다음 틱의 새 주문은 새로운 판단·새 주문 ID로 구분. 동일 주문의 제한을 바꾸지 않음.

### T06. N 음수와 과거 재고 한도

- [ ] N=0에서 MM이 시장 주식 1주를 매수하면 N=-1이고 다음 양쪽 호가를 생성.
- [ ] MM 총 보유가 3,000주를 넘는 상태에서도 현금·총발행량 조건을 충족하면 새 매수가 가능.
- [ ] 실제 자산 소진에서는 주문 수량을 초과하지 않고 reason을 남김.
- [ ] 순판매 0에서 멈추는 조건이 숨어 있지 않음.

### T07. 국고 이관

- [ ] 현재 게시 계획에 필요한 MM 주식이 부족하지만 국고 잔량은 충분한 상태를 준비.
- [ ] 부족분만 정식 이관, 총발행량 보존, N 불변, 매도 예약 수량 정확.
- [ ] 같은 명령 재시도·복구가 동일 부족분을 두 번 이관하지 않음.
- [ ] MM·국고 매도 잔량도 0이면 `NO_SELL_INVENTORY`로 공급 소진을 표시. 추가 발행·현금 리필 없음.

### T08. 트랜잭션·동시성·복구

- [ ] 같은 종목의 두 BUY를 동시에 제출해 선수 락 직렬화와 주식 중복 판매 방지 확인.
- [ ] 체결 정산 뒤 MM 정합화 단계에 실패를 주입해 외부 주문·trade·자산·N·회차가 함께 롤백되는지 확인.
- [ ] 재시작 후 MM 주문·N·예약을 복원하고 중복 주문을 내지 않음.
- [ ] 다른 종목의 상태를 잘못 잠그거나 수정하지 않음.
- [ ] 정합화가 자기 자신을 재귀 호출하지 않음. 실제 진행 없는 반복을 조용한 성공으로 끝내지 않음.
- [ ] OFF에서 주문 해제·새 주문 금지, 재활성화에서 상태 보존. LOW에서 새 MM 호가를 참여율 때문에 지우지 않음.
- [ ] TTL 청소가 새 MM의 지속 호가를 전부 지우지 않음.

## 6. Value 주문·회차 테스트

### T09. 실제 매수호가가 있어야 매도 시작

F=6,000 고정 fixture에서 다음을 각각 새 회차로 확인한다.

| 조건 | 기대 행동 |
|---|---|
| 최근 체결가 7,800, 실제 bestBid 7,499 | 매도 회차 시작 없음 |
| 실제 bestBid 7,500 | 부분 매도 회차 시작 |
| 실제 bestBid 8,999 | 부분 매도 |
| 실제 bestBid 9,000 | 전량 매도 우선 |
| bestBid 없음 | 매도 회차 시작 없음 |
| 본인 주문만 7,500 | 본인 호가를 신호로 사용하지 않음 |
| 실제 bestAsk 5,400 | 매수 시작 |
| 실제 bestAsk 5,401 | 매수 시작 없음 |

- [ ] 7,500의 Value 매도 401주를 테스트 초기 fixture에서 미리 주문해 놓지 않는다. 실제 전략과 호가 조건을 통과시킨다.
- [ ] 1주짜리 실제 최우선 호가도 현재 명세에서는 회차를 시작할 수 있다. 이것의 경제적 영향을 별도 시나리오로 보고한다. MM이 뒤에 있다는 이유로 테스트를 생략하지 않는다.
- [ ] 각 시작 조건 fixture는 해당 호가가 존재할 수 있는 현재가·가격 밴드를 준비한다. 신호 조건 미충족과 일반 접수 밴드 거절을 혼동하지 않는다.
- [ ] BUY limit=min(평가상한,U), SELL limit=max(평가하한,L,1)을 검증한다. 유저의 기존 주문 가격은 바뀌지 않아야 한다.
- [ ] F=0에서 BUY 없음, 양수 bestBid가 있으면 전량 SELL 판단. 주문가 0 또는 음수를 만들지 않음.
- [ ] MM 가까운 곡선 가격이 접수 밴드 밖인 fixture에서는 먼 칸으로 건너뛰지 않고 PRICE_BAND_BLOCKED를 보고. 이 상태를 유동성 유지 성공으로 집계하지 않음.

### T10. 예산·부분 체결·재시도

- [ ] 현금 100,000pt인 계좌의 시작 BUY 예산은 10,000pt. 수수료까지 합쳐 이 한도를 넘지 않음.
- [ ] 더 싼 maker 가격으로 체결되어 반환된 예약금은 실제 남은 예산에 반영.
- [ ] 같은 조건으로 10틱 실행하거나 주문 취소·재시작을 반복해도 새 10% 예산이 생기지 않음.
- [ ] 보유 102주의 부분 매도 목표는 25주. 10주 체결 뒤 다음 판단의 남은 목표는 15주이며 92주의 25%를 새로 계산하지 않음.
- [ ] 보유 1주는 부분 매도 목표 1주, 보유 0은 주문 없음. 매수 예산이 1주 가격보다 작으면 매수 0주.
- [ ] 전량 매도 전환 시 기존 부분 매도 예약과 중복되지 않음.
- [ ] 주문 거절은 체결 사용량을 증가시키지 않음.

### T11. 회차 재개·전망 변경

- [ ] BUY 예산 소진 뒤 F 이상 복귀 → 0.90F 이하 재진입에서만 같은 전망의 새 BUY 회차.
- [ ] 부분 SELL 종료 뒤 bid≤F 복귀 → bid≥1.25F 재진입에서 새 목표.
- [ ] 호가 없음은 복귀로 세지 않음.
- [ ] 새로운 서로 다른 FT 경기에서는 기존 회차 정리 후 새 판단 가능.
- [ ] 동일 FT 중복·정정은 새 예산·새 25% 보상을 만들지 않음.
- [ ] 하향 경기에서 BUY 잠금, 다음 서로 다른 경기에서 추가 하향 없으면 해제.
- [ ] 같은 경기 정정만으로 잠금 해제되지 않음.
- [ ] 새 F에 따른 재가격화는 사용자 주문을 건드리지 않고 Value 본인 주문만 정상 취소·재제출.

## 7. 실제 봇을 연결한 경제 시나리오

### 7.1 실행 방법

- 초기 자산은 실제 신규 상장/프로비저닝 경로를 사용한다. 해리 케인 문서에 없는 실제 D를 임의로 확정하지 않는다.
- 실제 모멘텀·패닉·Value·MM과 BotEngine을 사용한다. 외부 입력과 Clock만 통제한다.
- 가격 이력은 실제 틱을 통해 채운다. 준비된 이력과 부족한 이력 두 경우를 나눈다.
- Clock을 명시적으로 진행한다. Thread.sleep이나 실제 몇 분 대기로 결과를 맞추지 않는다.
- 각 실행의 프로필·코드 버전·초기 자산·입력 순서·종료 조건을 저장한다.
- 비교 실행은 각각 깨끗한 동일 초기 상태에서 시작한다. 실행 사이에 파라미터를 바꾸고 같은 시장 이력을 이어 쓰지 않는다.

비교 조합:

1. 기존 MM + 기존 Value (기존 동작의 관측).
2. 새 MM + 기존 Value (MM 변경 효과 분리).
3. 새 MM + 새 Value (통합 후보).

post-only만 끈 비교가 필요하면 테스트 설정으로 분리하고 새 MM이 구현된 것으로 부르지 않는다.

### 7.2 필수 시나리오 묶음

| ID | 입력 | 관측할 내용 |
|---|---|---|
| S01 | 뉴스 없음, 유저 1주 매수 | 모멘텀 신호·누적 매수·MM 순판매·고점·정체 원인 |
| S02 | 뉴스 없음, 유저 30/31/500주 | 최초 칸 경계와 대량 주문의 차이 |
| S03 | 외부 입력 없이 충분한 틱 진행 | 호가가 남는 정체와 호가 소실 구분 |
| S04 | 충분한 실제 실적 개선 | F 상승·Value 매수·가격 반영, 상장가 상한 없음 |
| S05 | 기준에 맞는 성적 반복 | p 변동·c 초기 차이·패닉 평점 매수의 누적 영향 |
| S06 | 악재 후 패닉, 이후 모멘텀 | 실제 매도 지정가·미체결 잔량·MM 회수·Value 개입 |
| S07 | 결장 1회/연속 결장/복귀 | 성향별 F·매수 잠금·회차·판매량 |
| S08 | Value 부분 매도 물량 전부 소비 | 추가 상승 가능 여부와 이후 공급 |
| S09 | MM 현금 또는 국고 소진 | 누가 어떤 자산이 없어 멈췄는지 |
| S10 | 큰 과거 BUY 대기 후 MM 보충 | maker 가격 영향, 현재 가격 밴드와의 관계 |
| S11 | 1주짜리 최우선 호가 | Value 시작·부분 체결·대기 주문의 영향 |
| S12 | FT 자료 지연/정정/재시작 | 전망·회차 중복 및 복구 |
| S13 | 배당 지급을 포함한 여러 경기 | 포인트 증가·주식 집중·장기 주문 규모 |

평점 이벤트의 첫 관측·watermark·반응 지연·지터를 생략하지 않는다. 10개 패닉이 같은 틱에 같은 기준가로 반응한다는 가정은 실제 설정과 대조한다.

### 7.3 순서·파라미터 민감도

- 봇 처리 시작 순서를 기존 회전 방식으로 비교한다. 테스트 훅이 필요하면 테스트에서만 시작 오프셋을 주입한다.
- 기본은 0, 5, 17, 40 오프셋. 결과 차이가 크면 나머지 시작 순서로 확대한다.
- Δ는 P₀ 대비 25/50/100/150bp, Q는 15/30/60을 각각 한 변수씩 바꿔 비교한다. 다른 변수는 BASELINE_V1 유지.
- 기본 파라미터 결과와 민감도 결과를 섞어 하나의 예상 고점으로 보고하지 않는다.
- 모멘텀 임계값·패닉 매매 비중은 이 비교에서 유지한다.
- p·q α 민감도는 시장 구조 비교와 분리한다. p 변경 효과를 q 변경 효과로 설명하지 않는다.

### 7.4 수집할 지표

매 틱과 외부 입력 직후에 다음을 수집한다.

- 최근 체결가, 최우선 매수/매도, 각 단계 실제 수량.
- 봇 유형별 주문·거절·체결 방향과 수량, 거래량과 가격 이동.
- MM N·보유/예약·국고·현금/예약금, 보충 횟수·이유.
- Value p·q·μ·F, 회차 목표·사용·예약, 매수 잠금.
- 모멘텀의 비교 가격·변화율·임계값과 주문 수량.
- 패닉이 처리한 이벤트·평점 단계와 고정 지정가.
- 호가가 빈 기간과 원인. 자원이 남았는데 보충을 기다린 공백은 따로 집계.
- 재고·현금 소진, 정수 수량 0, 가격 불일치, 신호 소멸을 서로 다른 정체 원인으로 집계.

## 8. 실행 명령과 결과 처리

PowerShell에서 저장소 루트를 작업 디렉터리로 사용한다.

```powershell
.\gradlew.bat test --tests '*MarketMakerLadderCalculatorTest' --tests '*ValueForecastCalculatorTest' --tests '*ValueTradingCycleTest'
.\gradlew.bat test --tests '*MarketMakerLadderFlowIntegrationTest' --tests '*ValueTradingCycleFlowIntegrationTest'
.\gradlew.bat test --tests '*BotMarketScenarioIntegrationTest'
.\gradlew.bat test --tests '*OrderFlowIntegrationTest' --tests '*OrderServiceTest' --tests '*MatchingEngineTest' --tests '*BotEngineTest' --tests '*BotProvisioningServiceTest' --tests '*TransactionReplayVerifierTest' --tests '*ReplayMarketFlowIntegrationTest'
```

- 먼저 좁은 계산 테스트, 다음 실제 DB 경로, 다음 시나리오와 영향받은 기존 회귀를 실행한다.
- 실제 테스트 이름이 기존 책임에 맞춰 통합되어 있으면 실행한 정확한 이름과 이유를 기록한다. 필터가 아무 테스트도 선택하지 않은 것을 통과로 기록하지 않는다.
- Java/Docker/의존성/외부 연결 때문에 실행하지 못했으면 해당 층은 미실행이다. mock 결과로 MySQL 통합 검증을 대체했다고 적지 않는다.
- 실패가 있으면 최초 실패를 재현 가능한 작은 입력으로 줄이고 수정 담당자가 재실행할 명령을 제공한다.
- 같은 코드·입력에서 이미 통과한 테스트를 이유 없이 반복 실행하지 않는다.

## 9. 보고서

실제 결과 보고서는 `D:/BackendStudy/Project Files/FootballStock/docs/mm-value-validation-report.md`에 작성한다. 이미 파일이 있으면 기존 근거를 보존하고 이번 실행을 구분한다.

보고 순서:

1. 구현 불변식: 통과/실패/미실행과 가장 중요한 근거.
2. 원래 두 문제: 체결 가능한 매도 폐기, 기계적 상승 증폭이 각각 어떻게 바뀌었는지.
3. Value 전망: 초기 종속·결장 민감도·c/w 가정의 관측 결과.
4. 상승→매도→정체/하락→회수 흐름을 대표 시나리오 하나로 설명.
5. 남은 실패의 입력·주문·체결·상태와 재현 명령.
6. 시장 목적 충족 판정. 근거가 부족하면 '판단 보류'로 적고 구현 테스트 통과와 구분.

금지:

- 틀린 toy model의 7,500/6,624/5,400/5,964를 기대 결과로 사용.
- 시세만 낮아졌다는 이유로 성공 판정.
- 매도 주문이 존재한다는 이유만으로 실제 체결과 자산 회수를 생략.
- 실적이 좋아도 6,000으로 돌아와야 한다는 테스트.
- 모든 양방향 호가를 무한 자산으로 유지.
- q에서 w를 제외/포함했다는 이유만으로 난이도 효과가 제거됐다고 판정.
- 모멘텀·패닉을 가짜 주문 목록으로 바꾸고 실제 봇 통합 테스트라고 보고.
