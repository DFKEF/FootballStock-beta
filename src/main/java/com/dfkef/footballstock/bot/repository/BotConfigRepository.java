package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 봇 설정 저장소.
 * <p>
 * <b>호출하는 곳</b> — {@code BotEngine}(활성 봇 조회, 은퇴 저장), {@code BotProvisioningService}(상장 때 일괄 저장),
 * {@code LeaderboardService}({@code findAllById}로 시장조성 봇 판정).
 */
public interface BotConfigRepository extends JpaRepository<BotConfig, Long> {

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
