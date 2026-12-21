package com.contriblens.cli;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HtmlReportTest {

    @Test
    void groupsFilesByTheParserThatReadsThem() {
        assertEquals("Java", HtmlReport.language("src/main/java/A.java"));
        assertEquals("JavaScript", HtmlReport.language("web/src/App.jsx"));
        assertEquals("TypeScript", HtmlReport.language("web/src/App.tsx"));
        assertEquals("CSS", HtmlReport.language("web/src/app.css"));
        assertEquals("SQL", HtmlReport.language("db/V1__init.SQL"));
        assertEquals("Python", HtmlReport.language("tools/gen.py"));
        assertEquals(".xyz", HtmlReport.language("tools/gen.xyz"), "đuôi lạ hiện nguyên đuôi");
        assertEquals("(không có đuôi)", HtmlReport.language("bin/run"));
        assertEquals("(không có đuôi)", HtmlReport.language("web/.eslintrc"));
    }
}
