package com.dfkef.footballstock.feed.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.feed.service.FixtureSyncService.FixtureDraft;
import com.dfkef.footballstock.global.error.BusinessException;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link ManualSyncService} — 관리자 수기 경기 등록 경로의 스펙 (TDD RED).
 * 골격이 {@code UnsupportedOperationException}을 던지는 동안은 빨간불이 정상이다.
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
 * <p>
 * <b>추가할 케이스 — 현재 시그니처로는 컴파일이 안 돼 보류한 것들:</b>
 * <ul>
 *   <li>의존성(FixtureRepository·Clock 등) 주입이 생기면 — 이 파일의
 *       {@code new ManualSyncService()}를 mock 주입으로 바꾸고, 유효한 draft가
 *       {@code provider = "MANUAL"}·{@code status = SCHEDULED}로 저장되는지
 *       ArgumentCaptor로 단언. "킥오프가 과거" 판정도 주입 Clock 기준으로 재고정
 *       ({@code Clock.fixed}, ClockConfig 규칙)</li>
 *   <li>{@code SYN-} 접두사 합성 경기 허용 단언 — 저장까지 가야 하므로 주입 후</li>
 *   <li>같은 {@code externalFixtureId} 재등록의 "시끄러운 실패"는 코드가 아니라
 *       DB UNIQUE가 보장한다 (§5) — 단위가 아닌 서비스 통합(Testcontainers) 층에서 검증</li>
 *   <li>odds 스냅샷 경로: {@code oddsSnapshottedAt < kickoffAt} 강제(D36 소급 조작 차단)와
 *       odds 3종 → {@code FixtureWeightCalculator} 홈·원정 {@code w} 위임 verify —
 *       입구가 {@code AdminFixtureController.snapshotOdds}이고 요청 DTO가 미정(TODO)이라
 *       서비스 계층 시그니처가 생기면 여기 또는 컨트롤러 테스트에 추가</li>
 * </ul>
 */
@Disabled("5단계: 수기 경기 등록 경로와 Clock 주입 구현 후 활성화")
class ManualSyncServiceTest {

    // 아직 주입할 의존성이 없어 기본 생성 — 필드가 생기면 mock 주입으로 교체 (클래스 javadoc)
    private final ManualSyncService service = new ManualSyncService();

    /** 확실히 미래인 킥오프 — 대회 필터만 깨는 케이스에서 다른 조건은 전부 통과시킨다. */
    private static final Instant FUTURE_KICKOFF = Instant.parse("2027-05-01T15:00:00Z");

    @Test
    @DisplayName("sourceKey는 MANUAL — Fixture.provider에 기록될 등록 경로 식별자")
    void sourceKeyIsManual() {
        // provider는 경기 식별에 참여하지 않고 출처 기록용이다 (§2 F — 단독 UNIQUE는 externalFixtureId)
        assertEquals("MANUAL", service.sourceKey());
    }

    @Test
    @Disabled("유효한 수기 경기 등록 성공 테스트와 주입 Clock을 먼저 추가한 뒤 활성화")
    @DisplayName("킥오프가 과거인 경기는 등록을 거부한다 — 과거 경기는 리플레이 픽스처 전용")
    void rejectsPastKickoff() {
        // 대회는 통과 대상(EPL)으로 두고 킥오프 조건만 깬다 — 조건은 하나씩만 깬다 (TESTING-GUIDE §2)
        FixtureDraft pastDraft = new FixtureDraft(
                "1208037", "Premier League", "Manchester City", "Ipswich Town",
                Instant.parse("2024-08-24T14:00:00Z"));   // API-FOOTBALL-NOTES §6의 실측 과거 경기

        // 서비스 계층 예외 규약은 BusinessException (global.error javadoc).
        // 대응 ErrorCode 상수는 아직 없다 — 추가되면 getErrorCode() 단언으로 좁힐 것
        assertThrows(BusinessException.class, () -> service.registerFixture(pastDraft));
    }

    @ParameterizedTest(name = "{1}: \"{0}\" 거부")
    @Disabled("유효한 공식 클럽 경기 등록 성공 테스트와 함께 활성화")
    @CsvSource({
            "Club Friendlies,      친선전 (D36 제외)",
            "UEFA Nations League,  국가대표 경기 (D36 제외)",
    })
    @DisplayName("대상 대회 필터: 친선전·국가대표는 거부한다 (D36 — 공식 클럽 경기만)")
    void rejectsNonClubCompetitions(String competition, String label) {
        // D36 포함 목록: EPL·FA컵·EFL컵·UCL·UEL·UECL. 포함 대회의 통과(저장) 단언은
        // 의존성 주입 후 추가한다 (클래스 javadoc — 지금은 거부 쪽 분기만 검증 가능)
        FixtureDraft draft = new FixtureDraft(
                "9999901", competition, "England", "Wales", FUTURE_KICKOFF);

        assertThrows(BusinessException.class, () -> service.registerFixture(draft));
    }
}
