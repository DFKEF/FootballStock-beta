package com.dfkef.footballstock.economy.dto;

import java.util.List;

/** 재생 검증 결과 + 통화량 지표 (§3.4 — 유통량·누적 발행·누적 소각). */
public record IntegrityReport(
        boolean consistent,
        List<String> mismatches,
        long circulatingSupplyUnit,
        long totalIssuedUnit,
        long totalBurnedUnit
) {
}
