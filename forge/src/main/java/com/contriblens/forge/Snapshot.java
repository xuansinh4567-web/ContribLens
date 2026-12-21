package com.contriblens.forge;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Bản chụp dữ liệu GitHub đã dùng ({@code forge-snapshot.json.gz}), ghi cạnh báo cáo. */
public final class Snapshot {

    public static final String FILE = "forge-snapshot.json.gz";

    private Snapshot() {
    }

    public static void write(ForgeData data, Path file) throws IOException {
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
            Json.MAPPER.writerWithDefaultPrettyPrinter().writeValue(out, data);
        }
    }

    public static ForgeData read(Path file) throws IOException {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
            return Json.MAPPER.readValue(in, ForgeData.class);
        }
    }
}
