package com.dfkef.footballstock.player.dto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ListingRequestTest {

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
