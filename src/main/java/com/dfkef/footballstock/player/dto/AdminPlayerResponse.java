package com.dfkef.footballstock.player.dto;

import java.time.LocalDate;
import java.util.List;

/** 관리자 선수 화면에서 사용하는 조회 응답. */
public final class AdminPlayerResponse {

    private AdminPlayerResponse() {
    }

    /** 대회 카탈로그와 최신 Opta 리그 강도 묶음의 저장 현황. */
    public record ImportStatus(
            long competitionCount,
            LocalDate latestStrengthAsOfDate,
            long latestStrengthCount
    ) {
    }

    /** 상장 전에 계산한 동결 값과 검사 결과. */
    public record ListingPreview(
            Long es0BaselineMilli,
            Long dividendUnit,
            long listingPricePt,
            long totalShares,
            boolean valid,
            List<Check> checks,
            List<SeasonAdjustedScoreSummary> seasons
    ) {
    }

    /** 상장 검사 한 항목. 실패한 선행 입력에 의존하면 SKIPPED다. */
    public record Check(String code, String status, String detail) {
    }

    /** 선수 조회 서비스가 제공하는 관리자 기본 정보. */
    public record PlayerInfo(
            PlayerResponse player,
            Long externalPlayerId,
            String botIntensity
    ) {
    }

    /** 관리자 종목 목록의 한 행. */
    public record Player(
            PlayerResponse player,
            Long externalPlayerId,
            String botIntensity,
            long todayVolume,
            long treasuryShares
    ) {
    }
}
