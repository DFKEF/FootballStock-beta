package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 전 provider 공통 깔때기 — 경기 하나의 스탯 라인을 배당 입력({@code player_match_stat})으로 적재한다.
 * <p>
 * {@link EventIngestService}의 스탯판이다. 이벤트는 타임라인·봇 반응용이고,
 * 이 표가 배당 계산 {@code S}의 유일한 입력이다 (D45).
 * <p>
 * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler.pollFixture}(API FT), {@code FixtureSettlementService.finalCheckFixture}(정산 직전 최종본),
 * {@code ReplayProvider.tick}(재생 끝), {@code ManualMatchStatProvider.submitStats}(관리자 입력).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StatIngestService {

    /**
     * 평점 결측을 채우는 중립값 6.5 (× 1,000).
     * <p>
     * 짧은 교체 출전에서 평점이 비는 것은 정상이라 수집을 실패시키지 않는다.
     * {@code 0}으로 채우면 평점 기여가 {@code (0−6.5)×2 = −13}점이 되어 금지다.
     */
    private static final int NEUTRAL_RATING_MILLI = 6_500;

    private final PlayerMatchStatRepository playerMatchStatRepository;
    private final PlayerRepository playerRepository;
    private final FixtureRosterService fixtureRosterService;
    private final FixtureRepository fixtureRepository;
    private final DividendService dividendService;

    /**
     * 경기 하나의 최종 스탯 라인을 배당 계산용 행으로 저장한다.
     * <p>
     * API-Football은 FT 폴링 응답을 처리할 때, Replay는 재생 종료 때, Manual은 관리자가
     * 스탯을 제출할 때 호출한다. {@code (fixtureId, playerId)}가 복합 키이므로 같은 경기를
     * 다시 제출하면 기존 행을 갱신한다.
     * <p>
     * 정정 유예가 끝나면 {@code FixtureSettlementService.finalCheck}가 API-Football 경기의
     * 스탯을 한 번 더 받아 이 메서드로 FT 때 행을 덮는다. 배당 정산은 그 최종본을 읽는다.
     * 관리자가 홈·원정을 확정한 명단 선수는 provider 값 대신 명단의 방향을 사용한다.
     * 따라서 FT 저장과 유예 이후 최종 재수집 모두 같은 홈·원정으로 기존 행을 덮는다.
     * 명단에 없는 선수의 API 스탯은 provider 방향을 유지해 그대로 저장한다.
     * <p>
     * 빈 목록은 경기 전체 자료 실패이며, 명단 전원을 결장으로 바꾸지 않고 예외로 중단한다.
     * 입력 검증 뒤 경기 잠금을 먼저 얻는다. 스탯 저장과 지급 전 가계산 갱신은 같은 트랜잭션이며,
     * 완료·취소 배당 결과와 FT 수량은 변경하지 않는다.
     *
     * @param fixtureId    내부 경기 ID — 이미 등록된 경기라 호출부가 알고 넘긴다
     * @param statLineList provider가 정규화해 넘긴 그 경기의 선수 전원 스탯 라인
     */
    @Transactional
    public void ingest(long fixtureId, List<StatLine> statLineList) {

        // 경기 전체 스탯이 없으면 결장 자료로 바꾸지 않고 이번 저장을 실패시킨다.
        if (statLineList == null || statLineList.isEmpty()) {
            throw new IllegalStateException(
                    "Final player stats are missing. fixtureId=" + fixtureId);
        }

        // 네 입력 경로 모두 스탯·배당 조회 전에 경기 잠금을 얻어 정산과 직렬화한다.
        fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        /*
            1단계: provider 쪽 선수 번호를 상장 종목으로 옮긴다.
                - 미상장 선수는 배당 대상이 아니라 여기서 빠진다. 이벤트(player = null로 보존)와 다른 점이다.
                - 선수당 1콜을 피하려고 번호를 모아 한 번에 조회한다.
         */
        List<Long> externalPlayerIdList = statLineList.stream()
                .map(StatLine::externalPlayerId)
                .distinct()
                .toList();

        Map<Long, Long> playerIdMap = playerRepository.findByExternalPlayerIdIn(externalPlayerIdList)
                .stream()
                .collect(Collectors.toMap(Player::getExternalPlayerId, Player::getId));

        /*
            2단계: 관리자 확정 명단의 홈·원정을 선수별로 준비한다.
                - 명단 선수는 이 값을 사용하고, 명단 밖 API 스탯은 provider 값을 유지한다.
         */
        List<FixtureListedPlayer> listedPlayerList = fixtureRosterService.findRoster(fixtureId);
        Map<Long, MatchSide> rosterTeamSideMap = listedPlayerList.stream()
                .collect(Collectors.toMap(
                        FixtureListedPlayer::getPlayerId,
                        FixtureListedPlayer::getTeamSide));

        /*
            3단계: 스탯 라인을 배당 입력 행으로 변환한다.
                - 경기 한 건이라 원소가 수십 개뿐이라서, 병렬로 쪼개는 비용이 더 든다.
                - 결장자도 0인 행을 그대로 만든다 (D26 — 결장은 0점으로 포함).
         */
        List<PlayerMatchStat> playerMatchStatList = statLineList.stream()
                .filter(statLine -> playerIdMap.containsKey(statLine.externalPlayerId()))
                .map(statLine -> {
                    Long playerId = playerIdMap.get(statLine.externalPlayerId());
                    return PlayerMatchStat.builder()
                            .fixtureId(fixtureId)
                            .playerId(playerId)
                            .minutes(statLine.minutes())
                            .goals(statLine.goals())
                            .assists(statLine.assists())
                            .ratingMilli(statLine.ratingMilli() == null
                                    ? NEUTRAL_RATING_MILLI : statLine.ratingMilli())
                            .redCards(statLine.redCards())
                            .teamSide(rosterTeamSideMap.getOrDefault(
                                    playerId, statLine.teamSide()))
                            .build();
                })
                .toList();

        /*
            4단계: 명단에는 있는데 스탯 응답에 없는 선수의 결장 행을 만든다.
                - 배당 대상은 "이벤트에 등장했는가"가 아니라 "이 경기의 대상이었는가"로 정한다.
                - 결장 평점은 중립값으로 채운다 — 평점 기여분이 정확히 0이 되는 값이다.
         */
        Set<Long> statPlayerIdSet = playerMatchStatList.stream()
                .map(PlayerMatchStat::getPlayerId)
                .collect(Collectors.toSet());

        List<PlayerMatchStat> absentStatList = listedPlayerList.stream()
                .filter(listed -> !statPlayerIdSet.contains(listed.getPlayerId()))
                .map(listed -> PlayerMatchStat.builder()
                        .fixtureId(fixtureId)
                        .playerId(listed.getPlayerId())
                        .minutes(0)
                        .goals(0)
                        .assists(0)
                        .ratingMilli(NEUTRAL_RATING_MILLI)
                        .redCards(0)
                        .teamSide(listed.getTeamSide())
                        .build())
                .toList();

        /*
            5단계: 저장한다.
                - (fixtureId, playerId)가 복합 PK라 재수집은 같은 행을 덮어쓴다 — 최종본이 남는다.
         */
        playerMatchStatRepository.saveAll(playerMatchStatList);
        playerMatchStatRepository.saveAll(absentStatList);

        // 같은 트랜잭션에서 명단 선수의 가계산만 갱신한다. 선수 잠금 순서를 고정하고 수량은 유지한다.
        List<Long> affectedPlayerIdList = listedPlayerList.stream()
                .map(FixtureListedPlayer::getPlayerId)
                .distinct()
                .sorted()
                .toList();
        for (Long playerId : affectedPlayerIdList) {
            dividendService.refreshProvisionalDividend(fixtureId, playerId);
        }
        log.info("Match stats ingested. fixtureId={}, listed={}, absent={}, received={}",
                fixtureId, playerMatchStatList.size(), absentStatList.size(), statLineList.size());
    }
}
