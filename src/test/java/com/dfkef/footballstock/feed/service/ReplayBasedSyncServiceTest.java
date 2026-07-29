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
 * {@link ReplayBasedSyncService} — 리플레이 픽스처 경기 등록 경로의 스펙 (TDD RED).
 * 골격이 {@code UnsupportedOperationException}을 던지는 동안은 빨간불이 정상이다.
 * <p>
 * 핵심 검증 의도: <b>Manual과 같은 공통 검증(대상 대회 필터, D36)이 이 경로에도
 * 그대로 적용되는가.</b> {@link FixtureSyncService}가 인터페이스뿐이라 공통 로직의
 * 자리가 아직 없으므로, 같은 규칙을 두 구현체 테스트에 나란히 두어 스펙으로 삼는다
 * (FixtureSyncService javadoc: "중복이 보이면 그때 공통 컴포넌트로 뽑는다").
 * <p>
 * 검증 근거 문서:
 * <ul>
 *   <li>PLAYER-EXCHANGE-DESIGN D36 — 대상 대회 필터, Replay odds는 픽스처 JSON의
 *       당시 odds(football-data.co.uk)</li>
 *   <li>DOMAIN-MODEL-MAP §2 F — REPLAY는 API-Football 번호를 그대로 쓴다
 *       (같은 경기 = 같은 번호 = 단독 UNIQUE 한 행)</li>
 *   <li>ReplayBasedSyncService javadoc — 리플레이는 과거 실경기라 "킥오프가 미래"
 *       검증 대신 재생용 가상 킥오프(주입 Clock 기준)를 쓴다</li>
 * </ul>
 * <p>
 * <b>추가할 케이스 — 현재 시그니처로는 컴파일이 안 돼 보류한 것들:</b>
 * <ul>
 *   <li>의존성(FixtureRepository·Clock·ReplayFixtureOddsProvider·FixtureWeightCalculator 등)
 *       주입이 생기면 — {@code new ReplayBasedSyncService()}를 mock 주입으로 교체하고:
 *       <ul>
 *         <li>유효 draft가 {@code provider = "REPLAY"}로 저장되는지 ArgumentCaptor 단언</li>
 *         <li>과거 실경기 킥오프를 <b>거부하지 않고</b> 재생용 가상 킥오프
 *             (주입 Clock 기준)로 등록하는지 — Manual의 "미래 킥오프" 검증과 다른 지점</li>
 *       </ul></li>
 *   <li>{@code prepareFromFixtureFile} — 파일 파싱·odds 협력자가 주입돼야 mock 검증 가능:
 *       <ul>
 *         <li>odds 블록이 있으면 {@code FixtureWeightCalculator.calculate}로 홈·원정
 *             {@code w} 계산을 위임하고 {@code oddsSource = "REPLAY"}로 스냅샷</li>
 *         <li>odds 블록이 없으면({@code ReplayFixtureOddsProvider}가 empty) 스냅샷을
 *             생략하고 등록만 한다 — 수기·Elo 폴백으로 넘기는 분기 (D36 소스 우선순위)</li>
 *         <li>스냅샷 시각은 (가상) 킥오프 전이어야 한다 — {@code oddsSnapshottedAt < kickoffAt}
 *             (D36 소급 조작 차단, SCENARIOS S5)</li>
 *       </ul></li>
 *   <li>같은 픽스처 재등록의 명시적 실패는 DB UNIQUE 담당 (§5) — 통합 층에서 검증</li>
 * </ul>
 */
@Disabled("5단계: 리플레이 경기 등록과 odds 스냅샷 구현 후 활성화")
class ReplayBasedSyncServiceTest {

    // 아직 주입할 의존성이 없어 기본 생성 — 필드가 생기면 mock 주입으로 교체 (클래스 javadoc)
    private final ReplayBasedSyncService service = new ReplayBasedSyncService();

    @Test
    @DisplayName("sourceKey는 REPLAY — Fixture.provider에 기록될 등록 경로 식별자")
    void sourceKeyIsReplay() {
        // REPLAY도 externalFixtureId는 API-Football 번호를 그대로 쓴다 (§2 F —
        // 같은 실경기를 다른 경로로 다시 등록하면 단독 UNIQUE가 두 행을 막는 구조의 전제)
        assertEquals("REPLAY", service.sourceKey());
    }

    @ParameterizedTest(name = "{1}: \"{0}\" 거부")
    @Disabled("유효한 리플레이 경기 등록·odds 스냅샷 테스트와 함께 활성화")
    @CsvSource({
            "Club Friendlies,      친선전 (D36 제외)",
            "UEFA Nations League,  국가대표 경기 (D36 제외)",
    })
    @DisplayName("대상 대회 필터는 Manual과 공유한다: 친선전·국가대표 거부 (D36)")
    void rejectsNonClubCompetitions(String competition, String label) {
        // ManualSyncServiceTest의 같은 이름 테스트와 짝 — 등록 경로가 달라도
        // "공식 클럽 경기만"(D36) 규칙은 동일하게 적용돼야 한다 (공통 검증 스펙).
        // 리플레이는 과거 경기이므로 킥오프는 과거로 둔다 — 여기서 깨는 조건은 대회 하나뿐
        FixtureDraft draft = new FixtureDraft(
                "9999902", competition, "England", "Wales",
                Instant.parse("2024-03-01T15:00:00Z"));

        assertThrows(BusinessException.class, () -> service.registerFixture(draft));
    }
}
