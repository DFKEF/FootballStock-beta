package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.dto.HoldingQueryResponse;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인 회원의 보유 종목과 종목별 평가 결과를 조회 응답으로 조립한다.
 * <p>
 * <b>호출하는 곳</b> — {@code HoldingController}. 평단·평가금액·손익은 저장하지 않고 조회할 때마다 계산한다.
 */
@Service
@RequiredArgsConstructor
public class HoldingQueryService {

    private final HoldingRepository holdingRepository;
    private final TradeRepository tradeRepository;
    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;
    private final AccountTransactionRepository accountTransactionRepository;
    private final FixtureRepository fixtureRepository;
    private final Clock clock;

    /**
     * 회원 한 명의 보유 종목과 종목별 평가 결과를 조회한다.
     * <p>
     * 구현 순서:
     * <ol>
     *   <li>{@link HoldingRepository}에서 회원의 보유 수량·예약 수량·누적 원가를 조회한다.</li>
     *   <li>보유 목록의 선수 ID를 모아 선수 이름·상장가와 최근 체결가, 소속 팀 로고를 일괄 조회한다.</li>
     *   <li>최근 체결가가 있으면 시장가로 사용하고, 없으면 상장가를 사용한다.</li>
     *   <li>회원이 실제 지급받은 선수별 누적 배당을 일괄 조회한다.</li>
     *   <li>전체 보유 수량({@code quantity + lockedQuantity})을 기준으로 평단가·평가금액·
     *       평가손익과 총수익을 계산해 {@link HoldingQueryResponse.Holding}으로 변환한다.</li>
     * </ol>
     * 원가·평단가·평가금액·손익·누적 배당은 unit 단위이며, 가격은 pt 단위다.
     * <p>
     * <b>호출하는 곳</b> — {@link #getMyPortfolio}, {@link #getMyHolding}.
     *
     * @param memberId 조회할 회원 ID
     * @return 선수 정보와 평가 결과를 포함한 보유 종목 목록
     */
    @Transactional(readOnly = true)
    public List<HoldingQueryResponse.Holding> getMyHoldings(long memberId) {
        List<Holding> holdingList = holdingRepository.findByMemberId(memberId).stream()
                .filter(holding -> holding.getQuantity() + holding.getLockedQuantity() > 0)
                .toList();
        if (holdingList.isEmpty()) {
            return List.of();
        }

        List<Long> playerIdList = holdingList.stream()
                .map(Holding::getPlayerId)
                .distinct()
                .toList();
        Map<Long, Player> playerMap = playerRepository.findAllById(playerIdList).stream()
                .collect(Collectors.toMap(Player::getId, player -> player));

        // 실제 보유 선수의 소속 팀만 한 번에 읽는다. 팀·로고 결측은 null로 반환한다.
        List<Long> teamIdList = playerMap.values().stream()
                .map(Player::getExternalTeamId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        // 팀 ID가 하나도 없으면 DB를 부르지 않는다. 로고가 없는 팀은 Map에서 빠져 응답에 null로 나간다.
        Map<Long, String> teamLogoUrlMap = (teamIdList.isEmpty()
                        ? List.<Team>of()
                        : teamRepository.findAllById(teamIdList))
                .stream()
                .filter(team -> team.getLogoImgUrl() != null)
                .collect(Collectors.toMap(Team::getApiFootballTeamId, Team::getLogoImgUrl));

        Map<Long, Long> latestPricePtMap = new HashMap<>();
        tradeRepository.findLatestByPlayerIdIn(playerIdList)
                .forEach(trade -> latestPricePtMap.put(trade.getPlayerId(), trade.getPrice()));

        // 배당 지급 거래 기록에서 회원이 선수별로 실제 받은 금액을 합산한다.
        Map<Long, Long> cumulativeDividendUnitMap = accountTransactionRepository
                .findCumulativeDividendByMemberIdAndPlayerIdIn(memberId, playerIdList)
                .stream()
                .collect(Collectors.toMap(
                        AccountTransactionRepository.CumulativeDividend::getPlayerId,
                        AccountTransactionRepository.CumulativeDividend::getCumulativeDividendUnit));

        // Holding은 JPA 관리 엔티티이므로 현재 트랜잭션 스레드에서 응답으로 변환한다.
        return holdingList.stream()
                .map(holding -> toHoldingResponse(
                        holding,
                        playerMap,
                        teamLogoUrlMap,
                        latestPricePtMap,
                        cumulativeDividendUnitMap))
                .toList();
    }

    /**
     * 내 보유 종목과 전체 평가금액·평가손익 합계를 조회한다.
     *
     * @param memberId 조회할 회원 ID
     * @return 종목별 보유 정보와 전체 평가 합계
     */
    @Transactional(readOnly = true)
    public HoldingQueryResponse.Portfolio getMyPortfolio(long memberId) {
        List<HoldingQueryResponse.Holding> holdingList = getMyHoldings(memberId);

        // 종목별 평가 결과에서 화면 상단에 표시할 전체 합계를 계산한다.
        long totalMarketValueUnit = holdingList.parallelStream()
                .mapToLong(HoldingQueryResponse.Holding::marketValueUnit)
                .reduce(0L, Math::addExact);
        long totalUnrealizedPnlUnit = holdingList.parallelStream()
                .mapToLong(HoldingQueryResponse.Holding::unrealizedPnlUnit)
                .reduce(0L, Math::addExact);

        return new HoldingQueryResponse.Portfolio(
                holdingList,
                totalMarketValueUnit,
                totalUnrealizedPnlUnit);
    }

    /**
     * 내 보유 목록에서 선수 한 명의 상세 평가 결과를 조회한다.
     * 회원이 현재 한 주도 보유하지 않은 선수는 보유 상세로 노출하지 않는다.
     *
     * @param memberId 조회할 회원 ID
     * @param playerId 조회할 선수 ID
     * @return 해당 선수의 보유 상세
     */
    @Transactional(readOnly = true)
    public HoldingQueryResponse.Holding getMyHolding(long memberId, long playerId) {
        return getMyHoldings(memberId).stream()
                .filter(holding -> holding.playerId() == playerId)
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.HOLDING_NOT_FOUND));
    }

    /**
     * UTC 기준 오늘 경기가 있는 내 보유 선수를 경기 단위로 묶어 조회한다.
     * 같은 경기 명단에 보유 선수가 여러 명이어도 경기 카드는 한 번만 반환한다.
     *
     * @param memberId 조회할 회원 ID
     * @return 킥오프 시각 순 오늘 경기 목록
     */
    @Transactional(readOnly = true)
    public List<HoldingQueryResponse.TodayFixture> getTodayHoldingFixtures(long memberId) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        Instant from = today.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        // 보유 회원과 UTC 하루 범위를 DB에서 먼저 걸러 경기·선수 평탄 행을 읽는다.
        List<FixtureRepository.TodayHoldingFixtureRow> fixtureRowList =
                fixtureRepository.findTodayHoldingFixtureRows(memberId, from, to);
        Map<Long, List<FixtureRepository.TodayHoldingFixtureRow>> fixtureRowListMap =
                fixtureRowList.stream()
                        .collect(Collectors.groupingBy(
                                FixtureRepository.TodayHoldingFixtureRow::getFixtureId,
                                LinkedHashMap::new,
                                Collectors.toList()));

        // 경기별 평탄 행을 카드 하나와 그 안의 보유 선수 목록으로 변환한다.
        // Repository projection 프록시를 읽는 구간은 현재 트랜잭션 스레드에서 변환한다.
        return fixtureRowListMap.values().stream()
                .map(this::toTodayHoldingFixtureResponse)
                .toList();
    }

    /*
        PRIVATE
     */

    /**
     * 보유 행 하나를 평가 결과가 담긴 응답으로 계산해 바꾼다. 가격은 pt, 금액은 unit이다.
     * <p>
     * <b>호출하는 곳</b> — {@link #getMyHoldings}.
     */
    private HoldingQueryResponse.Holding toHoldingResponse(
            Holding holding,
            Map<Long, Player> playerMap,
            Map<Long, String> teamLogoUrlMap,
            Map<Long, Long> latestPricePtMap,
            Map<Long, Long> cumulativeDividendUnitMap
    ) {
        Player player = playerMap.get(holding.getPlayerId());
        if (player == null) {
            throw new IllegalStateException("player not found. playerId=" + holding.getPlayerId());
        }

        long ownedQuantity = Math.addExact(holding.getQuantity(), holding.getLockedQuantity());
        // 체결이 한 번도 없는 종목은 상장가를 현재가로 쓴다.
        long lastPricePt = latestPricePtMap.getOrDefault(
                holding.getPlayerId(), player.getListingPrice());
        long totalCostUnit = holding.getTotalCost();
        // 1주당 평균 원가(unit, 내림). ownedQuantity는 getMyHoldings의 필터로 0보다 크다.
        long averagePriceUnit = totalCostUnit / ownedQuantity;
        long marketValueUnit = Math.multiplyExact(Money.ptToUnit(lastPricePt), ownedQuantity);
        long unrealizedPnlUnit = Math.subtractExact(marketValueUnit, totalCostUnit);
        long cumulativeDividendUnit = cumulativeDividendUnitMap.getOrDefault(holding.getPlayerId(), 0L);
        long totalProfitUnit = Math.addExact(unrealizedPnlUnit, cumulativeDividendUnit);

        return new HoldingQueryResponse.Holding(
                holding.getPlayerId(),
                player.getName(),
                player.getTeam(),
                player.getPosition(),
                player.getPhotoUrl(),
                holding.getQuantity(),
                holding.getLockedQuantity(),
                lastPricePt,
                totalCostUnit,
                averagePriceUnit,
                marketValueUnit,
                unrealizedPnlUnit,
                cumulativeDividendUnit,
                totalProfitUnit,
                teamLogoUrlMap.get(player.getExternalTeamId())
        );
    }

    /** 같은 경기의 평탄 행들을 경기 카드 하나로 접는다. 경기 정보는 첫 행에서 읽는다. 호출: {@link #getTodayHoldingFixtures}. */
    private HoldingQueryResponse.TodayFixture toTodayHoldingFixtureResponse(
            List<FixtureRepository.TodayHoldingFixtureRow> fixtureRowList
    ) {
        FixtureRepository.TodayHoldingFixtureRow fixture = fixtureRowList.getFirst();
        List<HoldingQueryResponse.TodayFixture.Player> playerList = fixtureRowList.stream()
                .map(row -> new HoldingQueryResponse.TodayFixture.Player(
                        row.getPlayerId(),
                        row.getPlayerName(),
                        row.getQuantity(),
                        row.getLockedQuantity()))
                .toList();

        return new HoldingQueryResponse.TodayFixture(
                fixture.getFixtureId(),
                fixture.getCompetition(),
                fixture.getHomeTeam(),
                fixture.getAwayTeam(),
                fixture.getKickoffAt(),
                fixture.getFixtureStatus(),
                playerList);
    }
}
