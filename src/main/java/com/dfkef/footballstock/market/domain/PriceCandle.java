package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 시가·고가·저가·종가·거래량을 담은 봉 — {@link Trade}에서 파생되는
 * <b>재생성 가능한 캐시</b>.
 * <p>
 * 정본은 어디까지나 {@code Trade}다. 이 테이블은 차트 조회가 틱 전체를 훑지
 * 않도록 미리 접어둔 결과일 뿐이라, 전부 지워도 {@code Trade}에서 다시 만들 수
 * 있다 ({@code Wallet.balance}와 같은 계보). 선 차트는 {@code closePrice}만
 * 이어 그린 것이라 별도 테이블이 없다.
 * <ul>
 *   <li>체결 0건 구간은 행을 만들지 않는다(sparse) — 직전 종가 잇기는 조회 계층의 일</li>
 *   <li>진행 중인 현재 봉은 이 테이블에 없다 — 메모리 집계 + WebSocket이 담당</li>
 *   <li>시간 경계는 전부 UTC 고정 — 24시간 시장이라 폐장이 없으므로 일봉 경계를
 *       UTC 자정으로 직접 정했다 (서머타임·리전 무관)</li>
 * </ul>
 * 집계·보관 규칙은 {@link com.dfkef.footballstock.market.service.CandleAggregator} 참고.
 * <p>
 * <b>만드는 곳</b> — {@code CandleAggregator}(매분 UPSERT, 매일 보관 기간이 지난 짧은 봉 삭제).
 * <b>읽는 곳</b> — {@code ChartQueryService}(차트), {@code PlayerService}(가장 최근 확정 일봉 종가 = 전일 종가).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "price_candle",
        uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "candle_interval", "bucket_start"}))
public class PriceCandle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 대상 종목 */
    @Column(name = "player_id", nullable = false)
    private Long playerId;

    /** 봉 굵기. 컬럼명이 {@code candle_interval}인 이유: {@code INTERVAL}은 SQL 예약어 ({@code orders}와 같은 사정) */
    @Enumerated(EnumType.STRING)
    @Column(name = "candle_interval", nullable = false)
    private CandleInterval interval;

    /** 봉이 담당하는 구간의 시작(UTC) — 구간은 {@code [bucketStart, bucketStart + interval.length())} */
    @Column(name = "bucket_start", nullable = false)
    private Instant bucketStart;

    /** 시가 — 구간 첫 체결가(pt) */
    @Column(nullable = false)
    private long openPrice;

    /** 고가 — 구간 최고 체결가 */
    @Column(nullable = false)
    private long highPrice;

    /** 저가 — 구간 최저 체결가 */
    @Column(nullable = false)
    private long lowPrice;

    /** 종가 — 구간 마지막 체결가. 전일(UTC) 일봉의 이 값이 등락률 기준가가 된다 */
    @Column(nullable = false)
    private long closePrice;

    /** 구간 체결 주식 수 합 */
    @Column(nullable = false)
    private long volume;
}
