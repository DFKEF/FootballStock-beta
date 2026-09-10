package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.util.Set;

/**
 * 경기 등록 경로의 공통 계약 — 소스(리플레이 JSON·관리자 입력·API 폴링)가 무엇이든
 * 경기는 같은 모양({@link FixtureDraft})으로 정규화되어 fixture 테이블에 들어간다.
 * <p>
 * 멱등성은 코드가 아니라 DB가 보장한다: {@code external_fixture_id} 단독
 * UNIQUE(§5) 덕분에 같은 경기를 두 번 등록하면 두 번째 INSERT가 시끄럽게
 * 실패한다 — 이중 정산으로 이어지는 유일한 구멍을 DB가 막는 구조다.
 * <p>
 * 등록 자체(검증 → INSERT)와 odds 동결은 구현체끼리 같으므로 {@code FixtureSaveService}
 * 한 곳에서 한다. 구현체마다 다른 것은 odds를 어디서 얻느냐뿐이다 (§5.5).
 */
public interface FixtureSyncService {

    /** 자동 일정 등록과 관리자 등록에서 허용하는 MVP 공식 클럽 대회 이름. */
    Set<String> SUPPORTED_COMPETITIONS = Set.of(
            "Premier League",
            "FA Cup",
            "League Cup",
            "UEFA Champions League",
            "UEFA Europa League",
            "UEFA Europa Conference League"
    );

    /**
     * 경기 등록 경로의 공급자 키를 반환한다.
     *
     * @return 이 등록 경로의 소스 키 — {@code Fixture.provider}에 기록
     *         (예: {@code "REPLAY"}, {@code "MANUAL"}, {@code "API_FOOTBALL"})
     */
    String sourceKey();

    /**
     * 경기 하나를 등록한다.
     * <p>
     * 공통 검증: 킥오프가 미래인지(과거 경기는 리플레이 픽스처로만 들어온다),
     * 대상 대회가 공식 클럽 경기인지(D36 — 친선전·국가대표 제외).
     * 수기·리플레이는 등록과 함께 odds를 동결하고, API는 킥오프 30분 전
     * {@code recheckFixture}에서 받는다 ({@code Fixture}의 odds 필드가 nullable인 이유).
     *
     * @param draft 정규화된 경기 정보
     * @return 생성된 fixture ID
     */
    long registerFixture(FixtureDraft draft);

    /**
     * 등록 경로가 공통으로 지키는 필수값과 MVP 공식 대회 범위를 검증한다.
     *
     * @param draft 검증할 정규화 경기 정보
     */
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

}
