package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.economy.service.FixtureWeightCalculator.WeightPair;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.FixtureOddsProvider.OddsQuote;
import com.dfkef.footballstock.feed.provider.ManualFixtureOddsProvider;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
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
public class ManualSyncService implements FixtureSyncService {

    private final FixtureRepository fixtureRepository;
    private final ManualFixtureOddsProvider manualFixtureOddsProvider;
    private final FixtureWeightCalculator fixtureWeightCalculator;
    private final Clock clock;

    @Override
    public String sourceKey() {
        return "MANUAL";
    }

    /**
     * {@inheritDoc}
     * <p>
     * 같은 정본 번호 재등록(예: API 장애로 수동 전환하며 이미 있는 경기를
     * 다시 입력)은 UNIQUE 위반으로 시끄럽게 실패한다 — 의도된 동작 (§5).
     */
    @Override
    @Transactional
    public long registerFixture(FixtureDraft draft) {
        validateDraft(draft);
        if (!draft.kickoffAt().isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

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

    /** 관리자가 입력한 1X2 odds를 홈·원정 {@code w}와 함께 킥오프 전에 고정한다. */
    @Transactional
    public void snapshotOdds(long fixtureId, OddsQuote odds) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        WeightPair weightPair = fixtureWeightCalculator.calculate(
                odds.homeWinOddsMilli(),
                odds.drawOddsMilli(),
                odds.awayWinOddsMilli()
        );
        Instant now = clock.instant();

        fixture.snapshotOdds(
                odds.homeWinOddsMilli(),
                odds.drawOddsMilli(),
                odds.awayWinOddsMilli(),
                weightPair.homeWeightMilli(),
                weightPair.awayWeightMilli(),
                manualFixtureOddsProvider.providerKey(),
                now
        );
    }
}
