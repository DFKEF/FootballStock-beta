package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class StoredFixture1557406TimelineTest {

    private static final Path FIXTURE_DIRECTORY =
            Path.of("docs", "example_json", "Fixture", "1557406");
    private static final List<String> FILE_NAME_LIST = List.of(
            "51분.json", "56분.json", "57분.json", "62분.json", "64분.json",
            "66분.json", "69분.json", "FT.json", "배당 전.json");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("fixture 1557406의 저장된 JSON 9개를 명시된 경기 시간순으로 읽는다")
    void readsAllNineStoredSnapshotsInTimelineOrder() throws IOException {
        List<JsonNode> snapshotList = FILE_NAME_LIST.stream()
                .map(this::read)
                .toList();

        assertEquals(9, snapshotList.size());
        assertEquals("1557406", snapshotList.getFirst()
                .path("parameters").path("id").asString());
        List<Integer> elapsedMinuteList = snapshotList.subList(0, 7).stream()
                .map(snapshot -> snapshot.path("response").path(0)
                        .path("fixture").path("status").path("elapsed").asInt())
                .toList();
        assertEquals(List.of(51, 56, 57, 62, 64, 66, 69), elapsedMinuteList);
        assertTrue(snapshotList.subList(7, 9).stream().allMatch(snapshot ->
                snapshot.path("response").path(0).path("fixture")
                        .path("status").path("short").asString().equals("FT")));
    }

    @Test
    @DisplayName("Bergvall의 0분·0점 뒤 2분·6.55점 전환을 저장 원본에서 확인한다")
    void bergvallChangesFromAbsentZeroToPlayedRating() throws IOException {
        JsonNode minute64 = bergvallStatistics(read("64분.json"));
        JsonNode minute66 = bergvallStatistics(read("66분.json"));

        assertEquals(0, minute64.path("games").path("minutes").asInt());
        assertEquals("0", minute64.path("games").path("rating").asString());
        assertEquals(2, minute66.path("games").path("minutes").asInt());
        assertEquals("6.55", minute66.path("games").path("rating").asString());
    }

    private JsonNode read(String fileName) {
        try {
            return objectMapper.readTree(Files.readString(FIXTURE_DIRECTORY.resolve(fileName)));
        } catch (IOException exception) {
            throw new IllegalStateException("fixture snapshot read failed: " + fileName, exception);
        }
    }

    private JsonNode bergvallStatistics(JsonNode root) {
        return root.path("response").path(0).path("players").valueStream()
                .flatMap(team -> team.path("players").valueStream())
                .filter(player -> player.path("player").path("id").asLong() == 347316L)
                .map(player -> player.path("statistics").path(0))
                .findFirst()
                .orElseThrow();
    }
}
