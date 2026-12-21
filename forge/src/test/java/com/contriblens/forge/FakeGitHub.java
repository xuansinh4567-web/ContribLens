package com.contriblens.forge;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Server GitHub giả trong test: trả nội dung đã đăng ký theo đường dẫn (kèm query), ghi lại các header nhận được.
 * Viết bằng {@link ServerSocket} (I/O chặn), mỗi kết nối một yêu cầu, để không cần {@code Selector} của NIO.
 */
final class FakeGitHub implements AutoCloseable {

    record Reply(int status, String body, Map<String, String> headers) {
    }

    final Map<String, Reply> routes = new LinkedHashMap<>();
    final List<String> seen = new ArrayList<>();
    final List<String> authorizations = new ArrayList<>();
    private final ServerSocket server;
    private final Thread thread;

    FakeGitHub() throws IOException {
        server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        thread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    handle(s);
                } catch (IOException e) {
                    // server đã đóng, hoặc client ngắt giữa chừng
                }
            }
        }, "fake-github");
        thread.setDaemon(true);
        thread.start();
    }

    private void handle(Socket s) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        String line = in.readLine();
        if (line == null) {
            return;
        }
        String key = line.split(" ")[1];
        Map<String, String> headers = new LinkedHashMap<>();
        for (String h = in.readLine(); h != null && !h.isEmpty(); h = in.readLine()) {
            int i = h.indexOf(':');
            headers.put(h.substring(0, i).strip().toLowerCase(Locale.ROOT), h.substring(i + 1).strip());
        }
        synchronized (this) {
            seen.add(key);
            authorizations.add(headers.get("authorization"));
        }
        Reply r = routes.getOrDefault(key, new Reply(404, "{\"message\":\"Not Found\"}", Map.of()));
        StringBuilder head = new StringBuilder();
        byte[] body;
        String etag = r.headers().get("ETag");
        if (etag != null && etag.equals(headers.get("if-none-match"))) {
            head.append("HTTP/1.1 304 Not Modified\r\n");
            body = new byte[0];
        } else {
            head.append("HTTP/1.1 ").append(r.status()).append(" X\r\n");
            r.headers().forEach((k, v) -> head.append(k).append(": ").append(v.replace("{base}", base().toString())).append("\r\n"));
            body = r.body().getBytes(StandardCharsets.UTF_8);
            head.append("Content-Type: application/json\r\n");
        }
        head.append("Content-Length: ").append(body.length).append("\r\nConnection: close\r\n\r\n");
        OutputStream out = s.getOutputStream();
        out.write(head.toString().getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    URI base() {
        return URI.create("http://127.0.0.1:" + server.getLocalPort());
    }

    FakeGitHub json(String path, String body, String... headers) {
        return status(path, 200, body, headers);
    }

    FakeGitHub status(String path, int status, String body, String... headers) {
        Map<String, String> h = new LinkedHashMap<>();
        for (int i = 0; i + 1 < headers.length; i += 2) {
            h.put(headers[i], headers[i + 1]);
        }
        routes.put(path, new Reply(status, body, h));
        return this;
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
