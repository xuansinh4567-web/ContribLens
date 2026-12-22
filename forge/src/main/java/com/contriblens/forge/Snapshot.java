package com.contriblens.forge;

import com.fasterxml.jackson.core.JsonProcessingException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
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

    /** SHA-256 của dữ liệu, để hai báo cáo biết có dùng cùng dữ liệu GitHub hay không. */
    public static String sha256(ForgeData data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Json.MAPPER.writeValueAsBytes(data)));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static ForgeData read(Path file) throws IOException {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
            return Json.MAPPER.readValue(in, ForgeData.class);
        }
    }
}
