package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CsvTableTest {

    @TempDir
    Path tempDir;

    @Test
    void readsBomQuotesBooleansAndMilliValues() throws Exception {
        Path csv = tempDir.resolve("table.csv");
        Files.writeString(csv, """
                \uFEFFid,name,supported,rating
                39,"Premier, League",true,92.3315
                """);

        CsvTable.Row row = CsvTable.read(csv).getFirst();

        assertEquals(39L, row.positiveLong("id"));
        assertEquals("Premier, League", row.required("name"));
        assertEquals(true, row.requiredBoolean("supported"));
        assertEquals(92_332L, row.milli("rating"));
    }

    @Test
    void rejectsDuplicateHeaders() throws Exception {
        Path csv = tempDir.resolve("duplicate.csv");
        Files.writeString(csv, "id,id\n1,2\n");

        assertThrows(IllegalStateException.class, () -> CsvTable.read(csv));
    }
}
