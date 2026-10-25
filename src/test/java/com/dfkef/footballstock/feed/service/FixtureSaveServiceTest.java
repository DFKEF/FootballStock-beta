package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FixtureSaveServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");

    @Test
    @DisplayName("늦게 수기 odds를 넣은 VOID 경기는 odds를 보존한 채 다음 폴링 대상 상태로 복구한다")
    void lateManualOddsRestoresVoidFixtureForPolling() {
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        Fixture fixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId("1208037")
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(50L)
                .homeTeam("Manchester City")
                .awayExternalTeamId(42L)
                .awayTeam("Arsenal")
                .kickoffAt(NOW.minusSeconds(3_600))
                .status(FixtureStatus.SCHEDULED)
                .build();
        fixture.markVoid();
        when(fixtureRepository.findWithLockById(7L)).thenReturn(Optional.of(fixture));
        FixtureSaveService service = new FixtureSaveService(
                fixtureRepository,
                new FixtureWeightCalculator(),
                Clock.fixed(NOW, ZoneOffset.UTC),
                mock(com.dfkef.footballstock.economy.service.DividendService.class));

        service.snapshotOddsAndRestoreVoid(
                7L, new OddsQuote(1_800L, 3_600L, 4_200L), "MANUAL");

        assertEquals(FixtureStatus.SCHEDULED, fixture.getStatus());
        assertEquals("MANUAL", fixture.getOddsSource());
        assertEquals(NOW, fixture.getOddsSnapshottedAt());
        assertNotNull(fixture.getHomeDifficultyWeightMilli());
        assertNotNull(fixture.getAwayDifficultyWeightMilli());
    }
}
