package com.dfkef.footballstock.economy.dto;

import java.util.List;
import java.util.Map;

/**
 * 거래 기록 재생 검사 결과와 통화량 지표 3가지.
 * <p>
 * <b>만드는 곳</b> — {@code TransactionReplayVerifier.verify}. <b>쓰는 곳</b> — {@code GET /api/admin/integrity}.
 * 회계가 맞는지({@code consistent})와 돈이 얼마나 늘었는지(발행·소각)는 다른 질문이라 따로 담는다(D24).
 *
 * @param consistent 모든 검사(묶음별 합 0, 선수별 주식 합 0, 음수 없음, 지갑·보유 대조)를 통과했는지
 * @param mismatches 걸린 항목 설명 목록(영어). 통과면 빈 목록
 * @param circulatingSupplyUnit 유통량 — 회원(USER) 계좌 현금 합(unit), 봇 포함
 * @param totalIssuedUnit 누적 발행 — 배당·보너스·유동성 풀에서 나간 돈(unit)
 * @param totalBurnedUnit 누적 소각 — 수수료로 FEE_SINK에 들어간 돈(unit)
 * @param mismatchCounts 각 불일치 분류별 발견 건수. 메시지 문자열과 독립적으로 집계한다
 * @param retiredBotFrozenCashUnit 은퇴한 봇 지갑의 예약 포함 현금 합(unit)
 */
public record IntegrityReport(
        boolean consistent,
        List<String> mismatches,
        long circulatingSupplyUnit,
        long totalIssuedUnit,
        long totalBurnedUnit,
        Map<IntegrityMismatchType, Long> mismatchCounts,
        long retiredBotFrozenCashUnit
) {
    public IntegrityReport {
        mismatches = List.copyOf(mismatches);
        mismatchCounts = Map.copyOf(mismatchCounts);
    }
}
