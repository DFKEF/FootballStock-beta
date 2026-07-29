package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.BotConfig;
import org.springframework.data.jpa.repository.JpaRepository;

/** 봇 설정 저장소. */
public interface BotConfigRepository extends JpaRepository<BotConfig, Long> {
}
