package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.provider.ManualFixtureOddsProvider;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.economy.dto.WeightPair;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

/**
 * {@link ManualSyncService} — 관리자 수기 경기 등록과 odds 스냅샷 스펙.
 * <p>
 * 검증 근거 문서:
 * <ul>
 *   <li>DOMAIN-MODEL-MAP §2 F — {@code externalFixtureId} 단독 UNIQUE(정본은 API-Football
 *       번호 체계), 재등록은 명시적 실패, 합성 경기는 {@code SYN-} 접두사</li>
 *   <li>PLAYER-EXCHANGE-DESIGN D36 — 대상 대회: EPL·FA컵·EFL컵·UCL·UEL·UECL 포함,
 *       친선전·국가대표 제외. odds 스냅샷은 킥오프 전만</li>
 *   <li>FixtureSyncService javadoc — 공통 검증: 킥오프가 미래인지
 *       (과거 경기는 리플레이 픽스처로만 들어온다)</li>
 * </ul>
 */
class ManualSyncServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-07-23T12:00:00Z");

    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final FixtureWeightCalculator fixtureWeightCalculator = new FixtureWeightCalculator();
    private final Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private final FixtureSaveService fixtureSaveService =
            new FixtureSaveService(fixtureRepository, fixtureWeightCalculator, clock);
    private final ManualSyncService service = new ManualSyncService(
            fixtureSaveService,
            new ManualFixtureOddsProvider(),
            clock
    );

    /** 확실히 미래인 킥오프 — 대회 필터만 깨는 케이스에서 다른 조건은 전부 통과시킨다. */
    private static final Instant FUTURE_KICKOFF = Instant.parse("2027-05-01T15:00:00Z");

    @Test
    @DisplayName("sourceKey는 MANUAL — Fixture.provider에 기록될 등록 경로 식별자")
    void sourceKeyIsManual() {
        // provider는 경기 식별에 참여하지 않고 출처 기록용이다 (§2 F — 단독 UNIQUE는 externalFixtureId)
        assertEquals("MANUAL", service.sourceKey());
    }

    @Test
    @DisplayName("유효한 수기 경기는 MANUAL·SCHEDULED 상태로 저장한다")
    void registersFixture() {
        Fixture savedFixture = mock(Fixture.class);
        when(savedFixture.getId()).thenReturn(1L);
        when(fixtureRepository.save(any(Fixture.class))).thenReturn(savedFixture);

        FixtureDraft draft = new FixtureDraft(
                "1208037", "Premier League", "Manchester City", "Ipswich Town", FUTURE_KICKOFF,
                null, null, null);

        assertEquals(1L, service.registerFixture(draft));

        ArgumentCaptor<Fixture> captor = ArgumentCaptor.forClass(Fixture.class);
        org.mockito.Mockito.verify(fixtureRepository).save(captor.capture());
        Fixture fixture = captor.getValue();
        assertEquals("MANUAL", fixture.getProvider());
        assertEquals("1208037", fixture.getExternalFixtureId());
        assertEquals(FixtureStatus.SCHEDULED, fixture.getStatus());
        assertEquals(FUTURE_KICKOFF, fixture.getKickoffAt());
    }

    @Test
    @DisplayName("킥오프가 과거인 경기는 등록을 거부한다 — 과거 경기는 리플레이 픽스처 전용")
    void rejectsPastKickoff() {
        // 대회는 통과 대상(EPL)으로 두고 킥오프 조건만 깬다 — 조건은 하나씩만 깬다 (TESTING-GUIDE §2)
        FixtureDraft pastDraft = new FixtureDraft(
                "1208037", "Premier League", "Manchester City", "Ipswich Town",
                Instant.parse("2024-08-24T14:00:00Z"),   // API-FOOTBALL-NOTES §6의 실측 과거 경기
                null, null, null);

        // 서비스 계층 예외 규약은 BusinessException (global.error javadoc).
        BusinessException exception =
                assertThrows(BusinessException.class, () -> service.registerFixture(pastDraft));
        assertEquals(ErrorCode.INVALID_FIXTURE, exception.getErrorCode());
    }

    @ParameterizedTest(name = "{1}: \"{0}\" 거부")
    @CsvSource({
            "Club Friendlies,      친선전 (D36 제외)",
            "UEFA Nations League,  국가대표 경기 (D36 제외)",
    })
    @DisplayName("대상 대회 필터: 친선전·국가대표는 거부한다 (D36 — 공식 클럽 경기만)")
    void rejectsNonClubCompetitions(String competition, String label) {
        // D36 포함 목록: EPL·FA컵·EFL컵·UCL·UEL·UECL. 포함 대회의 통과(저장) 단언은
        // 의존성 주입 후 추가한다 (클래스 javadoc — 지금은 거부 쪽 분기만 검증 가능)
        FixtureDraft draft = new FixtureDraft(
                "9999901", competition, "England", "Wales", FUTURE_KICKOFF, null, null, null);

        assertThrows(BusinessException.class, () -> service.registerFixture(draft));
    }

    @Test
    @DisplayName("수기 odds는 계산된 홈·원정 w와 함께 킥오프 전에 한 번 저장한다")
    void snapshotsManualOdds() {
        Fixture fixture = Fixture.builder()
                .provider("MANUAL")
                .externalFixtureId("1208037")
                .competition("Premier League")
                .homeTeam("Manchester City")
                .awayTeam("Ipswich Town")
                .kickoffAt(FUTURE_KICKOFF)
                .status(FixtureStatus.SCHEDULED)
                .build();
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));

        OddsQuote odds = new OddsQuote(1_500L, 4_500L, 7_000L);
        WeightPair expected = fixtureWeightCalculator.calculate(
                odds.homeWinOddsMilli(), odds.drawOddsMilli(), odds.awayWinOddsMilli());

        fixtureSaveService.snapshotOdds(1L, odds, "MANUAL");

        assertEquals(1_500L, fixture.getHomeWinOddsMilli());
        assertEquals(expected.homeWeightMilli(), fixture.getHomeDifficultyWeightMilli());
        assertEquals(expected.awayWeightMilli(), fixture.getAwayDifficultyWeightMilli());
        assertEquals("MANUAL", fixture.getOddsSource());
        assertEquals(FIXED_NOW, fixture.getOddsSnapshottedAt());
    }

    @Test
    @DisplayName("수기 등록 요청에 odds가 없으면 경기 저장 전에 거부한다")
    void rejectsMissingManualOddsBeforeSavingFixture() {
        FixtureDraft draft = new FixtureDraft(
                "1208037", "Premier League", "Manchester City", "Ipswich Town", FUTURE_KICKOFF,
                null, null, null);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.registerFixture(draft, null));

        assertEquals(ErrorCode.INVALID_FIXTURE, exception.getErrorCode());
        verify(fixtureRepository, never()).save(any(Fixture.class));
    }
}
