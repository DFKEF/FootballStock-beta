package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FT 뒤 하루가 지나야 정산 대상이 되는지를 실제 {@link FixtureSettlementService}의 기준 시각 계산으로 검증한다.
 * <p>
 * 저장소는 스프링 데이터의 {@code FinishedAtBefore}처럼 "종료 시각이 기준보다 앞선 경기"만 돌려주는 가짜로 둔다.
 */
class FixtureSettlementDueTest {

    private static final long FIXTURE_ID = 1L;
    private static final Instant FINISHED_AT = Instant.parse("2026-08-10T21:00:00Z");

    private final Clock clock = mock(Clock.class);

    @Test
    @DisplayName("FT 뒤 하루가 되기 전에는 정산 대상이 아니고, 하루가 지나면 정산 대상이다")
    void fixtureBecomesDueOnlyAfterOneDay() {
        // Given: 21:00에 종료된 경기 하나, 정정 유예 1,440분
        FixtureSettlementService service = service();

        // When: 종료 23시간 59분 뒤
        when(clock.instant()).thenReturn(FINISHED_AT.plus(Duration.ofHours(23)).plus(Duration.ofMinutes(59)));
        List<Long> beforeOneDay = service.findDueFixtureIds();

        // When: 종료 24시간 1분 뒤
        when(clock.instant()).thenReturn(FINISHED_AT.plus(Duration.ofHours(24)).plus(Duration.ofMinutes(1)));
        List<Long> afterOneDay = service.findDueFixtureIds();

        // Then
        assertEquals(List.of(), beforeOneDay);
        assertEquals(List.of(FIXTURE_ID), afterOneDay);
    }

    private FixtureSettlementService service() {
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(FIXTURE_ID);
        when(fixtureRepository.findByStatusAndFinishedAtBefore(eq(FixtureStatus.FINISHED), any(Instant.class)))
                .thenAnswer(invocation -> {
                    Instant cutoff = invocation.getArgument(1);
                    return FINISHED_AT.isBefore(cutoff) ? List.of(fixture) : List.of();
                });

        MarketConfigService marketConfigService = mock(MarketConfigService.class);
        when(marketConfigService.getLong("settlement_grace_minutes")).thenReturn(1_440L);

        return new FixtureSettlementService(
                fixtureRepository,
                mock(FixtureListedPlayerRepository.class),
                mock(PlayerRepository.class),
                mock(PlayerMatchStatRepository.class),
                mock(DividendService.class),
                marketConfigService,
                mock(ApiFootballFixtureProvider.class),
                mock(ApiFootballMatchStatProvider.class),
                mock(ApiFootballEventProvider.class),
                mock(StatIngestService.class),
                mock(APIbasedSyncService.class),
                mock(FeedAdminAlertService.class),
                mock(TransactionTemplate.class),
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class),
                clock
        );
    }
}
