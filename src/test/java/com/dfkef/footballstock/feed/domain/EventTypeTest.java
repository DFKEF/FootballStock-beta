package com.dfkef.footballstock.feed.domain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EventTypeTest {

    @Test
    @DisplayName("경기 8종과 뉴스 5종만 이벤트 타입으로 제공한다")
    void exposesEightMatchEventsAndFiveNewsEvents() {
        assertArrayEquals(new EventType[]{
                EventType.GOAL,
                EventType.ASSIST,
                EventType.YELLOW_CARD,
                EventType.RED_CARD,
                EventType.SUB_IN,
                EventType.SUB_OUT,
                EventType.VAR,
                EventType.VAR_CANCEL,
                EventType.TRANSFER_RUMOR,
                EventType.TRANSFER_CONFIRMED,
                EventType.INJURY,
                EventType.SUSPENSION,
                EventType.RETURN
        }, EventType.values());
    }
}
