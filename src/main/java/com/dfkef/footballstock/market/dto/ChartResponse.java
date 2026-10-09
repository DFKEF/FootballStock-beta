package com.dfkef.footballstock.market.dto;

import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import java.util.List;

/**
 * 최초 차트 화면에 필요한 DB 확정 봉과 메모리 수정 가능 봉을 함께 반환한다.
 * 같은 구간이 양쪽에 있으면 {@code liveCandles}가 더 최신인 값이다.
 * <p>
 * <b>만드는 곳</b> — {@code ChartQueryService.getChart}. <b>쓰는 곳</b> — {@code GET /api/players/{id}/chart} 응답.
 *
 * @param closedCandles DB에 저장된 확정 봉
 * @param liveCandles 메모리에서 갱신 중인 현재 1분봉과 최근 수정 가능 1분봉
 */
public record ChartResponse(
        List<PriceCandleResponse> closedCandles,
        List<LiveCandleSnapshot> liveCandles
) {
    /** 선수 한 명의 상장가(초기)·확정 일봉·현재가를 오래된 순서로 정렬한 미니 그래프 점. */
    public record Sparkline(
            long playerId,
            List<Long> closePrices
    ) {
    }
}
