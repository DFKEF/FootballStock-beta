package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.time.Instant;
import java.util.Set;

/**
 * 경기 등록 경로의 공통 계약 — 소스(리플레이 JSON·관리자 입력·API 폴링)가 무엇이든
 * 경기는 같은 모양({@link FixtureDraft})으로 정규화되어 fixture 테이블에 들어간다.
 * <p>
 * 멱등성은 코드가 아니라 DB가 보장한다: {@code external_fixture_id} 단독
 * UNIQUE(§5) 덕분에 같은 경기를 두 번 등록하면 두 번째 INSERT가 시끄럽게
 * 실패한다 — 이중 정산으로 이어지는 유일한 구멍을 DB가 막는 구조다.
 * <p>
 * 참고: 등록 자체(검증 → INSERT)는 구현체끼리 사실상 같을 수 있다. 구현하다
 * 중복이 보이면 공통 부분을 별도 컴포넌트로 뽑을지 그때 판단한다 —
 * 지금 미리 계층을 만들지 않는다.
 */
public interface FixtureSyncService {

    Set<String> SUPPORTED_COMPETITIONS = Set.of(
            "Premier League",
            "FA Cup",
            "League Cup",
            "UEFA Champions League",
            "UEFA Europa League",
            "UEFA Europa Conference League"
    );

    /**
     * @return 이 등록 경로의 소스 키 — {@code Fixture.provider}에 기록
     *         (예: {@code "REPLAY"}, {@code "MANUAL"}, {@code "API_FOOTBALL"})
     */
    String sourceKey();

    /**
     * 경기 하나를 등록한다.
     * <p>
     * 공통 검증: 킥오프가 미래인지(과거 경기는 리플레이 픽스처로만 들어온다),
     * 대상 대회가 공식 클럽 경기인지(D36 — 친선전·국가대표 제외).
     * odds 스냅샷은 여기서 하지 않는다 — 등록과 odds는 시점이 다르다
     * ({@code Fixture}의 odds 필드가 nullable인 이유).
     *
     * @param draft 정규화된 경기 정보
     * @return 생성된 fixture ID
     */
    long registerFixture(FixtureDraft draft);

    /** 등록 경로가 공통으로 지키는 필수값과 MVP 공식 대회 범위를 검증한다. */
    default void validateDraft(FixtureDraft draft) {
        if (draft == null
                || draft.externalFixtureId() == null || draft.externalFixtureId().isBlank()
                || draft.competition() == null || !SUPPORTED_COMPETITIONS.contains(draft.competition())
                || draft.homeTeam() == null || draft.homeTeam().isBlank()
                || draft.awayTeam() == null || draft.awayTeam().isBlank()
                || draft.kickoffAt() == null) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        if (!draft.externalFixtureId().startsWith("SYN-")) {
            try {
                if (Long.parseLong(draft.externalFixtureId()) <= 0) {
                    throw new BusinessException(ErrorCode.INVALID_FIXTURE);
                }
            } catch (NumberFormatException exception) {
                throw new BusinessException(ErrorCode.INVALID_FIXTURE);
            }
        }
    }

    /**
     * 소스가 무엇이든 경기는 이 모양으로 정규화된다.
     *
     * @param externalFixtureId 정본 경기 번호 — API-Football 번호 체계 (§5).
     *                          합성 경기(데모용)는 {@code SYN-} 접두사
     * @param competition       대회명 (예: {@code "Premier League"})
     * @param homeTeam          홈팀 이름
     * @param awayTeam          원정팀 이름
     * @param kickoffAt         킥오프 예정 시각
     */
    record FixtureDraft(
            String externalFixtureId,
            String competition,
            String homeTeam,
            String awayTeam,
            Instant kickoffAt
    ) {
    }
}
