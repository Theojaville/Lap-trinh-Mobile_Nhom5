package com.prosumerchat.app.data.local.room;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Thẻ 7: câu CREATE TABLE trong MIGRATION_13_14 phải khớp schema Room v14 đã xuất. */
public class AppDatabaseSchemaTest {

    @Test
    public void migration13to14_tasksTableMatchesExportedSchema() throws Exception {
        File schema = new File("schemas/com.prosumerchat.app.data.local.room.AppDatabase/14.json");
        if (!schema.exists()) {
            schema = new File("app/schemas/com.prosumerchat.app.data.local.room.AppDatabase/14.json");
        }
        assertTrue("missing " + schema.getAbsolutePath(), schema.exists());
        String json = new String(Files.readAllBytes(schema.toPath()), StandardCharsets.UTF_8);
        String expected = AppDatabase.SQL_CREATE_TASKS.replace("`tasks`", "`${TABLE_NAME}`");
        assertTrue("SQL_CREATE_TASKS lệch với 14.json", json.contains("\"createSql\": \"" + expected + "\""));
        assertTrue(json.contains("\"version\": 14"));
    }
}
