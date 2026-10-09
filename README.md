<div align="center">

# FootballStock

**축구 선수를 주식처럼 사고파는 가상 거래소**

골은 주가를 올리지 않습니다. 배당을 만들 뿐입니다.<br>
가격은 사람과 봇이 같은 주문창에서 부딪히며 정해집니다.

<br>

![Java](https://img.shields.io/badge/Java_25-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot_4.1-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL_8.4-4479A1?style=for-the-badge&logo=mysql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-CC0200?style=for-the-badge&logo=flyway&logoColor=white)
<br>
![Spring Security](https://img.shields.io/badge/Spring_Security_+_JWT-6DB33F?style=for-the-badge&logo=springsecurity&logoColor=white)
![WebSocket](https://img.shields.io/badge/WebSocket_STOMP-010101?style=for-the-badge&logo=socketdotio&logoColor=white)
![Testcontainers](https://img.shields.io/badge/Testcontainers-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![GCP](https://img.shields.io/badge/Google_Cloud_Storage-4285F4?style=for-the-badge&logo=googlecloud&logoColor=white)

<br>

[어떤 서비스인가](#어떤-서비스인가) ·
[한 바퀴 흐름](#시장이-한-바퀴-도는-길) ·
[기술적으로 푼 문제](#기술적으로-푼-문제) ·
[구조](#구조)

</div>

<br>

## 어떤 서비스인가

실제 축구 선수가 종목으로 상장되고, 유저는 가상 포인트로 그 주식을 사고팝니다.
선수가 실제 경기에서 활약하면 보유자에게 **배당**이 나옵니다.

| | |
|:--:|---|
| **상장** | 관리자가 선수를 고르면 최근 두 시즌 기록으로 기대 활약을 계산해 상장가와 배당 단가를 고정합니다 |
| **배당** | 경기가 끝나면 골·도움·평점과 상대 팀 난이도로 점수를 내고, 그 시점 보유자에게 배당합니다 |
| **거래** | 지정가 주문만 받고 가격·시간 우선으로 체결합니다. 서버가 가격을 정하는 일은 없습니다 |
| **봇** | 종목마다 41개의 봇이 성향별로 사고팔며 시장을 움직입니다. 유저와 같은 주문 API를 씁니다 |
| **실시간** | 체결되면 WebSocket으로 분봉 차트가 바로 갱신됩니다 |

> 실제 돈은 쓰지 않습니다. 모든 금액은 게임 안의 포인트(pt)입니다.

<br>

## 시장이 한 바퀴 도는 길

```mermaid
flowchart LR
    subgraph FEED["경기 데이터"]
        API["API-Football"]
        MAN["관리자 수기 입력"]
        REP["리플레이 파일"]
    end

    subgraph MARKET["거래소"]
        ORD["주문 접수"]
        MAT["매칭 · 체결"]
        CHART["봉 차트"]
    end

    USER(("유저"))
    BOT(("봇 41개 / 종목"))

    FEED -->|"스탯 · 이벤트 · 평점"| FT["경기 종료 (FT)<br/>보유량 고정"]
    FT -->|"24시간 정정 유예"| DIV["배당 지급"]
    DIV --> WALLET["보유자 지갑"]

    USER --> ORD
    BOT --> ORD
    ORD --> MAT --> CHART
    CHART -.->|"WebSocket"| USER

    FEED -.->|"사건 · 평점"| BOT
    MAT -.->|"가격 변화"| BOT
    WALLET -.->|"늘어난 현금"| ORD
```

경기 결과는 **배당**으로만 시장에 들어오고, 그 배당을 보고 누가 더 비싸게 사려 하는지가 **가격**을 만듭니다.

<details>
<summary><b>배당은 어떻게 계산하나요?</b></summary>

<br>

```text
경기 점수  S = 출전(60분 이상 1점, 그 미만 0.5점) + 골 × 8 + 도움 × 5
             + (평점 − 6.5) × 2 − 퇴장 × 4

난이도     w = 경기 전 승무패 배당률에서 정한 값 (0.5 ~ 2.0, 강팀 상대일수록 큼)

주당 배당    = S × w × D       D = 상장가 × 0.2% ÷ 기대 점수
```

- 기대만큼 뛰면 포지션이나 몸값과 상관없이 경기당 상장가의 0.2%를 받습니다.
- 기대보다 잘하면 그만큼 더 받습니다. 기대 점수가 낮은 수비수는 점수 1점의 값이 커서, 같은 골이라도 상장가 대비 더 큰 배당이 됩니다.
- 득점자 정정 같은 사후 수정을 반영하려고, 경기 종료 24시간 뒤 최종 스탯을 다시 받아 지급합니다.

</details>

<details>
<summary><b>봇은 어떤 성향이 있나요?</b></summary>

<br>

| 전략 | 수 | 보는 것 | 행동 |
|---|:--:|---|---|
| 시장조성 | 1 | 누적 순판매량과 자기 자산 | 양쪽 호가를 항상 걸어 둔다 |
| 실적 | 16 | 경기 스탯으로 만든 배당 전망 | 싸면 사고, 비싸면 판다 |
| 모멘텀 | 14 | 봉 차트의 고점·저점 | 추세를 따라간다 |
| 공포 | 10 | 골·부상 같은 사건과 라이브 평점 | 악재에 던지고 호재에 산다 |

</details>

<br>

## 기술적으로 푼 문제

### 동시 주문이 몰려도 잔액이 틀어지지 않게

같은 종목의 주문은 선수 행 하나를 `SELECT ... FOR UPDATE`로 잠가 줄을 세웁니다.
검증 → 자산 예약 → 저장 → 매칭 → 정산이 **한 트랜잭션**이라, 체결 중간에 다른 주문이나 취소가 끼어들 틈이 없습니다.

### 돈 계산에 실수형을 쓰지 않는다

금액은 `1pt = 1,000 unit`인 `long` 정수로만 다룹니다. 비율은 bp, 점수는 ×1,000으로 저장합니다.
수수료는 올림, 배당은 내림으로 방향을 정해 두어 반올림 오차가 어느 쪽으로 새는지 항상 알 수 있습니다.

### 지우지 않는 거래 기록

현금과 주식의 모든 이동을 한 줄씩 쌓기만 하고, 한 거래 안에서 현금 합과 주식 합은 각각 0이 됩니다.
관리자 검증 API는 이 기록을 처음부터 다시 재생해 지금의 잔액·보유량과 정확히 맞는지 확인합니다.

### 배당 대상이 흔들리지 않게

경기가 끝나는 순간의 보유량을 따로 저장해 두고, 그 뒤에 사고팔아도 이번 배당 대상은 바뀌지 않습니다.
지급은 24시간 정정 유예 뒤 외부 데이터를 한 번 더 받아서 하고, 같은 선수에게 두 번 지급되는 것은 DB 유일 제약이 막습니다.

### 봇도 유저와 똑같이

봇 전용 체결 경로는 없습니다. 봇도 유저와 같은 주문 서비스로 들어가고 같은 검증을 받습니다.
모멘텀·공포형 봇은 판단과 근거를 먼저 DB에 커밋한 뒤 주문을 따로 접수하므로, 서버가 재시작돼도 같은 근거로 두 번 주문하지 않습니다.

### 외부 API가 멈춰도 서비스는 계속

API-Football의 일일 요청 한도가 소진되면 자정까지 외부 호출을 멈추고 관리자에게 알립니다.
같은 저장 경로를 쓰는 **관리자 수기 입력**과 **리플레이**가 있어서, API 없이도 경기를 처음부터 배당까지 돌릴 수 있습니다.

### 롤백된 체결은 화면에 보이지 않게

실시간 차트는 트랜잭션이 커밋된 체결만 받습니다. 중간에 실패해 되돌아간 체결이 화면의 봉에 남지 않습니다.

<br>

## 구조

```text
com.dfkef.footballstock
├── player    상장 · 기대 점수와 배당 단가 · 대회 분류와 리그 강도 · 현재 소속 판정
├── market    주문 · 매칭 · 체결 · 호가창 · 봉 차트 · 보유 · 리더보드 · 관심 종목
├── economy   경기 난이도 · 배당 정산 · 보류 · 취소
├── feed      API-Football · 수기 · 리플레이 수집 · 라이브 폴링 · 정산 스케줄
├── bot       봇 엔진 · 전략 네 가지 · 판단과 근거 저장 · 시장조성 가격표
├── user      회원 · 지갑 · 알림 · 프로필 이미지
└── global    보안과 JWT · 금액 계산 · 파일 저장소 · 공통 오류
```
