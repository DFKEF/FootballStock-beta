package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshotId;
import com.dfkef.footballstock.market.dto.LeaderboardResponse;
import com.dfkef.footballstock.market.repository.MemberDailyAssetSnapshotRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 주기적으로 평가한 오늘 UTC 스냅샷에서 수익률·배당 순위를 조회한다(D18).
 * <p>
 * <b>계산</b> — 일일 수익률(bp) = (총자산 − 오늘 받은 SEED·DAILY_BONUS − 전날 마감 총자산)
 * × 10,000 ÷ 전날 마감 총자산(내림). 계산은 {@code DailyAssetSnapshotService}가 맡는다.
 * <p>
 * <b>제외</b> — 전날 마감값이 없는 회원, 시장조성 봇, 관리자는 평가 시 순위 대상에서 제외한다.
 * 방향성 봇은 {@code includeBots}로 넣고 뺀다.
 * <p>
 * <b>호출하는 곳</b> — {@code LeaderboardController}. 순위 요청에서 자산을 재평가하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class LeaderboardService {

    private final MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository;
    private final MemberRepository memberRepository;
    private final Clock clock;

    /** 수익률 기준·방향성 봇 포함으로 상위 50명을 조회한다. 현재 운영 코드에서 부르는 곳은 없다(테스트만). */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<LeaderboardResponse> getLeaderboard() {
        return getLeaderboard(LeaderboardMetric.RETURN, true);
    }

    /**
     * 날짜·참여 여부·역할을 먼저 거른 뒤 DB에서 선택한 지표의 상위 50명을 조회한다.
     * 시장조성 봇과 관리자는 항상 제외한다.
     *
     * @param metric 수익률·배당 정렬 기준
     * @param includeBots 방향성 봇 포함 여부
     * @return 선택한 지표 내림차순, 동률은 회원 ID 오름차순인 최대 50명
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<LeaderboardResponse> getLeaderboard(LeaderboardMetric metric, boolean includeBots) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);

        // 스냅샷에서 필터·정렬·50명 제한까지 끝낸다. 회원 정보를 먼저 조인하지 않는다.
        List<MemberDailyAssetSnapshot> snapshotList = findTopSnapshots(today, metric, includeBots);
        if (snapshotList.isEmpty()) {
            return List.of();
        }

        // 선정된 최대 50명의 표시 정보만 일괄 조회한다. findAllById의 반환 순서는 사용하지 않는다.
        List<Long> memberIdList = snapshotList.stream()
                .map(MemberDailyAssetSnapshot::getMemberId)
                .toList();
        Map<Long, Member> memberMap = memberRepository.findAllById(memberIdList).stream()
                .collect(Collectors.toMap(Member::getId, Function.identity()));

        // DB가 정한 순서를 유지하며 1부터 시작하는 표시 순위를 붙인다.
        return IntStream.range(0, snapshotList.size())
                .mapToObj(index -> toResponse(index + 1, snapshotList.get(index),
                        memberMap.get(snapshotList.get(index).getMemberId())))
                .toList();
    }

    /**
     * 같은 평가 묶음에서 인증 회원의 지표와 앞선 행 수를 읽는다. 상위 50명 밖도 조회할 수 있다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param metric 수익률·배당 정렬 기준
     * @param includeBots 방향성 봇 포함 여부
     * @return 인증 회원의 순위와 지표
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LeaderboardResponse getMyRanking(long memberId, LeaderboardMetric metric, boolean includeBots) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);

        // 내 행도 목록과 같은 날짜·참여·역할 조건을 적용한다.
        MemberDailyAssetSnapshot snapshot = memberDailyAssetSnapshotRepository
                .findById(new MemberDailyAssetSnapshotId(memberId, today))
                .filter(row -> row.isLeaderboardEligible()
                        && (includeBots || row.getMemberRole() == Role.USER))
                .orElseThrow(() -> new BusinessException(ErrorCode.LEADERBOARD_ENTRY_NOT_FOUND));

        // 선택한 지표가 높거나 동률에서 회원 ID가 앞선 행만 센다. 전체 목록은 읽지 않는다.
        long aheadCount = switch (metric) {
            case RETURN -> memberDailyAssetSnapshotRepository.countAheadByDailyReturn(
                    today, includeBots, Role.USER, snapshot.getDailyReturnBp(), memberId);
            case DIVIDEND -> memberDailyAssetSnapshotRepository.countAheadByDailyDividend(
                    today, includeBots, Role.USER, snapshot.getDailyDividendUnit(), memberId);
        };
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LEADERBOARD_ENTRY_NOT_FOUND));
        return toResponse(Math.toIntExact(Math.addExact(aheadCount, 1L)), snapshot, member);
    }

    /** 리더보드의 정렬 기준. */
    public enum LeaderboardMetric {
        RETURN,
        DIVIDEND
    }

    /*
        PRIVATE
     */

    /** 지표·봇 포함 여부에 맞는 Top50 파생 조회를 고른다. 호출: getLeaderboard. */
    private List<MemberDailyAssetSnapshot> findTopSnapshots(
            LocalDate today, LeaderboardMetric metric, boolean includeBots) {
        return switch (metric) {
            case RETURN -> includeBots
                    ? memberDailyAssetSnapshotRepository
                            .findTop50BySnapshotDateAndLeaderboardEligibleTrueOrderByDailyReturnBpDescMemberIdAsc(today)
                    : memberDailyAssetSnapshotRepository
                            .findTop50BySnapshotDateAndLeaderboardEligibleTrueAndMemberRoleOrderByDailyReturnBpDescMemberIdAsc(
                                    today, Role.USER);
            case DIVIDEND -> includeBots
                    ? memberDailyAssetSnapshotRepository
                            .findTop50BySnapshotDateAndLeaderboardEligibleTrueOrderByDailyDividendUnitDescMemberIdAsc(today)
                    : memberDailyAssetSnapshotRepository
                            .findTop50BySnapshotDateAndLeaderboardEligibleTrueAndMemberRoleOrderByDailyDividendUnitDescMemberIdAsc(
                                    today, Role.USER);
        };
    }

    /** 저장된 지표에 회원 표시 정보만 붙인다. 호출: getLeaderboard, getMyRanking. */
    private LeaderboardResponse toResponse(int rank, MemberDailyAssetSnapshot snapshot, Member member) {
        if (member == null) {
            throw new IllegalStateException("snapshot member not found. memberId=" + snapshot.getMemberId());
        }
        return new LeaderboardResponse(rank, snapshot.getMemberId(), member.getNickname(),
                snapshot.getMemberRole().name(), snapshot.getTotalAsset(),
                snapshot.getDailyReturnBp(), snapshot.getDailyDividendUnit(), snapshot.getEvaluatedAt());
    }
}
