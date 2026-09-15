package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ReplayFixtureFileReaderTest {

    private final ReplayFixtureFileRepository replayFixtureFileRepository =
            mock(ReplayFixtureFileRepository.class);
    private final ReplayFixtureFileReader fixtureFileReader =
            new ReplayFixtureFileReader(new ObjectMapper(), replayFixtureFileRepository);

    @Test
    void readsReplayFixture() {
        when(replayFixtureFileRepository.findByFileName("1208037.json"))
                .thenReturn(Optional.of(ReplayFixtureFile.builder()
                        .fileName("1208037.json")
                        .content("{\"externalFixtureId\": \"1208037\"}")
                        .uploadedAt(Instant.parse("2026-08-13T12:00:00Z"))
                        .build()));

        assertEquals(
                "1208037",
                fixtureFileReader.read("1208037.json")
                        .path("externalFixtureId")
                        .asString()
        );
    }

    @Test
    void rejectsMissingStoredFixture() {
        when(replayFixtureFileRepository.findByFileName("1208037.json"))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> fixtureFileReader.read("1208037.json")
        );
    }
}
