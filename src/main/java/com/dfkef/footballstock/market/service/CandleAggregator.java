package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 봉 집계 잡 — {@code Trade}를 접어 {@code PriceCandle}을 만들고, 보관 정책을 집행한다.
 * <p>
 * 체결 경로와는 완전히 분리된 배치다. 체결마다 봉을 갱신하면 1분짜리 봉 행이
 * hot row가 되어, 종목별로 직렬화된 체결 경로에 락을 하나 더 얹게 된다.
 */
@Service
@RequiredArgsConstructor
public class CandleAggregator {

    private final TradeRepository tradeRepository;
    private final PriceCandleRepository priceCandleRepository;
    private final Clock clock;

    /**
     * 매분 실행 — 최근 닫힌 구간들을 다시 집계해 UPSERT한다.
     * <p>
     * 구현이 지켜야 할 불변식 (TODO 차트 단계):
     * <ol>
     *   <li>INSERT가 아니라 <b>UPSERT</b> — 락 대기로 {@code executedAt}은 구간 안인데
     *       커밋은 구간 밖인 체결이 있다. 한 번 집계한 구간을 다시 안 보면 그 봉은
     *       영원히 틀린 채 남는다</li>
     *   <li>매 실행 <b>최근 N개 구간을 재집계</b> — 늦은 체결은 다음 실행에서 접히고,
     *       봉은 "몇 분 안에 맞아지는" 캐시가 된다</li>
     *   <li>체결 0건 구간은 행을 만들지 않는다(sparse) — 상장 직후 가짜 봉 금지.
     *       직전 종가 잇기와 상장가 기준선은 조회 계층의 일</li>
     *   <li>상위 봉(15분봉~주봉)은 틱이 아니라 하위 봉에서 롤업한다 —
     *       틱 재스캔은 1분봉을 만들 때 한 번뿐</li>
     *   <li>구간 배정 기준은 {@code executedAt}, 경계는 전부 UTC 고정
     *       (일봉 = UTC 자정, 주봉 = ISO 월요일 UTC 자정)</li>
     * </ol>
     */
    public void aggregateRecentBuckets() {
        throw new UnsupportedOperationException("TODO chart stage");
    }

    /**
     * 매일 UTC 자정 실행 — 보관 정책 집행.
     * <p>
     * 1분봉은 전일(UTC) 이전, 15분봉은 7일 이전을 지운다. 1시간봉부터는 영구 보관.
     * 지워도 정본 {@code Trade}에서 재생성 가능하므로 데이터 손실이 아니라
     * "과거를 어느 굵기로 보여줄 것인가"라는 기능 범위 결정이다 (DOMAIN-MODEL-MAP §2 D).
     */
    public void purgeExpiredCandles() {
        throw new UnsupportedOperationException("TODO chart stage");
    }
}
