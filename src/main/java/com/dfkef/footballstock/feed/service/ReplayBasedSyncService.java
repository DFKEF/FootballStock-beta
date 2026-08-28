package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.economy.service.FixtureWeightCalculator.WeightPair;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileReader;
import com.dfkef.footballstock.feed.provider.ReplayFixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.ReplayMatchStatProvider;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.service.FixtureRosterService.RosterEntry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 리플레이 픽스처 기반 경기 등록 — <b>MVP 필수.</b>
 * <p>
 * {@code resources/replay/*.json}의 경기 메타(팀·킥오프·정본 번호)를 읽어
 * fixture로 등록하고, JSON에 구워진 odds가 있으면
 * ({@code ReplayFixtureOddsProvider}) 함께 스냅샷한다.
 * {@code ReplayProvider.start()}로 재생을 시작하기 전에 이 등록이 먼저다 —
 * 이벤트는 fixture 행이 있어야 붙을 곳이 생긴다.
 */
@Service
@RequiredArgsConstructor
public class ReplayBasedSyncService implements FixtureSyncService {

    private final FixtureRepository fixtureRepository;
    private final ReplayFixtureOddsProvider replayFixtureOddsProvider;
    private final ReplayMatchStatProvider replayMatchStatProvider;
    private final FixtureWeightCalculator fixtureWeightCalculator;
    private final FixtureRosterService fixtureRosterService;
    private final ReplayFixtureFileReader fixtureFileReader;
    private final Clock clock;

    @Override
    public String sourceKey() {
        return "REPLAY";
    }

    /**
     * {@inheritDoc}
     * <p>
     * 리플레이는 과거 실경기라 "킥오프가 미래" 검증 대신 재생용 가상 킥오프
     * 시각을 쓴다(주입된 Clock 기준) — 재생 시작 시점이 곧 킥오프.
     */
    @Override
    @Transactional
    public long registerFixture(FixtureDraft draft) {
        // 과거 실경기를 현재부터 재생할 수 있도록 가상 킥오프 시각으로 등록한다.
        return saveFixture(draft, clock.instant().plusSeconds(1)).getId();
    }

    /**
     * 픽스처 파일 하나를 읽어 경기를 등록하고 재생 준비를 마친다.
     * <p>
     * JSON의 경기 메타를 등록하고, odds 블록이 있으면 홈·원정 {@code w}까지 스냅샷한다.
     * odds가 없으면 경기만 등록해 관리자 수기 입력을 받을 수 있게 둔다.
     * 마지막으로 {@code stats} 블록의 선수들을 그 경기의 배당 대상 명단으로 등록한다.
     *
     * @param fixtureFileName {@code resources/replay/} 아래 파일 이름
     * @return 등록된 fixture ID
     */
    @Transactional
    public long prepareFromFixtureFile(String fixtureFileName) {
        // 픽스처 JSON의 경기 메타를 공통 등록 계약으로 변환한다.
        JsonNode root = fixtureFileReader.read(fixtureFileName);
        FixtureDraft draft = new FixtureDraft(
                requiredText(root, "externalFixtureId"),
                requiredText(root, "competition"),
                requiredText(root, "homeTeam"),
                requiredText(root, "awayTeam"),
                Instant.parse(requiredText(root, "kickoffAt"))
        );

        // 재생 시작용 경기를 먼저 저장하고 odds 스냅샷 시각을 한 번만 고정한다.
        Instant snapshottedAt = clock.instant();
        Fixture fixture = saveFixture(draft, snapshottedAt.plusSeconds(1));

        // 파일에 odds가 있을 때만 홈·원정 난이도를 계산해 경기와 함께 동결한다.
        replayFixtureOddsProvider.readFromFixtureFile(fixtureFileName)
                .ifPresent(odds -> {
                    WeightPair weightPair = fixtureWeightCalculator.calculate(
                            odds.homeWinOddsMilli(),
                            odds.drawOddsMilli(),
                            odds.awayWinOddsMilli()
                    );

                    fixture.snapshotOdds(
                            odds.homeWinOddsMilli(),
                            odds.drawOddsMilli(),
                            odds.awayWinOddsMilli(),
                            weightPair.homeWeightMilli(),
                            weightPair.awayWeightMilli(),
                            replayFixtureOddsProvider.providerKey(),
                            snapshottedAt
                    );
                });

        // 파일의 stats 블록을 그 경기의 배당 대상 명단으로 옮긴다.
        List<RosterEntry> entryList = replayMatchStatProvider.readFromFixtureFile(fixtureFileName).stream()
                .map(statLine -> new RosterEntry(
                        statLine.externalPlayerId(),
                        statLine.externalTeamId(),
                        statLine.teamSide()
                ))
                .toList();

        // stats가 없는 픽스처는 명단을 관리자 수기 입력으로 넘긴다.
        if (!entryList.isEmpty()) {
            fixtureRosterService.register(fixture.getId(), entryList);
        }

        return fixture.getId();
    }

    private Fixture saveFixture(FixtureDraft draft, Instant kickoffAt) {
        // 수기·API 등록 경로와 같은 공식 클럽 경기 계약을 적용한다.
        validateDraft(draft);

        // 호출부가 정한 재생용 킥오프 시각으로 REPLAY 경기를 저장한다.
        Fixture fixture = Fixture.builder()
                .provider(sourceKey())
                .externalFixtureId(draft.externalFixtureId())
                .competition(draft.competition())
                .homeTeam(draft.homeTeam())
                .awayTeam(draft.awayTeam())
                .kickoffAt(kickoffAt)
                .status(FixtureStatus.SCHEDULED)
                .build();

        return fixtureRepository.save(fixture);
    }

    private String requiredText(JsonNode root, String fieldName) {
        String value = root.path(fieldName).asString();
        if (value.isBlank()) {
            throw new IllegalStateException("Replay fixture field is missing: " + fieldName);
        }
        return value;
    }
}
