package com.dfkef.footballstock.feed.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.Test;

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
                dividendService,
                mock(MarketConfigService.class),
                Clock.systemUTC()
        );

        service.settleFixture(1L);

        verifyNoInteractions(listedPlayerRepository, dividendService);
        verify(fixture, never()).markSettled();
    }
}