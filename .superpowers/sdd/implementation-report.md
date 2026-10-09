# 봇 주문 유지·모멘텀 판단 변경 결과

## 구현 범위

- `BotStrategy.evaluate()`의 반환을 목적별 `bot.dto.BotDecisionData.Decision`으로 확장했다. 빈 신규 주문과 명시 취소를 구분하고 MM·Value 계산은 기존 동작을 유지했다.
- `MomentumStrategy.evaluate()`는 UTC 닫힌 실제 봉의 네 굴곡·모든 실제 체결·유지 경계를 사용한다. 같은 구조 중복 접수와 시간만으로 주문을 교체하는 경로를 제거했다.
- `PanicStrategy.evaluate()`는 경기별 기준선·워터마크·이벤트 공동 근거·관측을 반환한다. 평점 BUY<7.0/SELL>=6.5 잔량 취소를 신규 주문과 독립적으로 검사한다. 새 유효 반대 판단의 정리와 중립 평점의 이벤트 주문 보존을 구분했다.
- `OrderService.evaluateBotDecision()`은 선수 락 아래 최신 예약 제외 가용 자산으로 판단한다. `applyBotDecision()`이 명시 취소 성공 뒤 상태·관측·고정 PENDING을 함께 저장한다. `submitBotSignal()`은 별도 접수 트랜잭션에서 원래 근거·기존 연결을 먼저 확인하고 공통 코어를 통해 매칭 전에 주문을 연결한다. 패닉 확정 거절은 REJECTED로 끝내고 기술적 실패는 전파한다.
- `BotContextFactory.create()`는 DB 관측·경기 당시 팀·원래 근거와 실제 주문 상태를 복구한다. 같은 제공자의 서로 다른 추가시간 사건, 제공자 간 중복, 다단 정정 계보를 구분한다. 관측 메모리 확정은 판단 커밋 뒤다. 전체 Engine 틱만 대상 봇 관측을 확인해 FT 입력을 정리하며 단일 봇 접수 재검증은 정리하지 않는다.
- `BotEngine.tick()`은 모멘텀·패닉의 틱 선취소를 제거했다. LOW 비참여에도 기존 근거를 검사하고 은퇴 취소 실패를 봇 단위로 격리한다. 은퇴는 총보유량으로 판단한다.
- `BotOrderTtlSweeper.tick()`·`OrderService.cancelExpiredBotOrders()`는 활성 관리 주문을 나이로 취소하지 않는다. HIGH→LOW는 같은 관리 주문과 예약을 보존하며 OFF·은퇴는 잔량과 PENDING을 정상 종료한다.
- `BotProvisioningService.paramsFor()`와 최초 전환은 안정적인 5/5/4 horizon을 저장한다. 기존 horizon·계정·자산을 보존하고 전환 체크포인트 이후 미연결 옛 주문 정리를 반복하지 않는다.
- V1의 네 테이블·네 저장 모델/저장소와 `tools/sql/bot-order-management.sql`을 추가했다. 수동 추가 DDL은 V1의 네 CREATE TABLE과 공백 정규화 후 동일함을 확인했다. V2·새 전략 인터페이스·전략별 실행 서비스·범용 주문 프레임워크는 만들지 않았다.

## 자동 검증

- 최종 봇·주문·매칭·정산 집중 실행:290 tests,0 failures. JUnit/Mockito, Docker 미사용.
- 전체 비-Docker 단위 실행:662 tests,3 failures,1 skipped(658 passed). 아래 세 실패를 숨기거나 테스트 기대값을 현재 구현에 맞춰 바꾸지 않았다.
  - `DividendServiceTest.fullTimeReadsCurrentStatsWithoutPaying`: FT 스탯 조회를 기대하지만 호출되지 않음.
  - `LiveEventPollingSchedulerTest.excludesZeroMinuteZeroRatingFromBotRating`: 평점 0·0분 선수의 updateRating 호출 자체가 없기를 기대하지만 null 평점·팀 문맥 행이 공급됨.
  - `StoredFixture1557406FlowTest.processesStoredSnapshotsFromLiveRatingsThroughFinalCheck`: 기대 선수 집합에서 제외한 null 평점 행이 실제 입력 큐에 있음.
- 이 세 운영 경로는 이번에 변경하지 않았다. HEAD와 현재 라이브 폴링 모두 null 평점으로 팀 문맥을 공급하는 코드임을 대조했다. 별도 HEAD 빌드 실행은 하지 않았으므로 독립 baseline 실행 결과라고 주장하지 않는다.
- 실제 Factory→Panic→OrderService→OrderExecutor→MatchingEngine→TradeSettler 연결 테스트는 저장소만 mock이다.20주 중7주 체결,13주 잔량의10/60/300/7200초 보존,6.0→8.0→6.0에서 새 매도 없이13주만 취소·예약 반환·7주 보존을 확인했다.
- 두 봇 FT 관측 반례는 한 봇 접수 검증이 다른 봇의 미관측 입력을 삭제하는 RED를 먼저 확인한 뒤 수정·관련 회귀 GREEN을 확인했다.
- RED/GREEN 상세는 momentum-report.md·panic-report.md·progress.md에 기록했다. 최종 읽기 전용 검토의 Important 은퇴 취소 격리 항목은 RED→GREEN·재검토로 해소했다. final-review.md 참조.

## 문서·컨벤션

다섯 주요 문서는 기존 문체·구성을 유지해 동작·조건·예시를 동기화했다. 문서 스킬은 관련 블록의 제목·표·코드 흐름과 예약 자산/근거/관측 연결에 적용했다. 새 실행 결과·날짜·결정자·승인·대화 이력은 운영 문서의 동작 설명과 분리한다. docs-report.md 참조.

주문은 OrderService, 판단은 BotStrategy, 공유 record는 목적별 dto 묶음에 두고 필드 단위·생성/사용 경로 Javadoc을 기록했다. DB·ORM·선수 락·상태 변경은 순서와 트랜잭션에 의존하므로 병렬 실행하지 않았다. 기존 MM·Value 경제 계산과 기존 사용자 변경을 보존했다.

## 실제 실행·미검증

- Docker 생성/실행, 기존 DB DDL/Flyway repair, 초기화·재시드는 수행하지 않았다.
- 설정 localhost:3307 연결 거절, 실행 중인 localhost:3306 설정 계정 인증 거절을 확인했다. 사용자가 DB를 아직 준비하지 않았다고 설명한 상태다.
- 실제 DB 트랜잭션 롤백·락·중복 방지·ORM/FK 검증과 실제 관리자 화면 실행은 미실행이다. 저장소 mock 연결 테스트를 DB 검증으로 대체하지 않았다.
- 시장 적합성·신호 빈도·장기 주문/예약 자산 지표는 실제 실행 결과가 없으므로 평가 완료로 표시하지 않는다.
- 코드·문서 수정 및 집중 회귀 통과와 전체 검증 완료는 구분한다. 남은 전체 테스트 실패3건·실DB/실제화면 검증 때문에 전체 완료로 선언하지 않는다.
