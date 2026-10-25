package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.economy.dto.WeightPair;
import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * <h2>경기 저장과 배당률 동결의 공통 창구</h2>
 *
 * <p><strong>공통 책임</strong><br>
 * 수기·리플레이·API 등록 경로가 가져온 배당률로 {@code w}를 계산한다.<br>
 * 계산한 값은 경기 행에 함께 동결한다.</p>
 *
 * <p><strong>제외한 책임</strong><br>
 * 새 경기를 저장하는 일만 담당한다.<br>
 * 기존 경기를 찾아 갱신하는 분기는 각 등록 경로가 처리한다.</p>
 *
 * <p><strong>호출하는 곳</strong><br>
 * {@code register}: {@code ManualSyncService}, {@code ReplayBasedSyncService}, {@code APIbasedSyncService}(자동 동기화·관리자 등록).<br>
 * {@code snapshotOdds(long, OddsQuote, String)}: {@code APIbasedSyncService.fetchAndSnapshotOdds}(30분 전·FT 복구).<br>
 * {@code snapshotOddsAndRestoreVoid}: {@code AdminManualFeedController.snapshotOdds}.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FixtureSaveService {

    private final FixtureRepository fixtureRepository;
    private final FixtureWeightCalculator fixtureWeightCalculator;
    private final Clock clock;
    private final DividendService dividendService;

    /**
     * 경기를 {@code SCHEDULED}로 새로 저장하고, odds가 있으면 같은 트랜잭션에서 {@code w}까지 동결한다.
     *
     * @param provider 등록 경로 키 — {@code Fixture.provider}에 기록
     * @param draft 정규화된 경기 정보
     * @param kickoffAt 저장할 킥오프 시각 (리플레이는 재생용 가상 킥오프)
     * @param odds 등록과 함께 동결할 1X2 odds. 없으면 경기만 저장
     * @param oddsSource odds 출처 키 — {@code Fixture.oddsSource}에 기록
     * @return 저장된 경기
     */
    @Transactional
    public Fixture register(String provider, FixtureDraft draft, Instant kickoffAt,
                            Optional<OddsQuote> odds, String oddsSource) {
        // 경기를 폴링 전 상태인 SCHEDULED로 저장한다.
        Fixture fixture = fixtureRepository.save(Fixture.builder()
                .provider(provider)
                .externalFixtureId(draft.externalFixtureId())
                .externalCompetitionId(draft.externalCompetitionId())
                .competition(draft.competition())
                .homeExternalTeamId(draft.homeExternalTeamId())
                .homeTeam(draft.homeTeam())
                .awayExternalTeamId(draft.awayExternalTeamId())
                .awayTeam(draft.awayTeam())
                .kickoffAt(kickoffAt)
                .status(FixtureStatus.SCHEDULED)
                .build());
        log.info("Fixture registered. provider={}, fixtureId={}, externalFixtureId={}",
                provider, fixture.getId(), draft.externalFixtureId());

        // odds가 함께 왔으면 홈·원정 난이도를 계산해 경기와 함께 동결한다.
        odds.ifPresent(quote -> snapshotOdds(fixture, quote, oddsSource));
        return fixture;
    }

    /**
     * 이미 저장된 경기에 1X2 odds와 홈·원정 난이도 가중치를 고정한다.
     * 종료·보류 경기의 가계산도 같은 경기 잠금과 트랜잭션에서 갱신하며 FT 수량은 유지한다.
     * API-Football 소스만 FT 복구를 위해 킥오프 뒤 저장할 수 있다.
     * <p>
     * 킥오프 뒤 저장 허용 여부는 {@code Fixture.snapshotOdds}가 출처 키로 판단한다({@code API_FOOTBALL}·{@code MANUAL} 허용).
     * 현재 이 메서드를 부르는 곳은 API-Football 조회 경로뿐이다.
     *
     * @param fixtureId 배당률을 저장할 내부 경기 ID
     * @param odds 홈 승·무승부·원정 승 배당률
     * @param oddsSource odds 출처 키 — {@code Fixture.oddsSource}에 기록
     */
    @Transactional
    public void snapshotOdds(long fixtureId, OddsQuote odds, String oddsSource) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        snapshotOdds(fixture, odds, oddsSource);
        dividendService.refreshFixtureProvisionalDividends(fixtureId);
        log.info("Fixture odds snapshotted. fixtureId={}, oddsSource={}", fixtureId, oddsSource);
    }

    /**
     * 관리자가 입력한 odds를 저장하고, {@code VOID}가 된 경기를 복구한다.
     * <p>
     * 경기 행을 잠근 한 트랜잭션에서 처리하므로 odds만 저장되고 {@code VOID}가 남지 않는다.
     * 기존 odds가 있으면 덮어쓰지 않고 그 값을 유지한 채 상태만 복구한다.
     * {@code FINISHED}, {@code SETTLEMENT_HELD}, {@code SETTLED} 상태는 변경하지 않는다.
     * 지급 전 종료·보류 경기에는 보완된 난이도로 가계산만 갱신한다.
     *
     * @param fixtureId 배당률을 저장할 내부 경기 ID
     * @param odds 관리자가 입력한 홈 승·무승부·원정 승 배당률
     * @param oddsSource 실제 수기 입력 출처 키
     */
    @Transactional
    public void snapshotOddsAndRestoreVoid(long fixtureId, OddsQuote odds, String oddsSource) {
        // odds 저장과 상태 복구가 갈라지지 않도록 같은 경기 행을 한 번 잠근다.
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        // 기존 odds는 유지하고, 없을 때만 기존 계산식으로 수기 출처와 현재 시각을 저장한다.
        if (fixture.getOddsSnapshottedAt() == null) {
            snapshotOdds(fixture, odds, oddsSource);
        }

        // 관리자 확인으로 복구하는 VOID만 SCHEDULED로 돌려 기존 폴링에 다시 포함한다.
        if (fixture.getStatus() == FixtureStatus.VOID) {
            fixture.restoreScheduled();
        }
        dividendService.refreshFixtureProvisionalDividends(fixtureId);
        log.info("Manual fixture odds accepted. fixtureId={}, oddsSource={}, status={}",
                fixtureId, oddsSource, fixture.getStatus());
    }

    /*
        PRIVATE
     */

    /**
     * odds로 홈·원정 난이도 {@code w}를 계산해 경기 행에 odds와 함께 동결한다(D36).
     * <p>
     * <b>호출하는 곳</b> — 이 클래스의 {@code register}·{@code snapshotOdds}·{@code snapshotOddsAndRestoreVoid}.
     * 호출부가 경기 행을 잠갔거나 같은 트랜잭션에서 막 저장한 상태다.
     * 계산은 {@code FixtureWeightCalculator.calculate}, 저장 규칙 검사는 {@code Fixture.snapshotOdds}가 한다.
     */
    private void snapshotOdds(Fixture fixture, OddsQuote odds, String oddsSource) {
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
                oddsSource,
                now
        );
    }
}
