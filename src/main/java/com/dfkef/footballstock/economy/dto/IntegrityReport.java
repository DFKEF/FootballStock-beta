package com.dfkef.footballstock.economy.dto;

import java.util.List;

/**
 * 계좌 원장 재생 결과와 서버 통화량 지표를 함께 반환한다.
 *
 * @param consistent 저장된 잔액과 원장 재생 결과가 모두 일치하는지 여부
 * @param mismatches 불일치한 계정과 금액 설명
 * @param circulatingSupplyUnit 현재 유통 중인 통화량(unit)
 * @param totalIssuedUnit 서버가 누적 발행한 통화량(unit)
 * @param totalBurnedUnit 서버가 누적 소각한 통화량(unit)
 */
public record IntegrityReport(
        boolean consistent,
        List<String> mismatches,
        long circulatingSupplyUnit,
        long totalIssuedUnit,
        long totalBurnedUnit
) {
}
