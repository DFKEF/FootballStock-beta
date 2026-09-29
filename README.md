# FootballStock ⚽📈

축구 선수 몸값을 주식처럼 사고파는 가상 거래소 서비스입니다.
실제 돈은 일절 쓰지 않고, 가상 포인트로만 동작합니다.

골이 터지면 시스템이 주가를 올려주는 게임이 아닙니다 —
**시스템은 가격을 정하지 않습니다.** 경기 성과는 배당(현금흐름)으로만
반영되고, 가격은 유저와 규칙 기반 봇이 같은 주문 API로 낸 주문이
체결되면서 발견됩니다.

## 구현 전에 읽는 기준 문서

경기 수집·봇·FT·배당의 동작은 [System Structure의 운영 흐름](</D:/BackendStudy/Markdown/Project/FootballStock/System Structure.md#feed-operation>)에 정리되어 있습니다.
같은 문서 §7.3에서 구현 상태와 남은 작업을 확인할 수 있습니다.

## 왜 만들었나

CRUD를 넘어, 돈이 오가는 시스템의 정합성을 직접 증명해보기 위한
학습 프로젝트입니다. 거래소라는 도메인은 다음 문제를 피할 수 없게 만듭니다:

- 주문·체결·잔액·보유량의 **트랜잭션 정합성**
- 동시 주문과 **행 락 처리** (`SELECT ... FOR UPDATE`, 격리 수준 실험)
- **변경 불가능한 거래 거래 기록** (append-only 복식부기)
- WebSocket 실시간 시세

## 기술 스택

Java 25 · Spring Boot · MySQL 8.4 (InnoDB) · Flyway · Testcontainers · WebSocket
