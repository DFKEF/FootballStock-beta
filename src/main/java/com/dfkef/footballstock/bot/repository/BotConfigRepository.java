package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.domain.BotStrategyType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 봇 설정 저장소.
 * <p>
 * <b>호출하는 곳</b> — {@code BotEngine}(활성 봇 조회, 은퇴 저장), {@code BotSetupService}(상장 때 일괄 저장),
 * {@code LeaderboardService}({@code findAllById}로 시장조성 봇 판정).
 */
public interface BotConfigRepository extends JpaRepository<BotConfig, Long> {

    /**
     * 관리자 페이지에 필요한 회원·선수를 함께 읽으며 검색·담당 선수·전략·상태 조건을 적용한다.
     * 조건 값이 {@code null}이면 그 조건은 적용하지 않는다. 호출: {@code AdminMemberService.getBots}.
     */
    @Query(value = """
            select bot from BotConfig bot join fetch bot.member member join fetch bot.player player
            where (:q is null or lower(member.email) like lower(concat('%', :q, '%'))
                or lower(member.nickname) like lower(concat('%', :q, '%')))
              and (:playerId is null or player.id = :playerId)
              and (:strategy is null or bot.strategy = :strategy)
              and (:status is null or bot.status = :status)
            """, countQuery = """
            select count(bot) from BotConfig bot join bot.member member
            where (:q is null or lower(member.email) like lower(concat('%', :q, '%'))
                or lower(member.nickname) like lower(concat('%', :q, '%')))
              and (:playerId is null or bot.player.id = :playerId)
              and (:strategy is null or bot.strategy = :strategy)
              and (:status is null or bot.status = :status)
            """)
    Page<BotConfig> findAdminBots(
            @Param("q") String q, @Param("playerId") Long playerId,
            @Param("strategy") BotStrategyType strategy,
            @Param("status") BotLifecycleStatus status, Pageable pageable);
    /**
     * 기존 기간 전환은 은퇴 봇도 포함한 종목별 안정적인 순서로 한 번 배정한다.
     * <b>호출하는 곳</b> — {@code BotOrderService.initializeBotOrderManagement}(모멘텀 봇에 SHORT·MEDIUM·LONG을 ID 순으로 배정).
     */
    @Query("select bot from BotConfig bot join fetch bot.player join fetch bot.member where bot.player.id = :playerId order by bot.botId asc")
    List<BotConfig> findByPlayerIdOrderByBotIdAsc(long playerId);

    /**
     * 선수와 회원을 fetch join해 지정 상태의 봇을 결정적인 ID 순서로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}({@code ACTIVE}로 조회). fetch join이라 순회 중 선수·회원 지연 로딩이 일어나지 않는다.
     *
     * @param status 조회할 봇 생명주기 상태
     * @return 선수·회원이 함께 로딩된 봇 설정 목록
     */
    @Query("""
            select botConfig
            from BotConfig botConfig
            join fetch botConfig.player
            join fetch botConfig.member
            where botConfig.status = :status
            order by botConfig.botId asc
            """)
    List<BotConfig> findAllByStatusOrderByBotIdAsc(@Param("status") BotLifecycleStatus status);
}
