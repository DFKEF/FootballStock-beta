package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileReader;
import com.dfkef.footballstock.feed.provider.ReplayFixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.ReplayMatchStatProvider;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 리플레이 픽스처 기반 경기 등록 — <b>MVP 필수.</b>
 * <p>
 * 업로드로 보관한 리플레이 JSON의 경기 메타(팀·킥오프·정본 번호)를 읽어
 * fixture로 등록하고, JSON에 구워진 odds를
 * ({@code ReplayFixtureOddsProvider}) 함께 스냅샷한다.
 * {@code ReplayProvider.start()}로 재생을 시작하기 전에 이 등록이 먼저다 —
 * 이벤트는 fixture 행이 있어야 붙을 곳이 생긴다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ReplayBasedSyncService implements FixtureSyncService {

    private final FixtureSaveService fixtureSaveService;
    private final ReplayFixtureOddsProvider replayFixtureOddsProvider;
    private final ReplayMatchStatProvider replayMatchStatProvider;
    private final FixtureRosterService fixtureRosterService;
    private final ReplayFixtureFileReader fixtureFileReader;
    private final CompetitionClassificationRepository competitionClassificationRepository;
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
     * <p>
     * odds와 명단 없이 경기만 저장한다. 운영 코드에서 부르는 곳은 없고, REST 경로는 {@link #prepareFromFixtureFile}을 쓴다.
     */
    @Override
    @Transactional
    public long registerFixture(FixtureDraft draft) {
        // 수기·API 등록 경로와 같은 공식 클럽 경기 계약을 적용한다.
        validateDraft(draft);

        // 과거 실경기를 현재부터 재생할 수 있도록 가상 킥오프 시각으로 등록한다.
        return fixtureSaveService.register(
                sourceKey(), draft, clock.instant().plusSeconds(1), Optional.empty(), null).getId();
    }

    /**
     * 픽스처 파일 하나를 읽어 경기를 등록하고 재생 준비를 마친다.
     * <p>
     * JSON의 경기 메타와 필수 odds 블록을 확인한 뒤 홈·원정 {@code w}까지 스냅샷한다.
     * odds가 없으면 경기 행을 만들기 전에 거부한다.
     * 마지막으로 {@code stats} 블록의 선수들을 그 경기의 배당 대상 명단으로 등록한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminReplayController.prepare}({@code POST /api/admin/replay/prepare}).
     * 한 트랜잭션이라 명단 저장까지 실패하면 경기 등록도 되돌린다.
     *
     * @param fixtureFileName 업로드로 보관한 파일 이름
     * @return 등록된 fixture ID
     */
    @Transactional
    public long prepareFromFixtureFile(String fixtureFileName) {
        // 픽스처 JSON의 경기 메타를 공통 등록 계약으로 변환한다.
        JsonNode root = fixtureFileReader.read(fixtureFileName);
        JsonNode competitionIdNode = root.path("externalCompetitionId");
        Long externalCompetitionId = competitionIdNode.isNumber()
                ? competitionIdNode.asLong() : null;
        JsonNode homeTeamIdNode = root.path("homeExternalTeamId");
        Long homeExternalTeamId = homeTeamIdNode.isNumber()
                ? homeTeamIdNode.asLong() : null;
        JsonNode awayTeamIdNode = root.path("awayExternalTeamId");
        Long awayExternalTeamId = awayTeamIdNode.isNumber()
                ? awayTeamIdNode.asLong() : null;
        // kickoffAt은 검증용으로만 채우고(저장은 아래 가상 킥오프), 원본의 대회·홈·원정 번호를 유지한다.
        FixtureDraft draft = new FixtureDraft(
                requiredText(root, "externalFixtureId"),
                requiredText(root, "competition"),
                requiredText(root, "homeTeam"),
                requiredText(root, "awayTeam"),
                Instant.parse(requiredText(root, "kickoffAt")),
                externalCompetitionId,
                homeExternalTeamId,
                awayExternalTeamId
        );

        // API 원본의 외부 번호를 확인하고, 옛 내부 파일만 이름 계약을 따른다.
        if (externalCompetitionId == null) {
            validateDraft(draft);
        } else {
            validateDraftFields(draft);
            if (homeExternalTeamId == null || homeExternalTeamId <= 0
                    || awayExternalTeamId == null || awayExternalTeamId <= 0) {
                throw new BusinessException(ErrorCode.INVALID_FIXTURE);
            }
            if (competitionClassificationRepository.findById(externalCompetitionId)
                    .filter(classification -> classification.getCompetitionType()
                            != CompetitionType.EXCLUDED_FROM_ES0)
                    .isEmpty()) {
                throw new BusinessException(ErrorCode.INVALID_FIXTURE);
            }
        }

        // odds 없는 리플레이가 경기만 먼저 남기지 않도록 등록 전에 필수 블록을 확인한다.
        Optional<OddsQuote> odds =
                replayFixtureOddsProvider.readFromFixtureFile(fixtureFileName);
        if (odds.isEmpty()) {
            throw new IllegalStateException(
                    "Replay fixture has no odds block: " + fixtureFileName);
        }

        // 재생 시작용 경기와 홈·원정 난이도를 같은 트랜잭션에서 동결한다.
        Fixture fixture = fixtureSaveService.register(
                sourceKey(),
                draft,
                clock.instant().plusSeconds(1),
                odds,
                replayFixtureOddsProvider.providerKey()
        );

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

    /** 경기 메타의 필수 문자열 필드를 읽고, 없거나 비어 있으면 등록 전에 실패시킨다. */
    private String requiredText(JsonNode root, String fieldName) {
        String value = root.path(fieldName).asString();
        if (value.isBlank()) {
            throw new IllegalStateException("Replay fixture field is missing: " + fieldName);
        }
        return value;
    }
}
