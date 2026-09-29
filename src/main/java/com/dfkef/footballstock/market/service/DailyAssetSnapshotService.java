package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.repository.MemberDailyAssetSnapshotRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원별 예약 포함 총자산을 UTC 하루 마감 값으로 적재한다.
 * <p>
 * <b>왜 있나</b> — 리더보드 일일 수익률의 기준값(전날 마감 총자산)과 자산 추이 화면의 재료를 남기기 위해서다(D18).
 * <b>읽는 곳</b> — {@code LeaderboardService}, {@code WalletService}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DailyAssetSnapshotService {

    private final MemberRepository memberRepository;
    private final PortfolioValuationService portfolioValuationService;
    private final MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository;
    private final Clock clock;

    /**
     * 직전 UTC 날짜의 회원별 총자산을 한 행씩 추가한다.
     * 사람과 봇을 모두 적재하고, 같은 날짜에 이미 적재된 회원의 값은 갱신하지 않는다.
     */
    @Scheduled(cron = "0 0 0 * * *", zone = "UTC")
    @Transactional
    public void snapshotPreviousDay() {
        // 자정 직후 실행되므로 지금 총자산을 방금 끝난 전날의 마감 값으로 기록한다.
        LocalDate snapshotDate = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
                .minusDays(1);

        // 재실행되어도 이미 마감한 회원의 과거 값은 바꾸지 않는다.
        Set<Long> snapshottedMemberIdSet =
                memberDailyAssetSnapshotRepository.findMemberIdSetBySnapshotDate(snapshotDate);
        List<Member> memberList = memberRepository.findAll();

        // 총자산 평가는 회원마다 DB 조회가 필요하므로 현재 트랜잭션 스레드에서 순차 처리한다.
        List<MemberDailyAssetSnapshot> snapshotList = memberList.stream()
                .filter(member -> !snapshottedMemberIdSet.contains(member.getId()))
                .map(member -> MemberDailyAssetSnapshot.create(
                        member.getId(),
                        snapshotDate,
                        portfolioValuationService.totalAssetUnit(member.getId())))
                .toList();

        memberDailyAssetSnapshotRepository.saveAll(snapshotList);
        log.info("Daily asset snapshots saved. snapshotDate={}, snapshotCount={}",
                snapshotDate, snapshotList.size());
    }
}
