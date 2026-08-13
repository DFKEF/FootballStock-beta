package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API-Football 기반 경기 등록 — 라이브 봇 반응에 필요한 최소 경기를 등록한다.
 * <p>
 * 자동 경기 발견과 odds 수집은 D29 후속 범위로 남기고, 알고 있는 경기의
 * {@link #registerFixture}만 5단계에서 제공한다.
 */
@Service
@RequiredArgsConstructor
public class APIbasedSyncService implements FixtureSyncService {

    private final FixtureRepository fixtureRepository;
    private final Clock clock;

    @Override
    public String sourceKey() {
        return "API_FOOTBALL";
    }

    /**
     * {@inheritDoc}
     * <p>
     * 공통 검증 후 {@code provider = API_FOOTBALL}인 예정 경기로 등록한다.
     */
    @Override
    @Transactional
    public long registerFixture(FixtureDraft draft) {
        // 공통 경기 계약과 API 폴링 대상이 될 미래 킥오프를 검증한다.
        validateDraft(draft);
        if (!draft.kickoffAt().isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        // 알려진 API 경기를 폴링 전 상태인 SCHEDULED로 등록한다.
        Fixture fixture = fixtureRepository.save(Fixture.builder()
                .provider(sourceKey())
                .externalFixtureId(draft.externalFixtureId())
                .competition(draft.competition())
                .homeTeam(draft.homeTeam())
                .awayTeam(draft.awayTeam())
                .kickoffAt(draft.kickoffAt())
                .status(FixtureStatus.SCHEDULED)
                .build());

        return fixture.getId();
    }

    /**
     * 다가오는 경기를 한 바퀴 동기화한다.
     * <p>
     * TODO 5단계 이후 스트레치 (D29):
     * <ol>
     *   <li>{@code GET /fixtures?league={id}&next={n}}으로 예정 경기 목록 조회
     *   <li>대상 대회 필터(D36) 통과분만 {@link #registerFixture}로 등록 —
     *       이미 있는 경기는 UNIQUE가 걸러준다
     *   <li>킥오프 임박 경기는 odds 스냅샷 시도
     *       ({@code ApiFootballFixtureOddsProvider}, 킥오프 전 검증 포함)
     * </ol>
     *
     * @return 새로 등록된 경기 수
     */
    public int syncUpcoming() {
        throw new UnsupportedOperationException("TODO 5단계 이후 스트레치 (D29)");
    }
}
