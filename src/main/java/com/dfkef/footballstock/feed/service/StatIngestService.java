package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.provider.MatchStatProvider;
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

    /**
     * 경기 하나의 스탯 라인을 저장한다 — 경기당 2회 호출된다 (§5.6).
     * <p>
     * FT 직후 1회는 경기별 기록·평점 화면이 먼저 쓰고, 정정 유예 만료 시점의 재수집 1회가
     * VAR 정정이 반영된 최종본으로 덮는다. 배당 정산({@code DividendService.settle})은
     * 그 최종본만 읽으므로, 두 번째 호출이 첫 번째 행을 갱신해야 한다.
     *
     * @param fixtureId    내부 경기 ID — 이미 등록된 경기라 호출부가 알고 넘긴다
     * @param statLineList provider가 정규화해 넘긴 그 경기의 선수 전원 스탯 라인
     */
    @Transactional
    public void ingest(long fixtureId, List<MatchStatProvider.StatLine> statLineList) {

        /*
            1단계: provider 쪽 선수 번호를 상장 종목으로 옮긴다.
                - 미상장 선수는 배당 대상이 아니라 여기서 빠진다. 이벤트(player = null로 보존)와 다른 점이다.
                - 선수당 1콜을 피하려고 번호를 모아 한 번에 조회한다.
         */
        List<Long> externalPlayerIdList = statLineList.stream()
                .map(MatchStatProvider.StatLine::externalPlayerId)
                .distinct()
                .toList();

        Map<Long, Long> playerIdMap = playerRepository.findByExternalPlayerIdIn(externalPlayerIdList)
                .stream()
                .collect(Collectors.toMap(Player::getExternalPlayerId, Player::getId));

        /*
            2단계: 스탯 라인을 배당 입력 행으로 변환한다.
                - 경기 한 건이라 원소가 수십 개뿐이라서, 병렬로 쪼개는 비용이 더 든다.
                - 결장자도 0인 행을 그대로 만든다 (D26 — 결장은 0점으로 포함).
         */
        List<PlayerMatchStat> playerMatchStatList = statLineList.stream()
                .filter(statLine -> playerIdMap.containsKey(statLine.externalPlayerId()))
                .map(statLine -> PlayerMatchStat.builder()
                        .fixtureId(fixtureId)
                        .playerId(playerIdMap.get(statLine.externalPlayerId()))
                        .minutes(statLine.minutes())
                        .goals(statLine.goals())
                        .assists(statLine.assists())
                        .ratingMilli(statLine.ratingMilli() == null
                                ? NEUTRAL_RATING_MILLI : statLine.ratingMilli())
                        .redCards(statLine.redCards())
                        .teamSide(statLine.teamSide())
                        .build())
                .toList();

        /*
            3단계: 명단에는 있는데 스탯 응답에 없는 선수의 결장 행을 만든다.
                - 배당 대상은 "이벤트에 등장했는가"가 아니라 "이 경기의 대상이었는가"로 정한다.
                - 결장 평점은 중립값으로 채운다 — 평점 기여분이 정확히 0이 되는 값이다.
         */
        Set<Long> statPlayerIdSet = playerMatchStatList.stream()
                .map(PlayerMatchStat::getPlayerId)
                .collect(Collectors.toSet());

        List<PlayerMatchStat> absentStatList = fixtureRosterService.findRoster(fixtureId).stream()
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
            4단계: 저장한다.
                - (fixtureId, playerId)가 복합 PK라 재수집은 같은 행을 덮어쓴다 — 최종본이 남는다.
         */
        playerMatchStatRepository.saveAll(playerMatchStatList);
        playerMatchStatRepository.saveAll(absentStatList);
        log.info("Match stats ingested. fixtureId={}, listed={}, absent={}, received={}",
                fixtureId, playerMatchStatList.size(), absentStatList.size(), statLineList.size());
    }
}
