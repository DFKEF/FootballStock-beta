package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * {@link StatIngestService} — 배당 입력 적재와 결장 행 생성 규칙 스펙.
 * <p>
 * 검증 근거 문서:
 * <ul>
 *   <li>System Structure §5.6 — 명단에 있는데 FT 스탯에 없는 선수는 0분·0골·0도움 행을
 *       만들고, 평점 {@code null}은 저장 직전 6500으로 바꾼다</li>
 *   <li>PLAYER-EXCHANGE-DESIGN D26 — 결장은 0점으로 포함한다</li>
 *   <li>PLAYER-EXCHANGE-DESIGN D36 — 결장 행도 명단의 {@code teamSide}로 홈·원정
 *       {@code w}를 고른다</li>
 * </ul>
 */
class StatIngestServiceTest {

    private static final long FIXTURE_ID = 100L;
    private static final long PLAYED_EXTERNAL_PLAYER_ID = 276L;
    private static final long PLAYED_PLAYER_ID = 7L;
    private static final long ABSENT_PLAYER_ID = 8L;
    private static final long HOME_TEAM_ID = 50L;
    private static final int NEUTRAL_RATING_MILLI = 6_500;

    private final PlayerMatchStatRepository playerMatchStatRepository =
            mock(PlayerMatchStatRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final FixtureRosterService fixtureRosterService = mock(FixtureRosterService.class);
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final DividendService dividendService = mock(DividendService.class);
    private final StatIngestService service = new StatIngestService(
            playerMatchStatRepository, playerRepository, fixtureRosterService, fixtureRepository, dividendService);

    @BeforeEach
    void prepareFixtureLock() {
        when(fixtureRepository.findWithLockById(FIXTURE_ID)).thenReturn(Optional.of(mock(Fixture.class)));
    }

    private final List<Player> playedPlayerList =
            playerList(PLAYED_PLAYER_ID, PLAYED_EXTERNAL_PLAYER_ID);

    @Test
    @DisplayName("명단에 있는데 스탯이 없는 선수는 0분·0골·0도움 결장 행이 된다")
    void createsAbsentRowForListedPlayerWithoutStat() {
        // given — 명단 두 명 중 한 명만 스탯 응답에 들어 있다
        when(playerRepository.findByExternalPlayerIdIn(anyList()))
                .thenReturn(playedPlayerList);
        when(fixtureRosterService.findRoster(FIXTURE_ID)).thenReturn(List.of(
                listed(PLAYED_PLAYER_ID, MatchSide.HOME),
                listed(ABSENT_PLAYER_ID, MatchSide.AWAY)));

        // when
        service.ingest(FIXTURE_ID, List.of(statLine(90, 2, 1, 8_500)));

        // then — 결장 행은 전부 0이고 평점만 중립값이다
        PlayerMatchStat absent = capturedSaveAll().get(1).getFirst();
        assertEquals(ABSENT_PLAYER_ID, absent.getPlayerId());
        assertEquals(0, absent.getMinutes());
        assertEquals(0, absent.getGoals());
        assertEquals(0, absent.getAssists());
        assertEquals(0, absent.getRedCards());
        assertEquals(NEUTRAL_RATING_MILLI, absent.getRatingMilli());
    }

    @Test
    @DisplayName("결장 행의 teamSide는 명단에 박제된 쪽을 그대로 쓴다")
    void absentRowKeepsTeamSideFromRoster() {
        // given
        when(playerRepository.findByExternalPlayerIdIn(anyList())).thenReturn(List.of());
        when(fixtureRosterService.findRoster(FIXTURE_ID))
                .thenReturn(List.of(listed(ABSENT_PLAYER_ID, MatchSide.AWAY)));

        // when
        service.ingest(FIXTURE_ID, List.of(statLine(0, 0, 0, null)));

        // then
        assertEquals(MatchSide.AWAY, capturedSaveAll().get(1).getFirst().getTeamSide());
    }

    @Test
    @DisplayName("스탯 응답의 평점 null도 저장 직전 중립값으로 바뀐다")
    void nullRatingBecomesNeutral() {
        // given
        when(playerRepository.findByExternalPlayerIdIn(anyList()))
                .thenReturn(playedPlayerList);
        when(fixtureRosterService.findRoster(FIXTURE_ID)).thenReturn(List.of());

        // when
        service.ingest(FIXTURE_ID, List.of(statLine(12, 0, 0, null)));

        // then
        assertEquals(NEUTRAL_RATING_MILLI, capturedSaveAll().getFirst().getFirst().getRatingMilli());
    }

    @Test
    @DisplayName("0 ID와 미상장 선수가 섞여도 명단 선수만 저장하고 불필요한 결장 행은 만들지 않는다")
    void createsNoAbsentRowWhenRosterFullyCovered() {
        // given
        when(playerRepository.findByExternalPlayerIdIn(anyList()))
                .thenReturn(playedPlayerList);
        when(fixtureRosterService.findRoster(FIXTURE_ID))
                .thenReturn(List.of(listed(PLAYED_PLAYER_ID, MatchSide.HOME)));

        // when
        service.ingest(FIXTURE_ID, List.of(
                statLine(90, 2, 1, 7_000),
                new StatLine(0L, HOME_TEAM_ID, 0, 0, 0, 0, 0, MatchSide.HOME),
                new StatLine(999L, HOME_TEAM_ID, 12, 1, 0, 8_000, 1, MatchSide.HOME)));

        // then
        List<List<PlayerMatchStat>> savedLists = capturedSaveAll();
        assertEquals(1, savedLists.getFirst().size());
        PlayerMatchStat saved = savedLists.getFirst().getFirst();
        assertEquals(FIXTURE_ID, saved.getFixtureId());
        assertEquals(PLAYED_PLAYER_ID, saved.getPlayerId());
        assertEquals(90, saved.getMinutes());
        assertEquals(2, saved.getGoals());
        assertEquals(1, saved.getAssists());
        assertEquals(7_000, saved.getRatingMilli());
        assertEquals(0, saved.getRedCards());
        assertEquals(MatchSide.HOME, saved.getTeamSide());
        assertTrue(savedLists.get(1).isEmpty());
    }

    @Test
    @DisplayName("명단에 확정한 홈·원정은 API 스탯의 방향보다 우선한다")
    void manualRosterSideOverridesProviderSide() {
        when(playerRepository.findByExternalPlayerIdIn(anyList()))
                .thenReturn(playedPlayerList);
        when(fixtureRosterService.findRoster(FIXTURE_ID))
                .thenReturn(List.of(listed(PLAYED_PLAYER_ID, MatchSide.AWAY)));

        service.ingest(FIXTURE_ID, List.of(statLine(90, 1, 0, 7_500)));

        assertEquals(MatchSide.AWAY,
                capturedSaveAll().getFirst().getFirst().getTeamSide());
    }

    private List<List<PlayerMatchStat>> capturedSaveAll() {
        ArgumentCaptor<List<PlayerMatchStat>> captor = ArgumentCaptor.captor();
        verify(playerMatchStatRepository, times(2)).saveAll(captor.capture());
        return captor.getAllValues();
    }

    private static StatLine statLine(int minutes, int goals, int assists, Integer ratingMilli) {
        return new StatLine(PLAYED_EXTERNAL_PLAYER_ID, HOME_TEAM_ID,
                minutes, goals, assists, ratingMilli, 0, MatchSide.HOME);
    }

    private static FixtureListedPlayer listed(long playerId, MatchSide teamSide) {
        return FixtureListedPlayer.builder()
                .fixtureId(FIXTURE_ID)
                .playerId(playerId)
                .teamSide(teamSide)
                .externalTeamId(HOME_TEAM_ID)
                .build();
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
