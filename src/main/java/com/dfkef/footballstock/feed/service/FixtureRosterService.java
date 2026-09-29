package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.feed.dto.AdminFixtureResponse;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 전 소스 공통 깔때기 — 경기 하나의 배당 대상 상장 선수 명단을
 * {@code fixture_listed_player}에 적재한다.
 * <p>
 * {@link StatIngestService}가 스탯의 깔때기인 것과 같은 자리다. 소스마다 명단을 얻는
 * 시점만 다르고(API 경기는 현재 소속 팀과 일정을 대조할 때, 리플레이는 픽스처 JSON의
 * {@code stats} 명단, 수기는 관리자 입력), 저장 모양과 상장 종목 조회는 여기서 공통으로 처리한다.
 * <p>
 * <b>호출하는 곳</b>
 * <ul>
 *   <li>{@code registerManual}: {@code AdminManualFeedController.registerFixtureRoster}, {@code APIbasedSyncService.registerFixture}(관리자 API 경기 등록)</li>
 *   <li>{@code register}: {@code ReplayBasedSyncService.prepareFromFixtureFile}</li>
 *   <li>{@code replaceRoster}: {@code APIbasedSyncService}(일정 동기화 {@code upsertFixture}, 예정 경기 명단 재정리)</li>
 *   <li>{@code findRoster}: {@code StatIngestService}, {@code EventIngestService.onFullTime}, {@code APIbasedSyncService}</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FixtureRosterService {

    private final FixtureListedPlayerRepository fixtureListedPlayerRepository;
    private final FixtureRepository fixtureRepository;
    private final PlayerRepository playerRepository;

    /**
     * 관리자가 선택한 선수만 경기 명단으로 교체하고 수동 확인을 완료한다.
     *
     * <p>경기 행을 먼저 잠근 뒤 검증·삭제·저장·확정을 같은 트랜잭션에서 처리한다.
     * 요청의 {@link RosterEntry#externalTeamId()} 값은 사용하지 않고 홈·원정 선택에
     * 대응하는 경기의 팀 번호를 저장한다.</p>
     *
     * <p>미상장 선수가 한 명이라도 있으면 전체를 거절한다({@code PLAYER_NOT_FOUND}).
     * 빈 목록이면 기존 명단을 모두 지우고 확정만 한다.</p>
     *
     * @param fixtureId 내부 경기 ID
     * @param entryList 관리자가 선택한 선수 외부 번호와 홈·원정 구분
     */
    @Transactional
    public void registerManual(long fixtureId, List<RosterEntry> entryList) {
        // 경기 행을 잠가 명단 교체와 수동 확인 상태를 하나의 변경으로 묶는다.
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

        if (fixture.getStatus() == FixtureStatus.FINISHED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_HELD
                || fixture.getStatus() == FixtureStatus.SETTLED
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_CANCELED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        // 요청 전체를 먼저 검증해 일부 선수만 저장되는 상황을 막는다.
        List<Long> externalPlayerIdList = validateManualEntryList(entryList);
        // 외부 선수 번호 → 내부 선수 ID. 개수가 요청과 다르면 미상장 선수가 섞인 것이다.
        Map<Long, Long> playerIdMap = playerRepository.findByExternalPlayerIdIn(externalPlayerIdList)
                .stream()
                .collect(Collectors.toMap(Player::getExternalPlayerId, Player::getId));
        if (playerIdMap.size() != externalPlayerIdList.size()) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
        }

        // 홈·원정 선택을 경기의 실제 팀 번호로 바꿔 저장할 전체 명단을 만든다.
        List<FixtureListedPlayer> listedPlayerList = entryList.stream()
                .map(entry -> FixtureListedPlayer.builder()
                        .fixtureId(fixtureId)
                        .playerId(playerIdMap.get(entry.externalPlayerId()))
                        .teamSide(entry.teamSide())
                        .externalTeamId(resolveExternalTeamId(fixture, entry))
                        .build())
                .toList();

        // 요청에서 제외된 기존 선수를 먼저 지운 뒤 선택된 명단만 저장한다.
        fixtureListedPlayerRepository.deleteByFixtureId(fixtureId);
        // 같은 (fixtureId, playerId) 행을 새로 저장하기 전에 삭제를 DB에 먼저 반영한다.
        fixtureListedPlayerRepository.flush();
        fixtureListedPlayerRepository.saveAll(listedPlayerList);

        // 명단 교체가 끝난 같은 트랜잭션에서 관리자 확인을 기록한다.
        fixture.confirmManualRoster();
        log.info("Manual fixture roster replaced. fixtureId={}, listed={}",
                fixtureId, listedPlayerList.size());
    }

    /**
     * 경기 하나의 배당 대상 명단을 저장한다.
     *
     * @param fixtureId 내부 경기 ID — 이미 등록된 경기라 호출부가 알고 넘긴다
     * @param entryList 소스가 정규화해 넘긴 그 경기의 대상 선수 명단
     */
    @Transactional
    public void register(long fixtureId, List<RosterEntry> entryList) {

        /*
            1단계: provider 쪽 선수 번호를 상장 종목으로 옮긴다.
                  미상장 선수는 배당 대상이 아니라 여기서 빠진다. 스탯 경로와 같은 원칙이다
         */
        List<Long> externalPlayerIdList = entryList.stream()
                .map(RosterEntry::externalPlayerId)
                .distinct()
                .toList();

        // 외부 선수 번호 → 내부 선수 ID. 미상장 선수는 이 Map에 없어 아래 filter에서 빠진다.
        Map<Long, Long> playerIdMap = playerRepository.findByExternalPlayerIdIn(externalPlayerIdList)
                .stream()
                .collect(Collectors.toMap(Player::getExternalPlayerId, Player::getId));

        /*
            2단계: 명단 행으로 변환한다.
                  teamSide를 여기서 박제해 두어야 결장 행도 홈·원정 w 중 어느 쪽인지 고를 수 있다
         */
        List<FixtureListedPlayer> listedPlayerList = entryList.stream()
                .filter(entry -> playerIdMap.containsKey(entry.externalPlayerId()))
                .map(entry -> FixtureListedPlayer.builder()
                        .fixtureId(fixtureId)
                        .playerId(playerIdMap.get(entry.externalPlayerId()))
                        .teamSide(entry.teamSide())
                        .externalTeamId(entry.externalTeamId())
                        .build())
                .toList();

        /*
            3단계: 저장한다.
                  (fixtureId, playerId)가 복합 PK라 같은 경기를 다시 등록해도 같은 행을 덮는다
         */
        fixtureListedPlayerRepository.saveAll(listedPlayerList);
        log.info("Fixture roster registered. fixtureId={}, listed={}, received={}",
                fixtureId, listedPlayerList.size(), entryList.size());
    }

    /**
     * 자동 일정 재동기화 결과로 경기의 전체 대상 명단을 교체한다.
     * 기존 명단에 남은 이적 선수가 배당 대상이 되지 않도록 삭제 후 다시 저장한다.
     * 호출자는 경기 행을 먼저 잠그고 현재 상태와 수동 명단 확정 여부를 다시 확인해야 한다.
     *
     * @param fixtureId 명단을 교체할 내부 경기 ID
     * @param entryList 현재 소속 기준으로 다시 계산한 전체 대상 선수
     */
    @Transactional
    public void replaceRoster(long fixtureId, List<RosterEntry> entryList) {
        fixtureListedPlayerRepository.deleteByFixtureId(fixtureId);
        register(fixtureId, entryList);
    }

    /**
     * 경기의 배당 대상 명단을 선수 ID 오름차순으로 조회한다.
     *
     * @param fixtureId 내부 경기 ID
     * @return 결장 처리와 정산 순서가 고정된 대상 명단
     */
    @Transactional(readOnly = true)
    public List<FixtureListedPlayer> findRoster(long fixtureId) {
        return fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(fixtureId);
    }

    /** 관리자 화면에 경기 명단의 선수 이름과 외부 번호를 함께 제공한다. */
    @Transactional(readOnly = true)
    public List<AdminFixtureResponse.RosterPlayer> findRosterDetails(long fixtureId) {
        if (!fixtureRepository.existsById(fixtureId)) {
            throw new BusinessException(ErrorCode.FIXTURE_NOT_FOUND);
        }

        // 명단과 선수 표시 정보를 각각 한 번에 읽는다.
        List<FixtureListedPlayer> roster = findRoster(fixtureId);
        List<Long> playerIds = roster.stream().map(FixtureListedPlayer::getPlayerId).toList();
        Map<Long, Player> players = playerRepository.findAllById(playerIds).stream()
                .collect(Collectors.toMap(Player::getId, player -> player));

        // 명단에서 확정한 홈·원정과 당시 팀 번호를 유지한다.
        return roster.stream().map(entry -> {
            Player player = players.get(entry.getPlayerId());
            if (player == null) {
                throw new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
            }
            return new AdminFixtureResponse.RosterPlayer(
                    player.getId(), player.getExternalPlayerId(), player.getName(),
                    entry.getTeamSide(), entry.getExternalTeamId());
        }).toList();
    }

    /*
        PRIVATE
     */

    /**
     * 수동 명단의 빈 항목·홈원정 누락·선수 중복을 검사한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #registerManual}(삭제·저장 전에 요청 전체를 먼저 검사).
     *
     * @param entryList 관리자가 보낸 명단
     * @return 요청 순서 그대로의 외부 선수 번호 목록
     */
    private List<Long> validateManualEntryList(List<RosterEntry> entryList) {
        if (entryList == null) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        HashSet<Long> externalPlayerIdSet = new HashSet<>();
        for (RosterEntry entry : entryList) {
            if (entry == null
                    || entry.teamSide() == null
                    || !externalPlayerIdSet.add(entry.externalPlayerId())) {
                throw new BusinessException(ErrorCode.INVALID_FIXTURE);
            }
        }

        return entryList.stream()
                .map(RosterEntry::externalPlayerId)
                .toList();
    }

    /**
     * 홈·원정 선택에 대응하는 경기의 외부 팀 번호를 반환한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #registerManual}. 경기에 그 쪽 팀 번호가 비어 있으면 {@code INVALID_FIXTURE}로 거절한다.
     */
    private long resolveExternalTeamId(Fixture fixture, RosterEntry entry) {
        Long externalTeamId = switch (entry.teamSide()) {
            case HOME -> fixture.getHomeExternalTeamId();
            case AWAY -> fixture.getAwayExternalTeamId();
        };
        if (externalTeamId == null) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        return externalTeamId;
    }

}
