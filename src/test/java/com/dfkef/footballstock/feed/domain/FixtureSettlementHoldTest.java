package com.dfkef.footballstock.feed.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.global.error.BusinessException;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class FixtureSettlementHoldTest {

    @Test
    void holdsAndReleasesOnlyFinishedFixture() {
        Fixture liveFixture = fixture(FixtureStatus.LIVE);
        Fixture fixture = fixture(FixtureStatus.FINISHED);

        assertThrows(BusinessException.class, liveFixture::holdSettlement);
        assertThrows(BusinessException.class, fixture::releaseSettlementHold);

        fixture.holdSettlement();
        assertEquals(FixtureStatus.SETTLEMENT_HELD, fixture.getStatus());

        fixture.releaseSettlementHold();
        assertEquals(FixtureStatus.FINISHED, fixture.getStatus());
    }

    @Test
    void heldFixtureCannotBeFinishedOrVoidedByFeedSignals() {
        Fixture fixture = fixture(FixtureStatus.FINISHED);
        fixture.holdSettlement();

        assertThrows(BusinessException.class, () -> fixture.finish(Instant.EPOCH));
        assertThrows(BusinessException.class, fixture::markVoid);
        assertEquals(FixtureStatus.SETTLEMENT_HELD, fixture.getStatus());
    }

    private Fixture fixture(FixtureStatus status) {
        return Fixture.builder()
                .provider("MANUAL")
                .externalFixtureId("fixture-1")
                .competition("Premier League")
                .homeTeam("Arsenal")
                .awayTeam("Chelsea")
                .kickoffAt(Instant.EPOCH)
                .status(status)
                .build();
    }
}