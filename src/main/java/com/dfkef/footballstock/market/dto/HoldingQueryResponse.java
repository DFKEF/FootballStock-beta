package com.dfkef.footballstock.market.dto;

import java.time.Instant;
import java.util.List;

/** 보유 종목 조회 API에서 사용하는 응답 계약을 한곳에 모은다. */
public final class HoldingQueryResponse {

    private HoldingQueryResponse() {
    }

    /**
     * 보유 종목 조회 응답. 원가·평단·평가금액·손익·누적 배당은 모두 내부 최소 단위인 unit이다.
     * 평단과 평가값은 저장하지 않고 {@code Holding.totalCost}와 최근 체결가로 조회 시 계산한다.
     *
     * @param playerId 선수 ID
     * @param playerName 선수 이름
     * @param team 현재 소속팀
     * @param position 포지션
     * @param photoUrl 선수 사진 주소
     * @param quantity 주문에 예약되지 않은 수량
     * @param lockedQuantity 매도 주문에 예약된 수량
     * @param lastPricePt 최근 체결가 또는 상장가(pt)
     * @param totalCostUnit 현재 보유 수량의 누적 원가(unit)
     * @param averagePriceUnit 1주당 평균 원가(unit)
     * @param marketValueUnit 현재 평가금액(unit)
     * @param unrealizedPnlUnit 미실현 평가손익(unit)
     * @param cumulativeDividendUnit 지급받은 누적 배당(unit)
     * @param totalProfitUnit 평가손익과 누적 배당의 합(unit)
     */
    public record Holding(
            long playerId,
            String playerName,
            String team,
            String position,
            String photoUrl,
            long quantity,
            long lockedQuantity,
            long lastPricePt,
            long totalCostUnit,
            long averagePriceUnit,
            long marketValueUnit,
            long unrealizedPnlUnit,
            long cumulativeDividendUnit,
            long totalProfitUnit
    ) {
    }

    /**
     * 내 보유 종목 목록과 전체 평가 합계.
     *
     * @param holdings 수량이 남아 있는 종목별 보유 정보
     * @param totalMarketValueUnit 전체 보유 평가금액(unit)
     * @param totalUnrealizedPnlUnit 전체 미실현 평가손익(unit)
     */
    public record Portfolio(
            List<Holding> holdings,
            long totalMarketValueUnit,
            long totalUnrealizedPnlUnit
    ) {
    }

    /**
     * 오늘 경기가 있는 보유 종목을 경기 단위로 묶은 응답.
     *
     * @param fixtureId 경기 ID
     * @param competition 대회 이름
     * @param homeTeam 홈팀 이름
     * @param awayTeam 원정팀 이름
     * @param kickoffAt 경기 시작 시각
     * @param status 경기 상태
     * @param players 이 경기 명단에 포함된 내 보유 선수
     */
    public record TodayFixture(
            long fixtureId,
            String competition,
            String homeTeam,
            String awayTeam,
            Instant kickoffAt,
            String status,
            List<Player> players
    ) {

        /**
         * 오늘 경기 카드에 표시할 내 보유 선수.
         *
         * @param playerId 선수 ID
         * @param playerName 선수 이름
         * @param quantity 주문에 예약되지 않은 수량
         * @param lockedQuantity 매도 주문에 예약된 수량
         */
        public record Player(
                long playerId,
                String playerName,
                long quantity,
                long lockedQuantity
        ) {
        }
    }
}
