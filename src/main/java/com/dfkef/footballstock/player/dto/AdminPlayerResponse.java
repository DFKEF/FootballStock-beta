package com.dfkef.footballstock.player.dto;

import com.dfkef.footballstock.player.domain.ListingCheckStatus;
import com.dfkef.footballstock.player.domain.ListingStatReviewReason;
import com.dfkef.footballstock.player.domain.ListingStatReviewResolution;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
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

    /**
     * 현재 명단까지 검증한 소속 후보와 자동 선택 결과. 공급자가 만들고 관리자 후보 API가 반환한다.
     * @param externalPlayerId 외부 선수 ID
     * @param selectedTeamId 자동 확정한 외부 팀 ID. 미확정이면 null
     * @param requiresSelection 자동 미확정으로 관리자 확인이 필요한지 여부
     * @param candidates 국가대표·미지원·현재 명단 미포함 팀을 제외한 후보
     * @param transfers 현재 판정에 조회한 이적 기록. Opta로 해결했거나 단일 후보이면 빈 목록
     */
    public record CurrentClubCandidates(
            long externalPlayerId,
            Long selectedTeamId,
            boolean requiresSelection,
            List<CurrentClubCandidate> candidates,
            List<TransferRecord> transfers
    ) {
        public CurrentClubCandidates {
            candidates = List.copyOf(candidates);
            transfers = List.copyOf(transfers);
        }
    }

    /**
     * 관리자에게 표시하는 검증된 팀 후보. 번호는 외부 ID, 포지션·사진은 해당 후보 선수 정보다.
     * @param externalTeamId 외부 팀 ID
     * @param teamName 팀명
     * @param position 후보 명단의 포지션. 없으면 null
     * @param photoUrl 후보 명단의 선수 사진. 없으면 null
     * @param supportedLeagueIds 이번 Opta 묶음에 포함된 현재 지원 정규리그 ID 목록
     */
    public record CurrentClubCandidate(
            long externalTeamId,
            String teamName,
            String position,
            String photoUrl,
            List<Long> supportedLeagueIds
    ) {
        public CurrentClubCandidate {
            supportedLeagueIds = List.copyOf(supportedLeagueIds);
        }
    }

    /**
     * 상장 전에 계산한 동결 예정값과 검사 결과.
     * <p>{@code ListingService.previewListing}이 계산하고
     * {@code AdminPlayerController.previewListing}이 저장 없이 반환한다.</p>
     *
     * @param es0BaselineMilli 상장 기대 점수 × 1,000. 계산 불가 시 {@code null}
     * @param dividendUnit 배당 단가 D(unit, 1pt = 1,000unit). 계산 불가 시 {@code null}
     * @param listingPricePt 상장가(pt)
     * @param totalShares 총 발행 주식 수(주)
     * @param valid 필수 검사와 두 시즌 계산이 모두 성공했는지 여부
     * @param checks 실제 수행한 검사와 선행 입력 실패로 건너뛴 검사
     * @param seasons 계산한 시즌별 근거. 보정 점수 합은 × 1,000, 경기 수·출전 수는 회
     * @param statsProvider 이번 검사에 사용한 선수 스탯 공급자 키
     * @param strengthSource 리그 강도 소스
     * @param strengthSourceAsOfDate 이번 계산에 선택한 강도 묶음 기준일. 묶음이 없으면 {@code null}
     * @param warnings 선수 성적·팀 일정에서 제외한 미분류 대회. 시즌·대회 순서이며 없으면 빈 목록
     * @param statReviews 원본 통계와 검토 결과. 없으면 빈 목록
     */
    public record ListingPreview(
            Long es0BaselineMilli,
            Long dividendUnit,
            long listingPricePt,
            long totalShares,
            boolean valid,
            List<Check> checks,
            List<SeasonAdjustedScoreSummary> seasons,
            String statsProvider,
            String strengthSource,
            LocalDate strengthSourceAsOfDate,
            List<ListingWarning> warnings,
            List<StatReview> statReviews
    ) {
        /** 검토 결과가 없으면 빈 목록으로 표현한다. */
        public ListingPreview {
            statReviews = statReviews == null ? List.of() : statReviews;
        }

        /** 기존 미리보기 생성 경로는 검토 결과를 빈 목록으로 둔다. */
        public ListingPreview(Long es0BaselineMilli, Long dividendUnit, long listingPricePt,
                              long totalShares, boolean valid, List<Check> checks,
                              List<SeasonAdjustedScoreSummary> seasons, String statsProvider,
                              String strengthSource, LocalDate strengthSourceAsOfDate,
                              List<ListingWarning> warnings) {
            this(es0BaselineMilli, dividendUnit, listingPricePt, totalShares, valid, checks,
                    seasons, statsProvider, strengthSource, strengthSourceAsOfDate, warnings, List.of());
        }
    }

    /** 상장 검사 한 항목. 실패한 선행 입력에 의존하면 SKIPPED다. */
    public record Check(String code, ListingCheckStatus status, String detail) {
    }

    /**
     * 일반·수동 상장이 계산과 저장을 마친 뒤 반환하는 결과.
     * @param playerId 생성된 선수의 내부 ID
     * @param warnings 실제 계산에서 제외한 미분류 대회. 없으면 빈 목록
     * @param statReviews 원본 통계와 검토 결과. 없으면 빈 목록
     */
    public record ListingResult(long playerId, List<ListingWarning> warnings, List<StatReview> statReviews) {
        /** 검토 결과가 없으면 빈 목록으로 표현한다. */
        public ListingResult {
            statReviews = statReviews == null ? List.of() : statReviews;
        }

        /** 기존 일반·수동 상장 생성 경로는 검토 결과를 빈 목록으로 둔다. */
        public ListingResult(long playerId, List<ListingWarning> warnings) {
            this(playerId, warnings, List.of());
        }
    }

    /**
     * 상장 통계의 원본 값과 처리 결과를 표현하는 미리보기·상장 응답 항목.
     * 관리자 응답은 원본 평점과 계산용 평점을 별도 필드로 전달한다.
     *
     * @param seasonYear 시즌 시작 연도
     * @param teamId 외부 팀 ID
     * @param leagueId 외부 대회 ID
     * @param teamName 표시용 팀명
     * @param leagueName 표시용 대회명
     * @param appearances 원본 출전 경기 수
     * @param lineups 원본 선발 경기 수
     * @param minutes 원본 출전 시간 합(분). 결측이면 {@code null}, 명시적 0분이면 0
     * @param avgRatingMilli 원본 평균 평점 × 1,000. 결측이면 {@code null}
     * @param reason 시간 또는 평점 결측 사유
     * @param resolution 자동 제외·검토 필요·관리자 선택의 처리 상태
     * @param effectiveRatingMilli 계산용 평균 평점 × 1,000. 계산용 값이 없으면 {@code null}
     */
    public record StatReview(
            int seasonYear,
            long teamId,
            long leagueId,
            String teamName,
            String leagueName,
            int appearances,
            int lineups,
            Integer minutes,
            Integer avgRatingMilli,
            ListingStatReviewReason reason,
            ListingStatReviewResolution resolution,
            Integer effectiveRatingMilli
    ) {
    }

    /**
     * 선수 성적·소속 구간 팀 일정에서 발견한 미분류 대회 경고.
     * {@code ListingService}가 시즌·대회당 한 번 만들고 미리보기·실제 상장 응답에 사용한다.
     * @param seasonYear 계산 대상 시즌 연도
     * @param competitionId 외부 대회 ID
     * @param message 관리자 표시 문구. 상태 판단에는 사용하지 않는다
     */
    public record ListingWarning(int seasonYear, long competitionId, String message) {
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
