package com.dfkef.footballstock.bot.engine;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

class BotConfigurationFlowTest {

    @Test
    void engineOwnsDeterministicFetchJoinedBotConfigLoading() throws NoSuchMethodException {
        Method findAllByStatus = BotConfigRepository.class.getDeclaredMethod(
                "findAllByStatusOrderByBotIdAsc",
                BotLifecycleStatus.class
        );
        Query query = findAllByStatus.getAnnotation(Query.class);
        String jpql = query.value().replaceAll("\\s+", " ");

        assertAll(
                () -> assertTrue(Arrays.stream(BotEngine.class.getDeclaredFields())
                        .anyMatch(field -> field.getType() == BotConfigRepository.class)),
                () -> assertNotNull(BotContextFactory.class.getDeclaredMethod(
                        "loadTickSnapshot", List.class)),
                () -> assertNotNull(BotContextFactory.class.getDeclaredMethod(
                        "create", BotConfig.class, TickSnapshot.class)),
                () -> assertTrue(jpql.contains("join fetch botConfig.player")),
                () -> assertTrue(jpql.contains("join fetch botConfig.member")),
                () -> assertTrue(jpql.contains("order by botConfig.botId asc"))
        );
    }
}
