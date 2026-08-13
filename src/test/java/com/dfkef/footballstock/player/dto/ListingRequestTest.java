package com.dfkef.footballstock.player.dto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ListingRequestTest {

    @Test
    @DisplayName("자동 상장 요청은 외부 선수 ID와 표시 정보·몸값만 받는다")
    void containsOnlyAutomaticListingInputs() {
        ListingRequest request = new ListingRequest(
                276L,
                "Erling Haaland",
                "https://media.api-sports.io/football/players/276.png",
                "Manchester City",
                "FW",
                200);

        assertEquals(276L, request.externalPlayerId());
        assertEquals("Erling Haaland", request.name());
        assertEquals("https://media.api-sports.io/football/players/276.png", request.photoUrl());
        assertEquals("Manchester City", request.team());
        assertEquals("FW", request.position());
        assertEquals(200, request.marketValueEurM());
        assertArrayEquals(
                new String[]{"externalPlayerId", "name", "photoUrl", "team", "position", "marketValueEurM"},
                Arrays.stream(ListingRequest.class.getRecordComponents())
                        .map(component -> component.getName())
                        .toArray(String[]::new));
    }
}
