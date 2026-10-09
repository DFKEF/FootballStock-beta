package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.io.TempDir;

class CsvTableTest {

    @TempDir
    Path tempDir;

    @Test
    void readsBomQuotesBooleansAndMilliValues() throws Exception {
        Path csv = tempDir.resolve("table.csv");
        Files.writeString(csv, "\uFEFFid,name,supported,rating\n"
                + "39,\"Premier, \"\"League\"\"\",true,92.3315\n");

        CsvTable.Row row = CsvTable.read(csv).getFirst();

        assertEquals(39L, row.positiveLong("id"));
        assertEquals("Premier, \"League\"", row.required("name"));
        assertEquals(true, row.requiredBoolean("supported"));
        assertEquals(92_332L, row.milli("rating"));
    }

    @Test
    void rejectsDuplicateHeaders() throws Exception {
        Path csv = tempDir.resolve("duplicate.csv");
        Files.writeString(csv, "id,id\n1,2\n");

        assertThrows(IllegalStateException.class, () -> CsvTable.read(csv));
    }
    @ParameterizedTest
    @ValueSource(strings = {"column", "quote", "boolean", "positive", "missing"})
    void rejectsInvalidRowsWithFileAndLine(String variant) throws Exception {
        Path csv = tempDir.resolve("invalid.csv");
        String text = switch (variant) {
            case "column" -> "id,name\n39\n";
            case "quote" -> "id,name\n39,\"open\n";
            case "boolean" -> "supported\nperhaps\n";
            case "positive" -> "id\n0\n";
            default -> "id\n39\n";
        };
        Files.writeString(csv, text);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> {
            var rows = CsvTable.read(csv);
            switch (variant) {
                case "boolean" -> rows.getFirst().requiredBoolean("supported");
                case "positive" -> rows.getFirst().positiveLong("id");
                case "missing" -> rows.getFirst().required("name");
                default -> { }
            }
        });
        assertTrue(failure.getMessage().contains(csv.toString()));
        assertTrue(failure.getMessage().contains(":2"));
    }

}
