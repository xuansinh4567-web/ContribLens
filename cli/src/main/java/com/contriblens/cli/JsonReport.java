package com.contriblens.cli;

import com.contriblens.core.analysis.AnalysisReport;
import com.contriblens.core.analysis.MemberSummary;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Ghi toàn bộ kết quả ra JSON để công cụ khác (hoặc giai đoạn sau của ContribLens) đọc lại. */
final class JsonReport {

    /** Gốc của file JSON. */
    record Document(String tool, String toolVersion, List<MemberSummary> summary, AnalysisReport report,
                    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    com.contriblens.process.ProcessReport process) {
    }

    static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private JsonReport() {
    }

    static void write(AnalysisReport report, List<MemberSummary> summary, Path file) throws IOException {
        write(report, summary, null, file);
    }

    static void write(AnalysisReport report, List<MemberSummary> summary, com.contriblens.process.ProcessReport process,
                      Path file) throws IOException {
        MAPPER.writeValue(file.toFile(), new Document("contriblens", Main.VERSION, summary, report, process));
    }
}
