package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class FixtureSettlementServiceHoldTest {

    @Test
    void heldFixtureIsNotSettled() {
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        FixtureListedPlayerRepository listedPlayerRepository = mock(FixtureListedPlayerRepository.class);
        DividendService dividendService = mock(DividendService.class);
        Fixture fixture = mock(Fixture.class);
        when(fixture.getStatus()).thenReturn(FixtureStatus.SETTLEMENT_HELD);
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));
        FixtureSettlementService service = new FixtureSettlementService(
                fixtureRepository,
                listedPlayerRepository,
                mock(PlayerRepository.class),
                mock(PlayerMatchStatRepository.class),
                dividendService,
                mock(MarketConfigService.class),
                mock(ApiFootballFixtureProvider.class),
                mock(ApiFootballMatchStatProvider.class),
                mock(ApiFootballEventProvider.class),
                mock(StatIngestService.class),
                mock(APIbasedSyncService.class),
                mock(FeedAdminAlertService.class),
                mock(TransactionTemplate.class),
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class),
                Clock.systemUTC()
        );

        service.settleFixture(1L);

        verifyNoInteractions(listedPlayerRepository, dividendService);
        verify(fixture, never()).markSettled();
    }

    @Test
    void holdsFixtureWithoutOddsInsteadOfSettling() {
        // 유예가 끝난 수기 경기에 odds가 없다.
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        FeedAdminAlertService adminAlertService = mock(FeedAdminAlertService.class);
        Fixture fixture = Fixture.builder()
                .provider("MANUAL")
                .externalFixtureId("fixture-1")
                .competition("Premier League")
                .homeTeam("Arsenal")
                .awayTeam("Chelsea")
                .kickoffAt(Instant.EPOCH)
                .status(FixtureStatus.FINISHED)
                .build();
        ReflectionTestUtils.setField(fixture, "id", 1L);
        when(fixtureRepository.findAllById(List.of(1L))).thenReturn(List.of(fixture));
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));
        TransactionTemplate transactionTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
        FixtureSettlementService service = new FixtureSettlementService(
                fixtureRepository,
                mock(FixtureListedPlayerRepository.class),
                mock(PlayerRepository.class),
                mock(PlayerMatchStatRepository.class),
                mock(DividendService.class),
                mock(MarketConfigService.class),
                mock(ApiFootballFixtureProvider.class),
                mock(ApiFootballMatchStatProvider.class),
                mock(ApiFootballEventProvider.class),
                mock(StatIngestService.class),
                mock(APIbasedSyncService.class),
                adminAlertService,
                transactionTemplate,
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class),
                Clock.systemUTC()
        );

        // 정산 직전 확인은 이 경기를 정산 대상으로 넘기지 않고 보류시킨다.
        Set<Long> settleableFixtureIdSet = service.finalCheck(List.of(1L));

        assertEquals(Set.of(), settleableFixtureIdSet);
        assertEquals(FixtureStatus.SETTLEMENT_HELD, fixture.getStatus());
        verify(adminAlertService).alert(anyString(), any(Object[].class));
    }
}
