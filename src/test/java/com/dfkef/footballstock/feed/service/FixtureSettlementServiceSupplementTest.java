package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayerId;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.PlayerMatchStatId;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionTemplate;

class FixtureSettlementServiceSupplementTest {

    private static final long FIXTURE_ID = 10L;
    private static final long PLAYER_ID = 20L;

    private FixtureRepository fixtureRepository;
    private FixtureListedPlayerRepository listedPlayerRepository;
    private PlayerRepository playerRepository;
    private PlayerMatchStatRepository matchStatRepository;
    private DividendService dividendService;
    private com.dfkef.footballstock.user.service.NotificationService notificationService;
    private FixtureSettlementService service;

    @BeforeEach
    void setUp() {
        fixtureRepository = mock(FixtureRepository.class);
        listedPlayerRepository = mock(FixtureListedPlayerRepository.class);
        playerRepository = mock(PlayerRepository.class);
        matchStatRepository = mock(PlayerMatchStatRepository.class);
        dividendService = mock(DividendService.class);
        notificationService = mock(com.dfkef.footballstock.user.service.NotificationService.class);
        service = new FixtureSettlementService(
                fixtureRepository,
                listedPlayerRepository,
                playerRepository,
                matchStatRepository,
                dividendService,
                mock(MarketConfigService.class),
                mock(ApiFootballFixtureProvider.class),
                mock(ApiFootballMatchStatProvider.class),
                mock(ApiFootballEventProvider.class),
                mock(StatIngestService.class),
                mock(APIbasedSyncService.class),
                mock(FeedAdminAlertService.class),
                mock(TransactionTemplate.class),
                notificationService,
                Clock.systemUTC());
    }

    @Test
    void settledSupplementAddsOnlyActualPaidAmountToExistingNotice() {
        stubSupplementableFixture(FixtureStatus.SETTLED);
        when(dividendService.settle(FIXTURE_ID, PLAYER_ID)).thenReturn(java.util.Map.of(5L, 120L));
        service.supplementPlayer(FIXTURE_ID, PLAYER_ID, MatchSide.HOME);
        verify(notificationService).supplementDividend(5L, FIXTURE_ID, 120L);
    }

    @Test
    void fixtureSettlementCombinesActualAmountsAcrossPlayers() {
        stubSupplementableFixture(FixtureStatus.FINISHED);
        FixtureListedPlayer first = mock(FixtureListedPlayer.class);
        FixtureListedPlayer second = mock(FixtureListedPlayer.class);
        when(first.getPlayerId()).thenReturn(20L);
        when(second.getPlayerId()).thenReturn(21L);
        when(listedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(FIXTURE_ID))
                .thenReturn(java.util.List.of(first, second));
        when(dividendService.settle(FIXTURE_ID, 20L)).thenReturn(java.util.Map.of(5L, 120L));
        when(dividendService.settle(FIXTURE_ID, 21L)).thenReturn(java.util.Map.of(5L, 80L));
        when(playerRepository.findById(20L)).thenReturn(Optional.of(
                mock(com.dfkef.footballstock.player.domain.Player.class)));
        when(playerRepository.findById(21L)).thenReturn(Optional.of(
                mock(com.dfkef.footballstock.player.domain.Player.class)));
        service.settleFixture(FIXTURE_ID);
        ArgumentCaptor<com.dfkef.footballstock.user.dto.NotificationCreateData> saved =
                ArgumentCaptor.forClass(com.dfkef.footballstock.user.dto.NotificationCreateData.class);
        verify(notificationService).createNotification(saved.capture());
        assertEquals(200L, saved.getValue().amountUnit());
        assertEquals(2, saved.getValue().playerCount());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLED"})
    @DisplayName("종료 상태별 누락 선수는 기존 스탯으로 보완하고 SETTLED만 즉시 지급한다")
    void supplementsMissingPlayerBySettlementState(FixtureStatus status) {
        stubSupplementableFixture(status);

        service.supplementPlayer(FIXTURE_ID, PLAYER_ID, MatchSide.AWAY);

        ArgumentCaptor<FixtureListedPlayer> listedPlayerCaptor =
                ArgumentCaptor.forClass(FixtureListedPlayer.class);
        verify(listedPlayerRepository).save(listedPlayerCaptor.capture());
        FixtureListedPlayer saved = listedPlayerCaptor.getValue();
        assertEquals(MatchSide.AWAY, saved.getTeamSide());
        assertEquals(42L, saved.getExternalTeamId());
        verify(dividendService).onFullTime(FIXTURE_ID, PLAYER_ID);
        if (status == FixtureStatus.SETTLED) {
            verify(dividendService).settle(FIXTURE_ID, PLAYER_ID);
        } else {
            verify(dividendService, never()).settle(FIXTURE_ID, PLAYER_ID);
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLED"})
    @DisplayName("기존 명단 선수의 보완은 FT 보유량을 다시 수집하지 않고 SETTLED만 정산한다")
    void existingRosterSupplementDoesNotRecaptureFullTimeHolders(FixtureStatus status) {
        stubSupplementableFixture(status);
        when(listedPlayerRepository.existsById(new FixtureListedPlayerId(FIXTURE_ID, PLAYER_ID)))
                .thenReturn(true);
        when(dividendService.isPlayerSettled(FIXTURE_ID, PLAYER_ID)).thenReturn(false);

        service.supplementPlayer(FIXTURE_ID, PLAYER_ID, MatchSide.HOME);

        verify(listedPlayerRepository, never()).save(org.mockito.ArgumentMatchers.any());
        // 권리 목록이 비어 있어도 원래 FT 보유자가 0명이었던 명단일 수 있다.
        verify(dividendService, never()).onFullTime(FIXTURE_ID, PLAYER_ID);
        if (status == FixtureStatus.SETTLED) {
            verify(dividendService).settle(FIXTURE_ID, PLAYER_ID);
        } else {
            verify(dividendService, never()).settle(FIXTURE_ID, PLAYER_ID);
        }
    }

    @Test
    @DisplayName("같은 SETTLED 선수 보완 요청이 반복돼도 준비와 지급은 한 번만 수행한다")
    void repeatedSupplementDoesNotPayTwice() {
        stubSupplementableFixture(FixtureStatus.SETTLED);
        when(dividendService.isPlayerSettled(FIXTURE_ID, PLAYER_ID))
                .thenReturn(false, true);

        service.supplementPlayer(FIXTURE_ID, PLAYER_ID, MatchSide.HOME);
        service.supplementPlayer(FIXTURE_ID, PLAYER_ID, MatchSide.HOME);

        verify(dividendService, times(1)).onFullTime(FIXTURE_ID, PLAYER_ID);
        verify(dividendService, times(1)).settle(FIXTURE_ID, PLAYER_ID);
        verify(listedPlayerRepository, times(1)).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("누락 선수의 저장 스탯이 없으면 지급 준비와 지급을 시작하지 않는다")
    void missingStatStopsSupplementBeforePayout() {
        Fixture fixture = fixture(FixtureStatus.SETTLED);
        when(fixtureRepository.findWithLockById(FIXTURE_ID)).thenReturn(Optional.of(fixture));
        when(playerRepository.existsById(PLAYER_ID)).thenReturn(true);
        when(listedPlayerRepository.existsById(new FixtureListedPlayerId(FIXTURE_ID, PLAYER_ID)))
                .thenReturn(false);
        when(matchStatRepository.existsById(new PlayerMatchStatId(FIXTURE_ID, PLAYER_ID)))
                .thenReturn(false);

        assertThrows(BusinessException.class,
                () -> service.supplementPlayer(FIXTURE_ID, PLAYER_ID, MatchSide.HOME));

        verify(dividendService, never()).onFullTime(FIXTURE_ID, PLAYER_ID);
        verify(dividendService, never()).settle(FIXTURE_ID, PLAYER_ID);
    }

    private void stubSupplementableFixture(FixtureStatus status) {
        Fixture fixture = fixture(status);
        when(fixtureRepository.findWithLockById(FIXTURE_ID))
                .thenReturn(Optional.of(fixture));
        when(playerRepository.existsById(PLAYER_ID)).thenReturn(true);
        when(listedPlayerRepository.existsById(new FixtureListedPlayerId(FIXTURE_ID, PLAYER_ID)))
                .thenReturn(false);
        when(matchStatRepository.existsById(new PlayerMatchStatId(FIXTURE_ID, PLAYER_ID)))
                .thenReturn(true);
    }

    private Fixture fixture(FixtureStatus status) {
        Fixture fixture = mock(Fixture.class);
        when(fixture.getStatus()).thenReturn(status);
        when(fixture.getHomeExternalTeamId()).thenReturn(50L);
        when(fixture.getAwayExternalTeamId()).thenReturn(42L);
        return fixture;
    }
}
