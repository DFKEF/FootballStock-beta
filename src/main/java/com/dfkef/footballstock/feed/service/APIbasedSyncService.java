package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.feed.dto.PlayerAssignment;
import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.feed.event.FixtureScheduleChangedEvent;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballRequestLimitException;
import com.dfkef.footballstock.feed.provider.FixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.repository.TeamRepository;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CurrentClubSnapshot;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * <h2>API-Football 선수 소속과 경기 일정을 동기화한다.</h2>
 *
 * <p><strong>자동 실행 순서</strong></p>
 * <ol>
 *     <li>매일 UTC 0시에 상장·거래정지 선수의 소속 후보와 향후 7일 일정을 조회한다.</li>
 *     <li>지원 대회 경기만 저장하고 해당 경기의 상장 선수 명단을 갱신한다.</li>
 *     <li>각 예정 경기의 킥오프 30분 전에는 선수 소속을 한 번 더 확인한다.</li>
 *     <li>킥오프가 가까워지면 {@link LiveEventPollingScheduler}가 상태·이벤트·스탯 수집을 이어받는다.</li>
 * </ol>
 *
 * <p><strong>배당률 확인 시점</strong><br>
 * 킥오프 30분 전과, 그때 받지 못한 경기의 FT 시점에만 확인한다.</p>
 *
 * <p>관리자의 단건 경기 등록도 같은 {@code SCHEDULED} 상태와 사전 확인 예약을 사용한다.</p>
 *
 * <p><strong>호출하는 곳</strong></p>
 * <ul>
 *     <li>스케줄: {@code syncUpcomingAtMidnight}(UTC 0시), {@code syncUpcomingOnApplicationReady}(기동 완료), {@code retryPendingPlayers}(30분)</li>
 *     <li>{@code recheckFixture}: {@link FixtureRecheckScheduler}(킥오프 30분 전 단발 작업)</li>
 *     <li>{@code registerFixture(ApiFootballFixtureRegisterRequest)}: {@code AdminFixtureController}({@code POST /api/admin/fixtures/register/api})</li>
 *     <li>{@code fetchAndSnapshotOdds(long)}: {@link LiveEventPollingScheduler}(FT인데 odds가 없을 때)</li>
 *     <li>{@code isRequestLimitPaused}·{@code pauseForRequestLimit}: {@link LiveEventPollingScheduler}, {@link FixtureSettlementService}</li>
 * </ul>
 *
 * <p><strong>메모리 상태</strong><br>
 * {@code pendingPlayerIdSet}(다음 30분 재시도 대상), {@code synchronizationRunning}(전체 동기화와 재시도가 겹치지 않게 하는 실행권),
 * {@code requestLimitPaused}(일일 요청 한도 소진 뒤 다음 UTC 0시까지 외부 호출 중지)는 서버를 재기동하면 초기화된다.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class APIbasedSyncService implements FixtureSyncService {

    private static final String PROVIDER = "API_FOOTBALL";
    private static final int UPCOMING_DAYS = 7;  // 조회할 향후 일정 일수(오늘 UTC 날짜부터)
    private static final long FAILED_SYNC_RETRY_MILLIS = 1_800_000L;  // 실패 선수 재시도 주기 30분
    private static final Duration PREFLIGHT_RETRY_DELAY = Duration.ofMinutes(5);  // 사전 확인 재예약 간격. 킥오프가 이보다 가까우면 재예약하지 않는다

    private final FixtureRepository fixtureRepository;
    private final FixtureSaveService fixtureSaveService;
    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;
    private final CompetitionClassificationRepository competitionClassificationRepository;
    private final FixtureRosterService fixtureRosterService;
    private final ApiFootballFixtureProvider fixtureProvider;
    private final ApiFootballListingDataProvider listingDataProvider;
    private final List<FixtureOddsProvider> oddsProviderList;
    private final FeedAdminAlertService adminAlertService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Set<Long> pendingPlayerIdSet = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean synchronizationRunning = new AtomicBoolean();
    private final AtomicBoolean requestLimitPaused = new AtomicBoolean();

    @Override
    public String sourceKey() {
        return PROVIDER;
    }

    /*
        Scheduled
     */

    /** 다음 UTC 0시가 되면 요청 한도 중지를 풀고 전체 7일 일정을 다시 동기화한다. */
    @Scheduled(cron = "0 0 0 * * *", zone = "UTC")
    public void syncUpcomingAtMidnight() {
        requestLimitPaused.set(false);
        syncUpcoming();
    }

    /** 서버 기동이 끝나면 자정 회차를 기다리지 않고 전체 일정 동기화를 한 번 실행한다. */
    @EventListener(ApplicationReadyEvent.class)
    public void syncUpcomingOnApplicationReady() {
        syncUpcoming();
    }

    /**
     * <h4>이전 동기화에서 실패한 선수만 30분마다 다시 처리한다.</h4>
     *
     * <p>성공한 선수는 {@code pendingPlayerIdSet}에서 제거한다.<br>
     * 이후 회차에서는 아직 실패 상태인 선수만 다시 요청한다.</p>
     */
    @Scheduled(fixedDelay = FAILED_SYNC_RETRY_MILLIS)
    public void retryPendingPlayers() {
        if (pendingPlayerIdSet.isEmpty() || requestLimitPaused.get()) {
            return;
        }

        // 전체 동기화가 실행 중이면 같은 선수·경기를 동시에 갱신하지 않고 이번 회차를 건너뛴다.
        if (!synchronizationRunning.compareAndSet(false, true)) {
            log.warn("API-Football pending synchronization skipped because another run is active.");
            return;
        }

        /*
            playerRepository.findAllById()는 DB 연결·쿼리 실패 시 DataAccessException을
            던질 수 있으므로, 실패 선수 조회부터 실행권 반납 범위에 넣는다.
        */
        try {
            List<Long> pendingPlayerIdList = List.copyOf(pendingPlayerIdSet);
            List<Player> playerList = playerRepository.findAllById(pendingPlayerIdList);
            LocalDate from = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
            int changedFixtureCount = synchronizeTask(
                    playerList, from, from.plusDays(UPCOMING_DAYS));

            /* 삭제되었거나 외부 번호가 사라진 선수는 더 이상 재시도하지 않는다. */
            Set<Long> loadedPlayerIdSet = playerList.stream()
                    .map(Player::getId)
                    .collect(Collectors.toSet());
            pendingPlayerIdSet.removeIf(playerId -> !loadedPlayerIdSet.contains(playerId));
            log.info("API-Football pending players retried. players={}, changedFixtures={}, remaining={}",
                    playerList.size(), changedFixtureCount, pendingPlayerIdSet.size());
        } finally {
            // 정상 종료 또는 위 findAllById() 예외 뒤에도 다음 30분 회차가 실행되도록 반납한다.
            synchronizationRunning.set(false);
        }
    }

    /*
        public
     */

    /**
     * <h4>추적 선수의 현재 클럽과 향후 7일 지원 경기를 동기화한다.</h4>
     *
     * <p><strong>호출 시점</strong><br>
     * 서버 기동 직후와 매일 UTC 0시에 실행한다.</p>
     *
     * <p><strong>실패 처리</strong><br>
     * 선수·팀별 외부 호출은 순차 실행한다.<br>
     * Provider의 재시도 후에도 실패한 선수 또는 팀만 다음 재시도 대상으로 남긴다.</p>
     *
     * <p><strong>흐름</strong><br>
     * 한도 중지면 건너뜀 → 실행권 선점 → {@code findTrackedPlayers}(상장·거래정지 선수) → {@code synchronizeTask} → 실행권 반납.</p>
     *
     * @return 새로 등록됐거나 내용·상태가 바뀐 경기 수
     */
    public int syncUpcoming() {
        if (requestLimitPaused.get()) {
            log.warn("API-Football upcoming synchronization paused until next UTC midnight.");
            return 0;
        }

        // 자정 전체 동기화와 30분 재시도가 겹치지 않도록 이번 회차의 실행권을 선점한다.
        if (!synchronizationRunning.compareAndSet(false, true)) {
            log.warn("API-Football synchronization skipped because another run is active.");
            return 0;
        }

        /*
            findTrackedPlayers()의 PlayerRepository 조회는 DB 연결·쿼리 실패 시
            DataAccessException을 던질 수 있으므로, 조회부터 실행권 반납 범위에 넣는다.
        */
        try {
            LocalDate from = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
            LocalDate to = from.plusDays(UPCOMING_DAYS);
            List<Player> playerList = findTrackedPlayers();

            int changedFixtureCount = synchronizeTask(playerList, from, to);
            log.info("API-Football upcoming fixtures synchronized. players={}, changedFixtures={}, pendingPlayers={}",
                    playerList.size(), changedFixtureCount, pendingPlayerIdSet.size());
            return changedFixtureCount;
        } finally {
            // 정상 반환 또는 위 PlayerRepository 조회 예외 뒤에도 다음 회차가 실행되도록 반납한다.
            synchronizationRunning.set(false);
        }
    }

    /**
     * <h4>킥오프 30분 전에 선수 소속과 배당률을 다시 확인한다.</h4>
     *
     * <p><strong>처리 대상</strong><br>
     * API-Football의 {@code SCHEDULED} 경기만 처리한다.<br>
     * 경기나 명단이 없거나 이미 다른 상태로 바뀌었다면 종료한다.</p>
     *
     * <p><strong>실행 순서</strong></p>
     * <ol>
     *     <li>기존 경기 명단에서 선수 ID를 읽는다.</li>
     *     <li>현재 날짜부터 7일 동안의 소속과 경기 일정을 다시 동기화한다.</li>
     *     <li>이적한 선수는 이전 팀 명단에서 제거하고 새 팀 경기에 반영한다.
     *         단, 관리자가 확정한 명단은 변경하지 않는다.</li>
     *     <li>API-Football에서 해당 경기의 1X2 배당률을 조회해 저장한다.</li>
     * </ol>
     *
     * <p><strong>재시도</strong><br>
     * 선수 소속 확인이 실패했고 킥오프까지 시간이 남았다면 {@code true}를 반환한다.<br>
     * {@link FixtureRecheckScheduler}는 이 결과를 받아 5분 뒤 다시 실행한다.</p>
     *
     * @param fixtureId 재확인할 내부 경기 ID
     * @return 킥오프까지 5분보다 많이 남아 소속 확인을 다시 예약해야 하면 {@code true}
     */
    public boolean recheckFixture(long fixtureId) {
        if (requestLimitPaused.get()) {
            return false;
        }
        Fixture fixture = fixtureRepository.findById(fixtureId).orElse(null);
        if (fixture == null
                || !PROVIDER.equals(fixture.getProvider())
                || fixture.getStatus() != FixtureStatus.SCHEDULED) {
            return false;
        }

        // 기존 경기 명단에 있던 선수만 다시 확인한다.
        List<Long> playerIdList = fixtureRosterService.findRoster(fixtureId).stream()
                .map(FixtureListedPlayer::getPlayerId)
                .toList();
        // 자동 명단이 비었으면 확인할 선수가 없어 끝낸다. 관리자가 확정한 경기는 명단이 비어도 odds 확인까지 진행한다.
        if (playerIdList.isEmpty() && !fixture.isManualRosterConfirmed()) {
            return false;
        }

        List<Player> playerList = playerRepository.findAllById(playerIdList);
        LocalDate from = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        // synchronize가 소속을 확정하지 못한 선수 ID를 채운다. 비어 있지 않으면 5분 뒤 재확인 후보다.
        Set<Long> failedPlayerIdSet = new LinkedHashSet<>();
        if (!playerList.isEmpty()) {
            try {
                synchronize(playerList, from, from.plusDays(UPCOMING_DAYS), failedPlayerIdSet);
            } catch (ApiFootballRequestLimitException exception) {
                pauseForRequestLimit(exception);
                return false;
            }
        }

        // 동기화가 경기를 지우거나 상태를 바꿨을 수 있으므로 odds를 받기 전에 다시 읽는다.
        Fixture currentFixture = fixtureRepository.findById(fixtureId).orElse(null);
        if (currentFixture == null || currentFixture.getStatus() != FixtureStatus.SCHEDULED) {
            return false;
        }

        // 이미 동결됐으면 다시 조회하지 않는다. 받지 못해도 경기는 그대로 두고 관리자 로그만 남긴다.
        OddsFetchResult oddsFetchResult = currentFixture.getOddsSnapshottedAt() != null
                ? OddsFetchResult.RECEIVED
                : fetchAndSnapshotOdds(currentFixture);
        if (oddsFetchResult != OddsFetchResult.RECEIVED) {
            adminAlertService.alert(
                    "Preflight odds unavailable. fixtureId={}, result={}",
                    fixtureId, oddsFetchResult);
        }

        if (failedPlayerIdSet.isEmpty()) {
            return false;
        }

        // 5분 뒤가 킥오프에 닿으면 더 예약하지 않고 사람이 확인할 문제로 남긴다.
        if (!currentFixture.getKickoffAt().isAfter(clock.instant().plus(PREFLIGHT_RETRY_DELAY))) {
            adminAlertService.alert(
                    "Preflight player affiliation unresolved near kickoff. fixtureId={}, playerIds={}",
                    fixtureId, failedPlayerIdSet);
            return false;
        }
        return true;
    }

    /*
        Manual
     */

    /**
     * <h4>관리자가 입력한 API 경기를 예정 상태로 등록한다.</h4>
     *
     * <p>공통 검증 후 {@code provider = API_FOOTBALL}인 경기로 저장하고,
     * 킥오프 30분 전 사전 확인을 예약한다.</p>
     *
     * {@inheritDoc}
     *
     * <p>현재 운영 코드에서 부르는 곳은 없다(테스트만).
     * 관리자 REST는 {@link #registerFixture(ApiFootballFixtureRegisterRequest)}를 쓴다.</p>
     */
    @Override
    @Transactional
    public long registerFixture(FixtureDraft draft) {
        // 공통 경기 계약과 API 폴링 대상이 될 미래 킥오프를 검증한다.
        validateDraft(draft);
        if (!draft.kickoffAt().isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        // 알려진 API 경기를 폴링 전 상태인 SCHEDULED로 등록한다. odds는 킥오프 30분 전 recheckFixture에서 받는다.
        Fixture fixture = fixtureSaveService.register(
                sourceKey(), draft, draft.kickoffAt(), Optional.empty(), null);
        eventPublisher.publishEvent(new FixtureScheduleChangedEvent(
                fixture.getId(), fixture.getKickoffAt()));
        return fixture.getId();
    }

    /**
     * <h4>관리자가 경기 번호와 초기 명단으로 API-Football 경기를 등록한다.</h4>
     *
     * <p><strong>기존 경기</strong><br>
     * 저장된 경기 행을 잠근 뒤 그대로 사용한다. 진행 상태와 이미 처리한 결과는 바꾸지 않는다.<br>
     * 다만 종료 처리된 경기는 전체 명단을 교체하지 않고 별도의 선수별 보완 경로에 맡긴다.</p>
     *
     * <p><strong>새 경기</strong><br>
     * {@link ApiFootballFixtureProvider#fetchByIds(List)}로 공식 경기 정보를 조회한다.<br>
     * 경기와 초기 명단을 한 트랜잭션에서 저장하므로 폴링은 완성된 명단이 커밋된 뒤에만 경기를 볼 수 있다.</p>
     *
     * <p>킥오프가 지났어도 {@code API_FOOTBALL / SCHEDULED}로 등록한다.<br>
     * 실제 LIVE·FT 처리는 다음 기존 폴링 회차가 담당한다.</p>
     *
     * <p><strong>호출하는 곳</strong><br>
     * {@code AdminFixtureController.registerApiFootballFixture}({@code POST /api/admin/fixtures/register/api}).</p>
     *
     * @param request API-Football 경기 번호와 초기 배당 대상 명단
     * @return 새로 등록했거나 기존에 존재하던 fixture ID
     */
    @Transactional
    public long registerFixture(ApiFootballFixtureRegisterRequest request) {
        // 외부 API를 호출하기 전에 경기 번호와 초기 명단의 기본 모양을 검증한다.
        validateRegisterRequest(request);

        // 같은 정본 경기 번호가 있으면 상태와 처리 결과를 유지한 채 해당 경기 명단만 확정한다.
        Fixture fixture = null;
        Optional<Fixture> existingFixtureOptional =
                fixtureRepository.findByExternalFixtureId(request.externalFixtureId());

        if (existingFixtureOptional.isPresent()) {
            Fixture existingFixture = existingFixtureOptional.get();
            Optional<Fixture> lockedFixtureOptional =
                    fixtureRepository.findWithLockById(existingFixture.getId());
            if (lockedFixtureOptional.isEmpty()) {
                throw new BusinessException(ErrorCode.FIXTURE_NOT_FOUND);
            }
            fixture = lockedFixtureOptional.get();
        }

        if (fixture != null) {
            rejectCompletedFixture(fixture);
            fixtureRosterService.registerManual(
                    fixture.getId(), createInitialRoster(request, fixture));
            return fixture.getId();
        }

        // 없는 경기는 공식 응답에서 대진·대회·팀 번호·킥오프를 가져온다.
        FixtureSnapshot snapshot = Optional.ofNullable(fixtureProvider
                        .fetchByIds(List.of(request.externalFixtureId()))
                        .get(request.externalFixtureId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_FIXTURE));
        FixtureDraft draft = toFixtureDraft(snapshot);

        // SCHEDULED 경기와 전체 초기 명단을 함께 저장해 폴링에 불완전한 경기 행을 노출하지 않는다.
        fixture = fixtureSaveService.register(
                PROVIDER, draft, snapshot.kickoffAt(), Optional.empty(), null);
        fixtureRosterService.registerManual(
                fixture.getId(), createInitialRoster(request, fixture));
        eventPublisher.publishEvent(new FixtureScheduleChangedEvent(
                fixture.getId(), fixture.getKickoffAt()));
        return fixture.getId();
    }

    /*
        PRIVATE
     */

    /**
     * 상장 또는 거래정지 상태이며 외부 선수 번호가 있는 자동 추적 대상을 읽는다.
     * <p>
     * <b>호출하는 곳</b> — {@link #syncUpcoming}.
     *
     * @return 외부 선수 번호·내부 ID 순서가 고정된 추적 선수 목록
     */
    private List<Player> findTrackedPlayers() {
        return playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(
                        List.of(PlayerStatus.LISTED, PlayerStatus.SUSPENDED)).stream()
                .filter(player -> player.getExternalPlayerId() != null)
                .toList();
    }

    /**
     * 관리자 경기 등록 요청에 경기 번호와 한 명 이상의 초기 선수가 있는지 검사한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #registerFixture(ApiFootballFixtureRegisterRequest)}(외부 API를 부르기 전).
     */
    private void validateRegisterRequest(ApiFootballFixtureRegisterRequest request) {
        if (request == null
                || request.externalFixtureId() == null
                || request.externalFixtureId().isBlank()
                || request.playerList() == null
                || request.playerList().isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
    }

    /**
     * 이미 종료 처리된 경기의 전체 명단 교체를 막고 선수별 보완 경로에 남긴다.
     * <p>
     * <b>호출하는 곳</b> — {@link #registerFixture(ApiFootballFixtureRegisterRequest)}(같은 경기 번호가 이미 있을 때).
     * 보완은 {@code FixtureSettlementService.supplementPlayer}가 맡는다.
     */
    private void rejectCompletedFixture(Fixture fixture) {
        if (fixture.getStatus() == FixtureStatus.FINISHED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_HELD
                || fixture.getStatus() == FixtureStatus.SETTLED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_CANCELED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
    }

    /**
     * 관리자 선택을 경기의 실제 홈·원정 팀 번호가 붙은 공통 명단 형식으로 바꾼다.
     * <p>
     * <b>호출하는 곳</b> — {@link #registerFixture(ApiFootballFixtureRegisterRequest)}(기존 경기·새 경기 모두).
     * 결과는 {@code FixtureRosterService.registerManual}로 넘어가 관리자 확정 명단이 된다.
     */
    private List<RosterEntry> createInitialRoster(
            ApiFootballFixtureRegisterRequest request,
            Fixture fixture
    ) {
        return request.playerList().stream()
                .map(selection -> {
                    if (selection == null || selection.teamSide() == null) {
                        throw new BusinessException(ErrorCode.INVALID_FIXTURE);
                    }
                    Long externalTeamId = switch (selection.teamSide()) {
                        case HOME -> fixture.getHomeExternalTeamId();
                        case AWAY -> fixture.getAwayExternalTeamId();
                    };
                    if (externalTeamId == null) {
                        throw new BusinessException(ErrorCode.INVALID_FIXTURE);
                    }
                    return new RosterEntry(
                            selection.externalPlayerId(), externalTeamId, selection.teamSide());
                })
                .toList();
    }

    /**
     * <h4>선수 목록 하나를 동기화하고 다음 재시도 대상을 갱신한다.</h4>
     *
     * <p><strong>일일 요청 한도 소진</strong><br>
     * 응답 본문의 {@code errors.requests}가 발생하면 이번 선수 목록 전체를 보류한다.<br>
     * 외부 요청은 다음 UTC 0시에 다시 시작한다.</p>
     *
     * <p><strong>그 밖의 실패</strong><br>
     * 이번 선수 목록을 보관하고 다음 30분 재시도 회차에서 다시 처리한다.</p>
     *
     * <p><strong>호출하는 곳</strong><br>
     * {@link #syncUpcoming}(전체 추적 선수), {@link #retryPendingPlayers}(실패했던 선수만).</p>
     *
     * @param playerList 소속·일정을 확인할 선수
     * @param from 조회 시작 UTC 날짜
     * @param to 조회 종료 UTC 날짜
     * @return 새로 생성됐거나 킥오프·상태가 바뀐 경기 수. 예외로 끝나면 0
     */
    private int synchronizeTask(List<Player> playerList, LocalDate from, LocalDate to) {
        // 이번에 시도한 선수 전원. 성공하면 재시도 목록에서 빼고 실패분만 넣으며, 통째로 실패하면 전원을 다시 넣는다.
        Set<Long> attemptedPlayerIdSet = playerList.stream()
                .map(Player::getId)
                .collect(Collectors.toSet());
        Set<Long> failedPlayerIdSet = new LinkedHashSet<>();

        try {
            int changedFixtureCount = synchronize(
                    playerList, from, to, failedPlayerIdSet);
            pendingPlayerIdSet.removeAll(attemptedPlayerIdSet);
            pendingPlayerIdSet.addAll(failedPlayerIdSet);
            return changedFixtureCount;
        } catch (ApiFootballRequestLimitException exception) {
            pendingPlayerIdSet.addAll(attemptedPlayerIdSet);
            pauseForRequestLimit(exception);
            return 0;
        } catch (RuntimeException exception) {
            pendingPlayerIdSet.addAll(attemptedPlayerIdSet);
            log.error("API-Football synchronization task failed. playerIds={}",
                    attemptedPlayerIdSet, exception);
            return 0;
        }
    }

    /**
     * <h4>API 경기 하나의 1X2 배당률을 자동으로 조회한다.</h4>
     *
     * <p>라이브 폴링에서 FT가 확인됐는데 배당률이 없을 때 호출한다.<br>
     * 킥오프 30분 전 확인에서 사용한 것과 같은 API 조회 메서드를 다시 실행한다.</p>
     *
     * <p>한도 중지 중이거나 경기가 없으면 호출 없이 {@code ERROR}, 이미 동결됐으면 {@code RECEIVED}다.</p>
     *
     * @param fixtureId 배당을 동결할 내부 경기 ID
     * @return 배당을 받았는지, 모든 공급자가 비었는지, 예외가 발생했는지
     */
    OddsFetchResult fetchAndSnapshotOdds(long fixtureId) {
        if (requestLimitPaused.get()) {
            return OddsFetchResult.ERROR;
        }
        Fixture fixture = fixtureRepository.findById(fixtureId).orElse(null);
        if (fixture == null) {
            return OddsFetchResult.ERROR;
        }
        if (fixture.getOddsSnapshottedAt() != null) {
            return OddsFetchResult.RECEIVED;
        }
        return fetchAndSnapshotOdds(fixture);
    }

    /**
     * <h4>등록된 자동 조회 구현을 호출해 받은 배당률을 경기 행에 동결한다.</h4>
     *
     * <p><strong>현재 실제 조회 구현</strong><br>
     * {@link com.dfkef.footballstock.feed.provider.ApiFootballFixtureOddsProvider}만
     * 외부 API를 호출한다.<br>
     * 수기·리플레이 배당률은 각 경기 등록 경로에서 직접 저장한다.<br>
     * Elo 계산은 아직 자동 조회를 구현하지 않아 빈 값을 반환한다.</p>
     *
     * <p><strong>결과 구분</strong><br>
     * API-Football이 값을 반환하면 {@code RECEIVED}다.<br>
     * 정상 응답했지만 배당률이 없으면 {@code ALL_EMPTY}다.<br>
     * 조회 또는 저장 중 예외가 발생하면 {@code ERROR}다.</p>
     *
     * <p><strong>호출하는 곳</strong><br>
     * {@link #recheckFixture}(30분 전), {@link #fetchAndSnapshotOdds(long)}(FT 복구).<br>
     * 요청 한도 예외면 {@link #pauseForRequestLimit}도 함께 부른다.</p>
     */
    private OddsFetchResult fetchAndSnapshotOdds(Fixture fixture) {
        try {
            for (FixtureOddsProvider oddsProvider : oddsProviderList) {
                Optional<OddsQuote> odds = oddsProvider.fetchPreKickoff(fixture);
                if (odds.isPresent()) {
                    fixtureSaveService.snapshotOdds(
                            fixture.getId(), odds.get(), oddsProvider.providerKey());
                    return OddsFetchResult.RECEIVED;
                }
            }
            return OddsFetchResult.ALL_EMPTY;
        } catch (RuntimeException exception) {
            if (isRequestLimitException(exception)) {
                pauseForRequestLimit(exception);
            }
            log.error("Fixture odds lookup failed. fixtureId={}",
                    fixture.getId(), exception);
            return OddsFetchResult.ERROR;
        }
    }

    /**
     * 다음 UTC 0시까지 API-Football 외부 요청을 중지한 상태인지 반환한다.
     * <p>
     * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler.pollLiveFixtures}(회차 시작), {@code FixtureSettlementService.finalCheck}(API 경기 마지막 확인 전).
     * 플래그는 {@link #syncUpcomingAtMidnight}가 푼다.
     */
    boolean isRequestLimitPaused() {
        return requestLimitPaused.get();
    }

    /**
     * 요청 한도 중지를 한 번만 설정하고 관리자 확인 로그도 최초 한 번만 남긴다.
     * <p>
     * <b>호출하는 곳</b> — 이 클래스의 동기화·odds 조회, {@code LiveEventPollingScheduler}, {@code FixtureSettlementService}가
     * {@code ApiFootballRequestLimitException}을 잡았을 때.
     *
     * @param exception 한도 소진을 알린 예외(관리자 로그에 함께 남긴다)
     */
    void pauseForRequestLimit(RuntimeException exception) {
        if (requestLimitPaused.compareAndSet(false, true)) {
            adminAlertService.alert(
                    "API-Football request limit exceeded; requests paused until next UTC midnight.",
                    exception);
        }
    }

    /**
     * 응답 본문의 {@code errors.requests}가 알린 일일 요청 한도 소진인지 판별한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #fetchAndSnapshotOdds(Fixture)}(odds 조회 예외 분류).
     */
    private boolean isRequestLimitException(RuntimeException exception) {
        return exception instanceof ApiFootballRequestLimitException;
    }

    /**
     * <h4>선수 소속 후보 조회부터 지원 경기 저장까지 실행한다.</h4>
     *
     * <p><strong>외부 API 호출</strong><br>
     * 요청 제한을 지키기 위해 선수와 팀을 순차적으로 조회한다.</p>
     *
     * <p><strong>DB 변경</strong><br>
     * 선수 또는 경기 단위의 짧은 트랜잭션으로 나눈다.<br>
     * 한 건의 실패가 이미 처리한 다른 선수와 경기까지 되돌리지 않게 한다.</p>
     *
     * <p><strong>호출하는 곳</strong><br>
     * {@link #synchronizeTask}(전체·재시도), {@link #recheckFixture}(30분 전 사전 확인).</p>
     *
     * <p><strong>단계</strong></p>
     * <ol>
     *     <li>최신 Opta 묶음과 지원 정규리그 분류를 회차 시작에 고정</li>
     *     <li>선수별 소속 후보 팀 조회({@code /players/squads})</li>
     *     <li>경기 일정과 무관하게 공통 판정으로 현재 클럽 확정({@link ApiFootballListingDataProvider#fetchCurrentClub})</li>
     *     <li>선수 행에 현재 소속·프로필 반영 후 지원 일정 조회. 확인 성공 시 예정 경기 명단 재정리({@link #updateScheduledFixtureRosters})</li>
     *     <li>현재 클럽이 뛰는 경기를 명단과 함께 저장·갱신({@link #upsertFixture})</li>
     * </ol>
     *
     * @param playerList 소속과 일정을 확인할 내부 선수 목록
     * @param from 조회 시작 UTC 날짜
     * @param to 조회 종료 UTC 날짜
     * @param failedPlayerIdSet 소속 확인 또는 일정 조회를 재시도할 선수 ID를 받을 집합
     * @return 새로 생성됐거나 킥오프·상태가 변경된 경기 수
     */
    private int synchronize(
            List<Player> playerList,
            LocalDate from,
            LocalDate to,
            Set<Long> failedPlayerIdSet
    ) {
        if (playerList.isEmpty()) {
            return 0;
        }

        /*
            1단계: 이번 회차에서 사용할 최신 Opta 묶음과 지원 정규리그를 고정한다.
            자료 준비가 실패하면 모든 선수를 재확인 대상으로 남기고 기존 프로필과 명단을 보존한다.
        */
        CurrentClubSnapshot currentClubSnapshot;
        try {
            currentClubSnapshot = listingDataProvider.loadCurrentClubSnapshot();
        } catch (ApiFootballRequestLimitException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            playerList.forEach(player -> failedPlayerIdSet.add(player.getId()));
            log.error("Current club catalog preparation failed; profiles and rosters remain unchanged", exception);
            return 0;
        }

        /*
            2단계: 경기 일정과 무관하게 현재 클럽을 확정한다.

            - /players/squads 후보에서 국가대표를 제외하고 현재 참가 정규리그를 확인한다.
            - fetchCurrentClub 공통 판정으로 해당 선수의 소속팀을 확정한다.
            - 최종적으로 매핑해서 assignmentMap<PlayerID, {팀정보/APIPlayerID,...}>에 저장
            - 같은 팀의 현재 리그 조회 Map은 이번 회차 안에서만 재사용한다.
            - 팀 명단(squadPlayerIdsByTeam)도 회차 안에서만 재사용해 같은 팀을 두 번 조회하지 않는다.
            - 판정 시작 때 읽은 기존 소속을 observedTeamIds에 남긴다.
                -> 자동 판정이 못 정하면 그 기존 소속이 검증된 후보일 때만 유지한다.
                -> 3단계에서 저장 직전 다시 비교해, 그 사이 관리자가 바꾼 소속을 덮어쓰지 않는다.
        */

        // playerId로 팀 정보/APIplayerID 등 가져오는 map
        Map<Long, PlayerAssignment> assignmentMap = new LinkedHashMap<>();
        Map<Long, List<Long>> currentLeagueIdsByTeam = new LinkedHashMap<>();
        Map<Long, Set<Long>> squadPlayerIdsByTeam = new LinkedHashMap<>();
        Map<Long, Long> observedTeamIds = new LinkedHashMap<>();
        for (Player player : playerList) {
            try {
                observedTeamIds.put(player.getId(), player.getExternalTeamId());
                TeamCandidate selectedTeam = listingDataProvider.fetchCurrentClub(
                        player.getExternalPlayerId(), currentClubSnapshot, currentLeagueIdsByTeam,
                        squadPlayerIdsByTeam, observedTeamIds.get(player.getId()));
                assignmentMap.put(player.getId(), new PlayerAssignment(
                        player.getId(), player.getExternalPlayerId(), selectedTeam));
            } catch (ApiFootballRequestLimitException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                failedPlayerIdSet.add(player.getId());
                log.error("Player current club confirmation failed. playerId={}", player.getId(), exception);
            }
        }

        /*
            3단계: 확정한 소속과 표시용 프로필을 선수 행에 반영한다.

            - 선수 행을 잠근 뒤, 2단계에서 읽은 소속과 지금 소속이 같을 때만 바꾼다.
            - 다르면 판정 도중 관리자가 현재 클럽을 바꾼 것이므로 실패로 남기고 다음 회차에 다시 확인한다.
        */
        for (PlayerAssignment assignment : List.copyOf(assignmentMap.values())) {
            try {
                Long currentLeagueId = listingDataProvider.resolveCurrentLeagueId(
                        assignment.team().externalTeamId(), currentClubSnapshot, currentLeagueIdsByTeam);
                transactionTemplate.executeWithoutResult(status -> {
                    Player player = playerRepository.findWithLockById(assignment.playerId())
                            .orElseThrow(() -> new IllegalStateException("Player disappeared during club confirmation"));

                    // 판정 시작 때 읽은 소속과 지금 소속이 다르면 저장하지 않는다.
                    if (!java.util.Objects.equals(
                            observedTeamIds.get(assignment.playerId()),
                            player.getExternalTeamId())) {
                        throw new IllegalStateException("Player club changed during confirmation. playerId=" + assignment.playerId());
                    }

                    log.info("Player current club synchronized. playerId={}, previousTeamId={}, teamId={}, currentLeagueId={}",
                            assignment.playerId(),
                            player.getExternalTeamId(),
                            assignment.team().externalTeamId(),
                            currentLeagueId);
                    updateTeamCurrentLeague(assignment.team().externalTeamId(), currentLeagueId);
                    player.updateCurrentProfile(
                            assignment.team().externalTeamId(),
                            assignment.team().teamName(),
                            assignment.team().position(),
                            assignment.team().photoUrl());
                });
            } catch (ApiFootballRequestLimitException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                failedPlayerIdSet.add(assignment.playerId());
                assignmentMap.remove(assignment.playerId());
                log.error("Player profile synchronization failed. playerId={}", assignment.playerId(), exception);
            }
        }

        /*
            4단계: 확정한 클럽은 중복을 제거한 뒤 팀별 향후 일정을 한 번씩 조회한다.

            - DB에서 지원되는 대회 목록을 Set으로 가지고 옴 (supportedCompetitionIdSet)
                -> 근데 이건 많이 바뀌지 않는 정보인데 굳이 DB에서 계속 접근해서 가져오는게 너무 비효율적.
                   차라리 따로 메서드 그리고 static set으로 가지고 있다가
                   Admin이 Opta CSV(API의 teamID와 매핑) 재업로드 or 서버 재기동 시
                   해당 메서드 실행해서 static set을 업데이트하는게 좋아보임
            - 선수들의 확정한 클럽 정보를 중복 없이 Set으로 담아둠 (candidateTeamIdSet)
            - 소속 팀 Set 내 존재하는 값들을 이용하여 해당 팀들의 일주일 간 경기를 가져옴
                -> filter: 지원되는 대회 목록 Set 안에 값이 있어야 함
            - 종합해서 fixtureListMap<TeamID, FixtureList>로 만듦
        */
        Set<Long> supportedCompetitionIdSet = competitionClassificationRepository.findAll().stream()
                .map(CompetitionClassification::getApiFootballLeagueId)
                .collect(Collectors.toSet());
        Set<Long> candidateTeamIdSet = assignmentMap.values().stream()
                .map(assignment -> assignment.team().externalTeamId())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<Long, List<FixtureSnapshot>> fixtureListMap = new LinkedHashMap<>();
        Set<Long> failedTeamIdSet = new LinkedHashSet<>();
        for(long externalTeamId : candidateTeamIdSet) {
            try {
                List<FixtureSnapshot> supportedFixtureList = fixtureProvider
                        .fetchUpcomingByTeam(externalTeamId, from, to).stream()
                        .filter(snapshot -> supportedCompetitionIdSet
                                .contains(snapshot.externalCompetitionId()))
                        .toList();
                fixtureListMap.put(externalTeamId, supportedFixtureList);
            } catch (ApiFootballRequestLimitException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                failedTeamIdSet.add(externalTeamId);
                log.error("Team fixture synchronization failed after retries. externalTeamId={}",
                        externalTeamId, exception);
            }
        }

        assignmentMap.values().stream()
                .filter(assignment -> failedTeamIdSet.contains(assignment.team().externalTeamId()))
                .forEach(assignment -> failedPlayerIdSet.add(assignment.playerId()));

        // 기존 예정 경기 명단도 새 소속 기준으로 고쳐 이적 전 팀 경기를 계속 추적하지 않는다.
        // 일정·소속 확인이 실패한 회차에는 기존 명단과 경기를 삭제하지 않는다.
        if (failedPlayerIdSet.isEmpty()) {
            updateScheduledFixtureRosters();
        }

        /*
            5단계: 현재 클럽이 홈·원정으로 들어간 지원 경기만 명단과 함께 저장한다.
        */
        // 외부 팀 번호 → 그 팀으로 확정된 선수들. 경기별 홈·원정 명단을 만들 때 쓴다.
        Map<Long, List<PlayerAssignment>> assignmentListMap = assignmentMap.values().stream()
                .collect(Collectors.groupingBy(
                        assignment -> assignment.team().externalTeamId(),
                        LinkedHashMap::new,
                        Collectors.toList()));

        // 외부 경기 번호 → 경기. 두 팀 모두 추적 중이면 같은 경기가 두 번 나오므로 번호로 중복을 없앤다.
        Map<String, FixtureSnapshot> snapshotMap = new LinkedHashMap<>();
        assignmentListMap.keySet().forEach(teamId -> fixtureListMap
                .getOrDefault(teamId, List.of())
                .forEach(snapshot ->
                        snapshotMap.put(snapshot.externalFixtureId(), snapshot)));

        int changedFixtureCount = 0;
        for (FixtureSnapshot snapshot : snapshotMap.values()) {
            List<RosterEntry> rosterEntryList = rosterEntries(
                    snapshot, assignmentListMap);
            Boolean changed = transactionTemplate.execute(status ->
                    upsertFixture(snapshot, rosterEntryList));
            if (Boolean.TRUE.equals(changed)) {
                changedFixtureCount++;
            }
        }
        return changedFixtureCount;
    }

    /** 선수 프로필과 같은 트랜잭션에서 확인된 팀 정규리그를 저장한다. 미확인 값은 덮어쓰지 않는다. 호출: {@link #synchronize} 3단계. */
    private void updateTeamCurrentLeague(long externalTeamId, Long currentLeagueId) {
        if (currentLeagueId == null) {
            return;
        }

        // 현재 팀이 과거 시즌 카탈로그에 없으면 기존 팀 조회로 필요한 정보를 채운다.
        Team team = teamRepository.findById(externalTeamId).orElseGet(() -> {
            TeamInfo teamInfo = listingDataProvider.fetchTeam(externalTeamId);
            return teamRepository.save(Team.builder()
                    .apiFootballTeamId(teamInfo.apiFootballTeamId())
                    .name(teamInfo.name())
                    .logoImgUrl(teamInfo.logoImgUrl())
                    .national(teamInfo.national())
                    .build());
        });
        team.updateCurrentLeague(currentLeagueId);
    }

    /**
     * 이미 저장된 예정 경기의 명단을 선수의 최신 소속 팀 기준으로 다시 만든다.
     * <p>
     * 명단에 남은 선수가 한 명도 없으면 더 이상 추적할 이유가 없는 예정 경기만 삭제한다.
     * LIVE 이후 상태는 경기 진행 데이터가 있으므로 이 정리 대상에 포함하지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@link #synchronize} 4단계(소속 갱신과 일정 조회가 성공한 뒤).
     * 경기마다 따로 트랜잭션을 열고 행을 잠근 뒤 상태를 다시 확인한다.
     * 경기를 지우면 {@code FixtureScheduleChangedEvent}를 발행해 사전 확인 예약도 취소되게 한다.
     */
    private void updateScheduledFixtureRosters() {
        fixtureRepository
                .findByProviderAndStatusOrderByKickoffAtAscIdAsc(PROVIDER, FixtureStatus.SCHEDULED)
                .forEach(fixture -> transactionTemplate.executeWithoutResult(status -> {
                    Fixture currentFixture = fixtureRepository.findWithLockById(fixture.getId()).orElse(null);
                    // 그런 경기가 없거나, status가 SCHEDULED가 아니면 쓰루
                    if (currentFixture == null || currentFixture.getStatus() != FixtureStatus.SCHEDULED) {
                        return;
                    }
                    // 관리자가 확정한 명단은 자동 소속 비교로 교체하거나 경기를 삭제하지 않는다.
                    if (currentFixture.isManualRosterConfirmed()) {
                        return;
                    }

                    List<Long> playerIdList = fixtureRosterService.findRoster(fixture.getId()).stream()
                            .map(FixtureListedPlayer::getPlayerId)
                            .toList();
                    if (playerIdList.isEmpty()) {
                        return;
                    }

                    // 명단 선수의 최신 소속이 이 경기 홈·원정 팀이면 남기고, 둘 다 아니면(이적) 뺀다.
                    List<RosterEntry> rosterEntryList = playerRepository
                            .findAllById(playerIdList).stream()
                            .map(player -> rosterEntryFor(currentFixture, player))
                            .filter(java.util.Objects::nonNull)
                            .toList();
                    if (!rosterEntryList.isEmpty()) {
                        fixtureRosterService.replaceRoster(fixture.getId(), rosterEntryList);
                        return;
                    }

                    // 남은 추적 선수가 없으면 명단을 비우고 예정 경기 자체를 지운다.
                    fixtureRosterService.replaceRoster(fixture.getId(), List.of());
                    fixtureRepository.delete(currentFixture);
                    eventPublisher.publishEvent(new FixtureScheduleChangedEvent(
                            fixture.getId(), fixture.getKickoffAt()));
                    log.info("Untracked API-Football fixture removed. fixtureId={}", fixture.getId());
                }));
    }

    /**
     * 외부 경기 번호를 기준으로 경기와 추적 선수 명단을 생성하거나 갱신한다.
     * <p>
     * 상태·킥오프가 바뀌면 트랜잭션 커밋 뒤 30분 전 예약을 다시 잡을 수 있도록
     * {@link FixtureScheduleChangedEvent}를 발행한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #synchronize} 5단계(경기마다 트랜잭션 하나).
     * 이미 종료·정산 쪽 상태인 경기는 건드리지 않고 {@code false}를 돌려주며, 관리자가 명단을 확정한 경기는 명단을 교체하지 않는다.
     *
     * @param snapshot 외부 API에서 정규화한 경기 한 건
     * @param rosterEntryList 해당 경기에서 추적할 상장 선수 명단
     * @return 경기 생성 또는 킥오프·상태 변경이 있었으면 {@code true}
     */
    private boolean upsertFixture(
            FixtureSnapshot snapshot,
            List<RosterEntry> rosterEntryList
    ) {
        Fixture fixture = fixtureRepository.findByExternalFixtureId(snapshot.externalFixtureId())
                .orElse(null);
        boolean created = fixture == null;
        if (!created) {
            // 수동 명단 저장과 같은 경기 행 잠금을 사용해 확인 직후의 자동 교체를 막는다.
            fixture = fixtureRepository.findWithLockById(fixture.getId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));
            if (fixture.getStatus() == FixtureStatus.FINISHED
                    || fixture.getStatus() == FixtureStatus.SETTLEMENT_HELD
                    || fixture.getStatus() == FixtureStatus.SETTLED
                    || fixture.getStatus() == FixtureStatus.SETTLEMENT_CANCELED) {
                return false;
            }
        }
        if (created) {
            /*
                새 경기는 공통 저장 컴포넌트로 SCHEDULED 등록한다. 외부 상태가 LIVE·VOID여도
                아래 applyPolledStatus가 SCHEDULED에서 그 상태로 옮기므로 결과는 같다.
            */
            FixtureDraft draft = toFixtureDraft(snapshot);
            fixture = fixtureSaveService.register(
                    PROVIDER, draft, snapshot.kickoffAt(), Optional.empty(), null);
        }

        FixtureStatus previousStatus = fixture.getStatus();
        boolean kickoffChanged = fixture.updateFromApi(
                snapshot.externalCompetitionId(), snapshot.competition(),
                snapshot.homeExternalTeamId(), snapshot.homeTeam(),
                snapshot.awayExternalTeamId(), snapshot.awayTeam(),
                snapshot.kickoffAt());
        applyPolledStatus(fixture, snapshot.status());
        fixture = fixtureRepository.save(fixture);
        if (!fixture.isManualRosterConfirmed()) {
            fixtureRosterService.replaceRoster(fixture.getId(), rosterEntryList);
        }

        boolean changed = created || kickoffChanged || previousStatus != fixture.getStatus();
        if (changed) {
            eventPublisher.publishEvent(new FixtureScheduleChangedEvent(
                    fixture.getId(), fixture.getKickoffAt()));
        }
        return changed;
    }

    /** 관리자 API 등록과 일정 동기화가 같은 경기 메타 변환을 사용한다. */
    private FixtureDraft toFixtureDraft(FixtureSnapshot snapshot) {
        return new FixtureDraft(snapshot.externalFixtureId(), snapshot.competition(),
                snapshot.homeTeam(), snapshot.awayTeam(), snapshot.kickoffAt(),
                snapshot.externalCompetitionId(), snapshot.homeExternalTeamId(), snapshot.awayExternalTeamId());
    }

    /**
     * 일정 동기화에서 확인한 외부 상태를 아직 정산 전인 경기의 도메인 상태에 반영한다.
     * <p>
     * 정산 단계에 들어간 경기는 일정 재조회가 과거 상태로 되돌리지 못하게 그대로 둔다.
     * <p>
     * <b>분기</b> — API가 {@code SCHEDULED}·{@code LIVE}를 알리면 {@code VOID}였던 경기를 먼저 {@code SCHEDULED}로 복구한다.
     * API {@code LIVE}는 odds가 동결된 경기만 {@code LIVE}로 올린다(없으면 {@code SCHEDULED}로 두고 라이브 폴링이 다시 본다).
     * API {@code VOID}면 예정·진행 경기를 {@code VOID}로 바꾼다. API {@code FINISHED}는 여기서 반영하지 않고 라이브 폴링의 FT 처리에 맡긴다.
     * <b>호출하는 곳</b> — {@link #upsertFixture}.
     *
     * @param fixture 변경할 내부 경기
     * @param status 외부 API에서 확인한 경기 상태
     */
    private void applyPolledStatus(Fixture fixture, FixtureStatus status) {
        if (fixture.getStatus() == FixtureStatus.FINISHED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_HELD
                || fixture.getStatus() == FixtureStatus.SETTLED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_CANCELED) {
            return;
        }
        if (status == FixtureStatus.SCHEDULED && fixture.getStatus() == FixtureStatus.VOID) {
            fixture.restoreScheduled();
            return;
        }
        if (status == FixtureStatus.LIVE && fixture.getStatus() == FixtureStatus.VOID) {
            fixture.restoreScheduled();
        }
        if (status == FixtureStatus.LIVE
                && fixture.getStatus() == FixtureStatus.SCHEDULED
                && fixture.getOddsSnapshottedAt() != null) {
            fixture.markLive();
            return;
        }
        if (status == FixtureStatus.VOID
                && (fixture.getStatus() == FixtureStatus.SCHEDULED
                || fixture.getStatus() == FixtureStatus.LIVE)) {
            fixture.markVoid();
        }
    }

    /**
     * 한 경기의 홈·원정 팀에 소속된 상장 선수만 자동 추적 명단으로 만든다.
     * <p>
     * 팀별 선수 목록은 앞 단계에서 확정한 소속 결과를 재사용한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #synchronize} 5단계.
     *
     * @param snapshot 명단을 만들 외부 경기
     * @param assignmentListMap 외부 팀 번호별 확정 선수 목록
     * @return 홈·원정 방향이 붙은 추적 선수 명단
     */
    private List<RosterEntry> rosterEntries(
            FixtureSnapshot snapshot,
            Map<Long, List<PlayerAssignment>> assignmentListMap
    ) {
        List<RosterEntry> rosterEntryList = new ArrayList<>();
        assignmentListMap.getOrDefault(snapshot.homeExternalTeamId(), List.of())
                .forEach(assignment -> rosterEntryList.add(new RosterEntry(
                        assignment.externalPlayerId(), snapshot.homeExternalTeamId(), MatchSide.HOME)));
        assignmentListMap.getOrDefault(snapshot.awayExternalTeamId(), List.of())
                .forEach(assignment -> rosterEntryList.add(new RosterEntry(
                        assignment.externalPlayerId(), snapshot.awayExternalTeamId(), MatchSide.AWAY)));
        return List.copyOf(rosterEntryList);
    }

    /**
     * 선수의 최신 외부 팀 번호를 기존 경기의 홈·원정 팀과 비교해 명단 한 행으로 바꾼다.
     * <p>
     * 어느 팀에도 속하지 않거나 외부 번호가 없으면 이 경기에서 제외하도록 {@code null}을 반환한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #updateScheduledFixtureRosters}.
     *
     * @param fixture 기존에 저장된 예정 경기
     * @param player 최신 소속이 반영된 선수
     * @return 해당 경기 명단 행 또는 대상이 아니면 {@code null}
     */
    private RosterEntry rosterEntryFor(Fixture fixture, Player player) {
        if (player.getExternalPlayerId() == null || player.getExternalTeamId() == null) {
            return null;
        }

        // 홈경기면 홈경기 표시
        if (player.getExternalTeamId().equals(fixture.getHomeExternalTeamId())) {
            return new RosterEntry(
                    player.getExternalPlayerId(), player.getExternalTeamId(), MatchSide.HOME);
        }

        // 원정경기면 원정경기 표시
        if (player.getExternalTeamId().equals(fixture.getAwayExternalTeamId())) {
            return new RosterEntry(
                    player.getExternalPlayerId(), player.getExternalTeamId(), MatchSide.AWAY);
        }
        return null;
    }

    /**
     * <h4>배당률 조회 결과</h4>
     *
     * <ul>
     *     <li>{@code RECEIVED}: 한 공급자에서 값을 받아 경기 행까지 동결했다.</li>
     *     <li>{@code ALL_EMPTY}: 모든 공급자가 정상 응답했지만 제공할 값이 없었다.</li>
     *     <li>{@code ERROR}: 공급자 호출이나 저장 중 예외가 발생했다.</li>
     * </ul>
     *
     * <p><strong>쓰는 곳</strong><br>
     * {@link #recheckFixture}(받지 못하면 관리자 로그),
     * {@code LiveEventPollingScheduler.pollFixture}({@code ALL_EMPTY}면 관리자 로그 뒤 FT 진행, {@code ERROR}면 이번 회차 FT를 미룸).</p>
     */
    enum OddsFetchResult {
        RECEIVED,
        ALL_EMPTY,
        ERROR
    }
}
