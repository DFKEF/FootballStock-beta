package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * {@link FixtureRosterService} — 경기별 배당 대상 명단 적재 규칙 스펙.
 * <p>
 * 검증 근거 문서:
 * <ul>
 *   <li>DOMAIN-MODEL-MAP {@code FixtureListedPlayer} — 명단을 외부 API 응답이 아니라
 *       우리가 확정해 저장한다, {@code teamSide}는 명단 단계에서 박제한다</li>
 *   <li>System Structure §5.6 — 배당 대상은 "이벤트에 등장했는가"가 아니라
 *       "이 경기의 대상이었는가"로 정한다</li>
 * </ul>
 */
class FixtureRosterServiceTest {

    private static final long FIXTURE_ID = 100L;
    private static final long LISTED_EXTERNAL_PLAYER_ID = 276L;
    private static final long UNLISTED_EXTERNAL_PLAYER_ID = 999L;
    private static final long PLAYER_ID = 7L;
    private static final long HOME_TEAM_ID = 50L;

    private final FixtureListedPlayerRepository fixtureListedPlayerRepository =
            mock(FixtureListedPlayerRepository.class);
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final FixtureRosterService service =
            new FixtureRosterService(
                    fixtureListedPlayerRepository, fixtureRepository, playerRepository);

    private final List<Player> listedPlayerList =
            playerList(PLAYER_ID, LISTED_EXTERNAL_PLAYER_ID);

    @Test
    @DisplayName("상장 선수만 명단 행으로 저장하고 teamSide를 그대로 박제한다")
    void savesListedPlayersWithTeamSide() {
        // given — 명단에 상장 선수 한 명과 미상장 선수 한 명이 섞여 들어온다
        when(playerRepository.findByExternalPlayerIdIn(anyList()))
                .thenReturn(listedPlayerList);

        // when
        service.register(FIXTURE_ID, List.of(
                new RosterEntry(LISTED_EXTERNAL_PLAYER_ID, HOME_TEAM_ID, MatchSide.HOME),
                new RosterEntry(UNLISTED_EXTERNAL_PLAYER_ID, HOME_TEAM_ID, MatchSide.HOME)));

        // then — 미상장 선수는 배당 대상이 아니라 빠진다
        ArgumentCaptor<List<FixtureListedPlayer>> captor = ArgumentCaptor.captor();
        org.mockito.Mockito.verify(fixtureListedPlayerRepository).saveAll(captor.capture());

        List<FixtureListedPlayer> saved = captor.getValue();
        assertEquals(1, saved.size());
        assertEquals(FIXTURE_ID, saved.getFirst().getFixtureId());
        assertEquals(PLAYER_ID, saved.getFirst().getPlayerId());
        assertEquals(MatchSide.HOME, saved.getFirst().getTeamSide());
        assertEquals(HOME_TEAM_ID, saved.getFirst().getExternalTeamId());
    }

    @Test
    @DisplayName("상장 선수가 하나도 없으면 저장할 행도 없다")
    void savesNothingWhenNoListedPlayer() {
        // given
        when(playerRepository.findByExternalPlayerIdIn(anyList())).thenReturn(List.of());

        // when
        service.register(FIXTURE_ID, List.of(
                new RosterEntry(UNLISTED_EXTERNAL_PLAYER_ID, HOME_TEAM_ID, MatchSide.AWAY)));

        // then
        ArgumentCaptor<List<FixtureListedPlayer>> captor = ArgumentCaptor.captor();
        org.mockito.Mockito.verify(fixtureListedPlayerRepository).saveAll(captor.capture());

        assertTrue(captor.getValue().isEmpty());
    }

    @Test
    @DisplayName("명단 조회는 선수 오름차순 저장소 조회를 그대로 돌려준다")
    void findRosterDelegatesToRepository() {
        // given
        List<FixtureListedPlayer> roster = List.of(FixtureListedPlayer.builder()
                .fixtureId(FIXTURE_ID)
                .playerId(PLAYER_ID)
                .teamSide(MatchSide.HOME)
                .externalTeamId(HOME_TEAM_ID)
                .build());
        when(fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(FIXTURE_ID))
                .thenReturn(roster);

        // when & then
        assertEquals(roster, service.findRoster(FIXTURE_ID));
    }

    @Test
    void findRosterDetailsIncludesPlayerIdentityAndMatchSide() {
        FixtureListedPlayer entry = FixtureListedPlayer.builder()
                .fixtureId(FIXTURE_ID).playerId(PLAYER_ID)
                .teamSide(MatchSide.HOME).externalTeamId(HOME_TEAM_ID).build();
        Player player = listedPlayerList.getFirst();
        when(player.getName()).thenReturn("Player");
        when(fixtureRepository.existsById(FIXTURE_ID)).thenReturn(true);
        when(fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(FIXTURE_ID))
                .thenReturn(List.of(entry));
        when(playerRepository.findAllById(List.of(PLAYER_ID))).thenReturn(List.of(player));

        var detail = service.findRosterDetails(FIXTURE_ID).getFirst();

        assertEquals(PLAYER_ID, detail.playerId());
        assertEquals(LISTED_EXTERNAL_PLAYER_ID, detail.externalPlayerId());
        assertEquals("Player", detail.playerName());
        assertEquals(MatchSide.HOME, detail.teamSide());
        assertEquals(HOME_TEAM_ID, detail.externalTeamId());
    }

    @Test
    @DisplayName("수동 명단은 제외 선수를 지우고 선택 선수만 경기의 실제 홈·원정 팀으로 저장한다")
    void manualRosterReplacesExistingPlayersAndConfirmsFixture() {
        Fixture fixture = mock(Fixture.class);
        when(fixture.getHomeExternalTeamId()).thenReturn(HOME_TEAM_ID);
        when(fixture.getAwayExternalTeamId()).thenReturn(42L);
        when(fixtureRepository.findWithLockById(FIXTURE_ID)).thenReturn(Optional.of(fixture));
        when(playerRepository.findByExternalPlayerIdIn(List.of(LISTED_EXTERNAL_PLAYER_ID)))
                .thenReturn(listedPlayerList);

        service.registerManual(FIXTURE_ID, List.of(
                new RosterEntry(LISTED_EXTERNAL_PLAYER_ID, 999L, MatchSide.HOME)));

        ArgumentCaptor<List<FixtureListedPlayer>> captor = ArgumentCaptor.captor();
        var order = inOrder(fixtureListedPlayerRepository, fixture);
        order.verify(fixtureListedPlayerRepository).deleteByFixtureId(FIXTURE_ID);
        order.verify(fixtureListedPlayerRepository).flush();
        order.verify(fixtureListedPlayerRepository).saveAll(captor.capture());
        order.verify(fixture).confirmManualRoster();

        FixtureListedPlayer saved = captor.getValue().getFirst();
        assertEquals(PLAYER_ID, saved.getPlayerId());
        assertEquals(MatchSide.HOME, saved.getTeamSide());
        assertEquals(HOME_TEAM_ID, saved.getExternalTeamId());
    }

    /*
        mock 스텁을 바깥 when(...)의 인자 안에서 만들면 Mockito가 스텁 도중으로 보고 실패한다.
        그래서 Player mock은 리스트로 미리 완성해 두고 반환값으로만 넘긴다.
     */
    private static List<Player> playerList(long id, long externalPlayerId) {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(id);
        when(player.getExternalPlayerId()).thenReturn(externalPlayerId);
        return List.of(player);
    }
}
