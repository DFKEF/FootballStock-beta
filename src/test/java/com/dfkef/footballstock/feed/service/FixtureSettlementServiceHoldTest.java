package com.dfkef.footballstock.feed.service;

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
import java.util.Optional;
import org.junit.jupiter.api.Test;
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
                Clock.systemUTC()
        );

        service.settleFixture(1L);

        verifyNoInteractions(listedPlayerRepository, dividendService);
        verify(fixture, never()).markSettled();
    }
}
