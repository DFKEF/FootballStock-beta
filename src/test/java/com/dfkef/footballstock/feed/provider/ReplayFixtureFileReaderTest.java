package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ReplayFixtureFileReaderTest {

    private final ReplayFixtureFileReader fixtureFileReader =
            new ReplayFixtureFileReader(new ObjectMapper());

    @Test
    void readsReplayFixture() {
        assertEquals(
                "1208037",
                fixtureFileReader.read("fixture-with-odds.json")
                        .path("externalFixtureId")
                        .asString()
        );
    }

    @Test
    void rejectsPathTraversal() {
        assertThrows(
                IllegalArgumentException.class,
                () -> fixtureFileReader.read("../fixture-with-odds.json")
        );
    }
}
