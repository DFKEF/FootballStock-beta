package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 전 소스 공통 깔때기 — 경기 하나의 배당 대상 상장 선수 명단을
 * {@code fixture_listed_player}에 적재한다.
 * <p>
 * {@link StatIngestService}가 스탯의 깔때기인 것과 같은 자리다. 소스마다 명단을 얻는
 * 시점만 다르고(API 경기는 관리자 등록 시 지정, 리플레이는 픽스처 JSON의 {@code stats}
 * 명단, 수기는 관리자 입력), 저장 모양과 상장 종목 조회는 여기서 공통으로 처리한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FixtureRosterService {

    private final FixtureListedPlayerRepository fixtureListedPlayerRepository;
    private final PlayerRepository playerRepository;

    /**
     * 경기 하나의 배당 대상 명단을 저장한다.
     *
     * @param fixtureId 내부 경기 ID — 이미 등록된 경기라 호출부가 알고 넘긴다
     * @param entryList 소스가 정규화해 넘긴 그 경기의 대상 선수 명단
     */
    @Transactional
    public void register(long fixtureId, List<RosterEntry> entryList) {

        /*
            1단계: provider 쪽 선수 번호를 상장 종목으로 옮긴다.
                  미상장 선수는 배당 대상이 아니라 여기서 빠진다. 스탯 경로와 같은 원칙이다
         */
        List<Long> externalPlayerIdList = entryList.stream()
                .map(RosterEntry::externalPlayerId)
                .distinct()
                .toList();

        Map<Long, Long> playerIdMap = playerRepository.findByExternalPlayerIdIn(externalPlayerIdList)
                .stream()
                .collect(Collectors.toMap(Player::getExternalPlayerId, Player::getId));

        /*
            2단계: 명단 행으로 변환한다.
                  teamSide를 여기서 박제해 두어야 결장 행도 홈·원정 w 중 어느 쪽인지 고를 수 있다
         */
        List<FixtureListedPlayer> listedPlayerList = entryList.stream()
                .filter(entry -> playerIdMap.containsKey(entry.externalPlayerId()))
                .map(entry -> FixtureListedPlayer.builder()
                        .fixtureId(fixtureId)
                        .playerId(playerIdMap.get(entry.externalPlayerId()))
                        .teamSide(entry.teamSide())
                        .externalTeamId(entry.externalTeamId())
                        .build())
                .toList();

        /*
            3단계: 저장한다.
                  (fixtureId, playerId)가 복합 PK라 같은 경기를 다시 등록해도 같은 행을 덮는다
         */
        fixtureListedPlayerRepository.saveAll(listedPlayerList);
        log.info("Fixture roster registered. fixtureId={}, listed={}, received={}",
                fixtureId, listedPlayerList.size(), entryList.size());
    }

    /** 그 경기의 배당 대상 명단을 선수 오름차순으로 조회한다. */
    @Transactional(readOnly = true)
    public List<FixtureListedPlayer> findRoster(long fixtureId) {
        return fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(fixtureId);
    }

    /**
     * 소스가 무엇이든 명단은 이 모양으로 정규화된다.
     *
     * @param externalPlayerId provider 쪽 선수 번호
     * @param externalTeamId   그 경기 당시 소속 팀의 provider 번호
     * @param teamSide         그 경기에서 뛰는 쪽 — 배당의 홈·원정 {@code w} 선택 근거
     */
    public record RosterEntry(
            long externalPlayerId,
            long externalTeamId,
            MatchSide teamSide
    ) {
    }
}
