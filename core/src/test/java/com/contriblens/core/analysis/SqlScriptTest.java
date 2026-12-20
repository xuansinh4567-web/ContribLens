package com.contriblens.core.analysis;

import org.junit.jupiter.api.Test;

import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlScriptTest {

    private static String data(String sql) {
        BitSet b = SqlScript.dataLines(sql);
        return b.toString();
    }

    @Test
    void insertLinesAreDataAndDefinitionsAreCode() {
        String sql = """
                DROP TABLE IF EXISTS users;
                CREATE TABLE users (
                  id INT PRIMARY KEY,
                  name VARCHAR(50)
                );
                -- người dùng mẫu
                INSERT INTO users (id, name) VALUES
                  (1, 'An; Bình'),
                  (2, 'O''Brien'),
                  (3, 'It\\'s');
                ALTER TABLE users ADD email VARCHAR(100);
                """;
        assertEquals("{6, 7, 8, 9}", data(sql));
    }

    @Test
    void severalStatementsOnOneLine() {
        assertEquals("{0, 1}", data("INSERT INTO a VALUES (1); INSERT INTO a VALUES (2);\nINSERT INTO a VALUES (3);\n"));
        assertEquals("{1}", data("CREATE TABLE a (id INT); \nINSERT INTO a VALUES (1);\n"));
    }

    @Test
    void routineBodiesAreCode() {
        String mysql = """
                DELIMITER $$
                CREATE PROCEDURE add_log(IN msg TEXT)
                BEGIN
                  INSERT INTO logs (message) VALUES (msg);
                END$$
                DELIMITER ;
                INSERT INTO logs (message) VALUES ('start');
                """;
        assertEquals("{6}", data(mysql));

        String postgres = """
                CREATE OR REPLACE FUNCTION add_log(msg text) RETURNS void AS $$
                BEGIN
                  INSERT INTO logs (message) VALUES (msg);
                END;
                $$ LANGUAGE plpgsql;
                INSERT INTO logs (message) VALUES ('start');
                """;
        assertEquals("{5}", data(postgres));
    }

    @Test
    void sqlServerScriptsWithoutSemicolons() {
        String sql = """
                CREATE TABLE rooms (
                  id INT,
                  name NVARCHAR(50)
                )
                INSERT INTO rooms VALUES (1, N'Phòng 1')
                INSERT INTO rooms VALUES (2, N'Phòng 2')
                GO
                UPDATE rooms
                SET name = N'Phòng A'
                WHERE id = 1
                """;
        assertEquals("{4, 5}", data(sql));
    }

    @Test
    void insertWithoutSemicolonEndsAtNextStatement() {
        assertEquals("{0, 1}", data("INSERT INTO a VALUES\n  (1)\nCREATE TABLE b (id INT)\n"));
    }

    @Test
    void copyFromStdinRowsAreData() {
        String sql = """
                CREATE TABLE t (id int, name text);
                COPY t (id, name) FROM stdin;
                1\tAn
                2\tBình
                \\.
                ALTER TABLE t ADD c int;
                """;
        assertEquals("{1, 2, 3, 4}", data(sql));
    }

    @Test
    void seedFilesTreatEveryDataChangeAsData() {
        String sql = """
                ALTER TABLE users ADD bio TEXT;
                UPDATE users SET bio = 'Huấn luyện viên'
                WHERE id = 3;
                DELETE FROM logs;
                """;
        assertEquals("{}", data(sql));
        assertEquals("{1, 2, 3}", SqlScript.dataLines(sql, true).toString());
    }

    @Test
    void recognizesSeedFilesByName() {
        assertTrue(SqlScript.seedFile("db/migration/V31__seed_rich_timeline_dataset.sql"));
        assertTrue(SqlScript.seedFile("Backend/repair_seed_utf8.sql"));
        assertTrue(SqlScript.seedFile("Backend/test_data_extra.sql"));
        assertTrue(SqlScript.seedFile("src/main/resources/data.sql"));
        assertTrue(SqlScript.seedFile("db/seeds/001_users.sql"));
        assertFalse(SqlScript.seedFile("Backend/database_init.sql"));
        assertFalse(SqlScript.seedFile("db/migration/V1__initial_schema.sql"));
        assertFalse(SqlScript.seedFile("src/main/resources/schema.sql"));
    }

    @Test
    void commentOnlyLinesAreNotCounted() {
        SqlScript.Lines lines = SqlScript.lines("""
                -- ======
                /* phần 1
                   người dùng */
                INSERT INTO a VALUES
                  -- gói mới
                  (1, '-- không phải comment
                dòng 2 của chuỗi');
                CREATE TABLE b (id INT); -- ghi chú
                """, false);
        int[] classes = new int[8];
        for (int i = 0; i < classes.length; i++) {
            classes[i] = lines.classOf(i);
        }
        int c = SqlScript.CODE;
        int d = SqlScript.DATA_LINE;
        int s = SqlScript.SKIP;
        assertEquals(java.util.List.of(s, s, s, d, s, d, d, c),
                java.util.Arrays.stream(classes).boxed().toList());
    }

    @Test
    void replaceFunctionCallIsNotAStatement() {
        String sql = """
                UPDATE t SET name =
                REPLACE(name, 'a', 'b');
                REPLACE INTO t VALUES (1);
                """;
        assertEquals("{2}", data(sql));
    }
}
