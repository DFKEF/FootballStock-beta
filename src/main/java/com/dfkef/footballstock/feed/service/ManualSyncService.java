package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.feed.provider.ManualFixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.time.Clock;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 수기 경기 등록 — <b>MVP 필수.</b> 라이브 데모용 게임마스터 도구.
 * <p>
 * 입구는 {@code AdminFixtureController.registerManualFixture}
 * ({@code POST /api/admin/fixtures/manual})다. 수기 입력도 정본 경기 번호(API-Football
 * 번호 체계, §5)를 찾아서 등록한다 — 공식 클럽 경기만 다루므로(D36) 번호가
 * 항상 존재하고, API-Football에 없는 합성 경기만 {@code SYN-} 접두사를 쓴다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ManualSyncService implements FixtureSyncService {

    private final FixtureSaveService fixtureSaveService;
    private final ManualFixtureOddsProvider manualFixtureOddsProvider;
    private final Clock clock;

    @Override
    public String sourceKey() {
        return "MANUAL";
    }

    /**
     * {@inheritDoc}
     * <p>
     * 공통 계약용 입구다. REST 경로는 odds를 함께 받는 {@link #registerFixture(FixtureDraft, OddsQuote)}를 쓴다.
     * <p>
     * 현재 운영 코드에서 부르는 곳은 없다(테스트만).
     */
    @Override
    @Transactional
    public long registerFixture(FixtureDraft draft) {
        validateDraft(draft);
        if (!draft.kickoffAt().isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        return fixtureSaveService.register(
                sourceKey(), draft, draft.kickoffAt(), Optional.empty(), null).getId();
    }

    /**
     * 수기 경기를 등록하고, 같은 트랜잭션에서 관리자가 입력한 1X2 odds를 {@code w}와 함께 동결한다.
     * <p>
     * 같은 정본 번호 재등록(예: API 장애로 수동 전환하며 이미 있는 경기를
     * 다시 입력)은 UNIQUE 위반으로 시끄럽게 실패한다 — 의도된 동작 (§5).
     * <p>
     * <b>호출하는 곳</b> — {@code AdminFixtureController.registerManualFixture}.
     * <b>흐름</b> — odds 필수 확인 → {@code validateDraft} → 킥오프가 미래인지 → {@code FixtureSaveService.register}(odds·w 동결, 출처 {@code MANUAL}).
     *
     * @param draft 정규화된 경기 정보
     * @param odds 관리자가 확인한 홈 승·무승부·원정 승 배당률. 필수값
     * @return 생성된 fixture ID
     */
    @Transactional
    public long registerFixture(FixtureDraft draft, OddsQuote odds) {
        if (odds == null) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        validateDraft(draft);
        if (!draft.kickoffAt().isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        Fixture fixture = fixtureSaveService.register(
                sourceKey(), draft, draft.kickoffAt(),
                Optional.of(odds), manualFixtureOddsProvider.providerKey());
        return fixture.getId();
    }
}
