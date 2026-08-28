package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureStatusProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.MatchStatProvider.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** API-Football 경기 상태·스탯·이벤트를 5분 주기로 수집한다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class LiveEventPollingScheduler {

    private static final long POLLING_INTERVAL_MILLIS = 300_000L;
    private static final Duration KICKOFF_LOOK_BEHIND = Duration.ofHours(4);
    private static final Duration KICKOFF_LOOK_AHEAD = Duration.ofHours(1);

    private final FixtureRepository fixtureRepository;
    private final ApiFootballFixtureStatusProvider fixtureStatusProvider;
    private final ApiFootballMatchStatProvider matchStatProvider;
    private final ApiFootballEventProvider eventProvider;
    private final EventIngestService eventIngestService;
    private final StatIngestService statIngestService;
    private final BotContextFactory botContextFactory;
    private final Clock clock;

    /**
     * API 경기의 상태를 먼저 갱신한 뒤 LIVE 경기의 스탯과 이벤트를 차례로 수집한다.<br>
     * 스탯 실패는 이벤트 수집을 막지 않고, 경기 하나의 실패도 다른 경기에 전파하지 않는다.
    */
    @Scheduled(fixedDelay = POLLING_INTERVAL_MILLIS)
    public void pollLiveFixtures() {
        Instant now = clock.instant();
        Instant kickoffFrom = now.minus(KICKOFF_LOOK_BEHIND);
        Instant kickoffTo = now.plus(KICKOFF_LOOK_AHEAD);

        // API 경기 중 폴링 상태와 킥오프 시간창에 든 후보만 DB에서 읽는다.
        List<Fixture> fixtureList = fixtureRepository.findByProviderAndStatusInAndKickoffAtBetween(
                "API_FOOTBALL",
                List.of(FixtureStatus.SCHEDULED, FixtureStatus.LIVE),
                kickoffFrom,
                kickoffTo
        );
        if (fixtureList.isEmpty()) {
            return;
        }

        // 이번 폴링 후보의 최신 상태를 API 한도에 맞춰 묶음 조회한다.
        Map<String, FixtureStatus> statusMap = fixtureStatusProvider.fetchStatuses(
                fixtureList.stream().map(Fixture::getExternalFixtureId).toList());

        // 경기 하나의 실패가 나머지 경기 수집을 중단시키지 않도록 개별 처리한다.
        fixtureList.forEach(fixture -> {
            try {
                pollFixture(fixture, statusMap.get(fixture.getExternalFixtureId()), now);
            } catch (RuntimeException exception) {
                log.warn("Live fixture poll failed. fixtureId={}", fixture.getId(), exception);
            }
        });
    }

    private void pollFixture(Fixture fixture, FixtureStatus polledStatus, Instant receivedAt) {
        if (polledStatus == null) {
            log.warn("API-Football fixture status missing. fixtureId={}", fixture.getId());
            return;
        }

        // VOID는 배당 경로를 타지 않고 평점 스냅샷만 지운다.
        if (polledStatus == FixtureStatus.VOID) {
            fixture.markVoid();
            fixtureRepository.save(fixture);
            botContextFactory.clearFixture(fixture.getId());
            return;
        }

        /*
            경기 종료 상태
                : 종료 직전 스탯과 이벤트까지 받은 뒤 FT 보유 스냅샷을 확정한다.
        */
        if (polledStatus == FixtureStatus.FINISHED) {
            // FT 응답의 마지막 스탯은 평점 스냅샷과 배당 입력에 같은 값으로 남긴다.
            List<StatLine> finalStatLineList = pollStats(fixture, receivedAt);
            if (!finalStatLineList.isEmpty()) {
                statIngestService.ingest(fixture.getId(), finalStatLineList);
            }

            try {
                eventProvider.pollFixture(fixture.getId());
                eventIngestService.onFullTime(fixture.getId());
            } finally {
                // 마지막 평점을 늦게 보는 봇이 있으므로 즉시 삭제하지 않고 55초 보존한다.
                botContextFactory.markFixtureClosing(fixture.getId(), receivedAt);
            }
            return;
        }

        // 예정 경기에는 라이브 데이터가 없으므로 상태 전이 없이 다음 후보로 넘어간다.
        if (polledStatus != FixtureStatus.LIVE) {
            return;
        }

        // API가 LIVE를 알린 경기를 내부 상태에도 반영해 다음 폴링 후보로 유지한다.
        fixture.markLive();
        fixtureRepository.save(fixture);

        // 팀·평점을 이벤트보다 먼저 공급해 지연 0초 봇도 첫 이벤트를 올바른 팀으로 판단한다.
        pollStats(fixture, receivedAt);
        eventProvider.pollFixture(fixture.getId());
    }

    private List<StatLine> pollStats(Fixture fixture, Instant receivedAt) {
        try {
            // 같은 API 응답의 전 선수 행은 하나의 자연키 스냅샷으로 묶는다.
            List<StatLine> statLineList = matchStatProvider.fetchLiveStats(fixture);
            String ratingSnapshotId = "API_FOOTBALL|" + fixture.getExternalFixtureId()
                    + "|" + receivedAt.toEpochMilli();
            statLineList.forEach(statLine -> botContextFactory.updateRating(
                    fixture.getId(),
                    statLine.externalPlayerId(),
                    statLine.externalTeamId(),
                    statLine.ratingMilli(),
                    ratingSnapshotId,
                    receivedAt
            ));
            return statLineList;
        } catch (RuntimeException exception) {
            log.warn("Live match stat poll failed. fixtureId={}", fixture.getId(), exception);
            return List.of();
        }
    }
}
