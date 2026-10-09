package com.dfkef.footballstock.feed.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class EventTypeTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = {"GOAL", "ASSIST", "YELLOW_CARD", "RED_CARD", "SUB_IN", "SUB_OUT", "VAR", "VAR_CANCEL",
            "TRANSFER_RUMOR", "TRANSFER_CONFIRMED", "INJURY", "SUSPENSION", "RETURN"})
    void readsSupportedEventTypesFromInputJson(String type) {
        NormalizedEvent event = mapper.readValue("""
                {"provider":"MANUAL","externalEventId":"event-1","eventType":"%s"}
                """.formatted(type), NormalizedEvent.class);
        assertEquals(type, event.eventType().name());
        assertEquals("event-1", event.externalEventId());
    }

    @Test
    void rejectsUnsupportedEventTypeInInputJson() {
        assertThrows(RuntimeException.class, () -> mapper.readValue("""
                {"provider":"MANUAL","externalEventId":"event-1","eventType":"UNSUPPORTED"}
                """, NormalizedEvent.class));
    }
}
