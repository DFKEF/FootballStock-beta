package com.dfkef.footballstock.player.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** 거래 정지 사유 보완은 최초 정지 시각을 바꾸지 않으며 재개하면 정보를 비운다. */
class PlayerTradingStatusTest {

    @Test
    void preservesInitialStopTimeAndClearsOnResume() {
        Player player = Player.builder().status(PlayerStatus.LISTED).build();
        Instant firstStop = Instant.parse("2026-10-06T00:00:00Z");
        player.changeTradingStatus(PlayerStatus.SUSPENDED, "자료 수집 불가", firstStop);
        player.changeTradingStatus(PlayerStatus.SUSPENDED, "자료 확인 필요", firstStop.plusSeconds(60));

        assertEquals(firstStop, player.getTradingStoppedAt());
        assertEquals("자료 확인 필요", player.getTradingStopReason());

        player.changeTradingStatus(PlayerStatus.LISTED, null, firstStop.plusSeconds(120));
        assertEquals(PlayerStatus.LISTED, player.getStatus());
        assertNull(player.getTradingStoppedAt());
        assertNull(player.getTradingStopReason());
    }
}
