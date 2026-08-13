package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 봇 설정 저장소. */
public interface BotConfigRepository extends JpaRepository<BotConfig, Long> {

    /** player와 member를 함께 로딩해 지정 상태의 봇을 botId 오름차순으로 조회한다. */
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
