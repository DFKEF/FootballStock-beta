package com.dfkef.footballstock.player.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import com.dfkef.footballstock.player.domain.ListingStatAction;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ListingRequestTest {

    @ParameterizedTest
    @EnumSource(ListingStatAction.class)
    void preservesStatDecisionInJsonRoundTrip(ListingStatAction action) {
        JsonMapper mapper = JsonMapper.builder().build();
        ListingRequest request = mapper.readValue("""
                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                 "team":"Team","position":"FW","marketValueEurK":505,
                 "statDecisions":[{"seasonYear":2024,"teamId":50,"leagueId":39,"action":"%s"}]}
                """.formatted(action), ListingRequest.class);

        assertEquals(List.of(new ListingRequest.StatDecision(2024, 50L, 39L, action)), request.statDecisions());
        JsonNode response = mapper.readTree(mapper.writeValueAsString(request));
        assertEquals(2024, response.path("statDecisions").get(0).path("seasonYear").asInt());
        assertEquals(50L, response.path("statDecisions").get(0).path("teamId").asLong());
        assertEquals(39L, response.path("statDecisions").get(0).path("leagueId").asLong());
        assertEquals(action.name(), response.path("statDecisions").get(0).path("action").asString());
    }

    @Test
    void preservesSelectedTeamFromJson() {
        JsonMapper mapper = JsonMapper.builder().build();
        ListingRequest request = mapper.readValue("""
                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                 "team":"Team","position":"FW","marketValueEurK":505,"selectedTeamId":50}
                """, ListingRequest.class);

        assertEquals(50L, mapper.readTree(mapper.writeValueAsString(request))
                .path("selectedTeamId").asLong());
    }

    @Test
    void serializesBodyValueInKWithoutOldMField() {
        ListingRequest request = new ListingRequest(276L, "Player", "photo", "Team", "FW", 505);
        JsonMapper mapper = JsonMapper.builder().build();

        JsonNode response = mapper.readTree(mapper.writeValueAsString(request));

        assertEquals(505, response.path("marketValueEurK").asInt());
        assertFalse(response.has("marketValueEurM"));
    }

    @ParameterizedTest
    @ValueSource(ints = {9, 0, -1})
    void rejectsBodyValueBelowTenK(int marketValueEurK) {
        ListingRequest request = new ListingRequest(
                276L, "Player", "photo", "Team", "FW", marketValueEurK);

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertFalse(factory.getValidator().validate(request).isEmpty());
        }
    }

    @Test
    void acceptsMinimumTenK() {
        ListingRequest request = new ListingRequest(276L, "Player", "photo", "Team", "FW", 10);

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertTrue(factory.getValidator().validate(request).isEmpty());
        }
    }

}
