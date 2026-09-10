package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 봇 설정 저장소. */
public interface BotConfigRepository extends JpaRepository<BotConfig, Long> {

    /**
     * 선수와 회원을 fetch join해 지정 상태의 봇을 결정적인 ID 순서로 조회한다.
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
