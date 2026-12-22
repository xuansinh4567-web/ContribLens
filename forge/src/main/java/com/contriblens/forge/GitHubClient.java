package com.contriblens.forge;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client REST cho GitHub, tự viết để kiểm soát cache, phân trang và giới hạn tốc độ. Dùng {@link HttpURLConnection}
 * (I/O chặn) thay vì {@code java.net.http.HttpClient}: client mới cần {@code Selector} của NIO, mà trên một số máy
 * Windows selector không mở được (socket AF_UNIX trong thư mục tạm của người dùng bị từ chối).
 * Phản hồi được lưu theo URL kèm ETag; lần sau hỏi lại bằng {@code If-None-Match}, GitHub trả 304 nếu không đổi.
 * Ở chế độ ngoại tuyến chỉ đọc cache. Token chỉ nằm trong header {@code Authorization}, không bao giờ được ghi ra.
 */
public final class GitHubClient {

    /** Đồng hồ và cách chờ, thay được trong test. */
    public interface Clock {
        Instant now();

        void sleep(Duration d) throws InterruptedException;

        Clock SYSTEM = new Clock() {
            public Instant now() {
                return Instant.now();
            }

            public void sleep(Duration d) throws InterruptedException {
                Thread.sleep(d.toMillis());
            }
        };
    }

    /**
     * @param baseUrl gốc API, mặc định {@code https://api.github.com}
     * @param token token đọc repo, {@code null} nếu chạy không xác thực (hạn mức rất thấp)
     * @param cacheDir thư mục cache, {@code null} để không lưu
     * @param offline chỉ đọc cache, không gọi mạng
     * @param minRemaining còn chừng này lượt gọi thì chờ tới lúc hạn mức được làm mới
     * @param maxWait chờ lâu hơn chừng này thì dừng và báo lỗi
     */
    public record Options(URI baseUrl, String token, Path cacheDir, boolean offline, int minRemaining, Duration maxWait) {

        public static Options defaults(String token, Path cacheDir) {
            return new Options(URI.create("https://api.github.com"), token, cacheDir, false, 5, Duration.ofMinutes(15));
        }

        public Options offline(boolean value) {
            return new Options(baseUrl, token, cacheDir, value, minRemaining, maxWait);
        }

        public Options baseUrl(URI value) {
            return new Options(value, token, cacheDir, offline, minRemaining, maxWait);
        }
    }

    /** Số lần gọi mạng, số lần GitHub trả 304 và số lần lấy thẳng từ cache (ngoại tuyến). */
    public record Stats(int requests, int notModified, int fromCache) {
    }

    private static final int PAGE = 100;
    private static final int MAX_REDIRECTS = 5;
    private static final Pattern NEXT = Pattern.compile("<([^>]+)>;\\s*rel=\"next\"");

    private final Options options;
    private final HttpCache cache;
    private final Clock clock;
    private Instant resumeAt;
    private int requests;
    private int notModified;
    private int fromCache;

    public GitHubClient(Options options) {
        this(options, Clock.SYSTEM);
    }

    GitHubClient(Options options, Clock clock) {
        this.options = options;
        this.cache = new HttpCache(options.cacheDir());
        this.clock = clock;
    }

    public synchronized Stats stats() {
        return new Stats(requests, notModified, fromCache);
    }

    /** Một tài nguyên; {@code path} bắt đầu bằng {@code /}, vd. {@code /repos/o/r/pulls/3}. */
    public JsonNode get(String path) {
        return parse(fetch(options.baseUrl() + path).body());
    }

    /** Như {@link #get}, nhưng trả rỗng khi GitHub trả 404. */
    public Optional<JsonNode> find(String path) {
        try {
            return Optional.of(get(path));
        } catch (ForgeException e) {
            if (e.status() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** Mọi phần tử của một danh sách, đi hết các trang (100 phần tử mỗi trang). */
    public List<JsonNode> list(String path) {
        List<JsonNode> out = new ArrayList<>();
        String first = options.baseUrl() + path + (path.contains("?") ? "&" : "?") + "per_page=" + PAGE;
        String url = first;
        for (int number = 1; url != null; number++) {
            HttpCache.Entry e = fetch(url);
            JsonNode page = parse(e.body());
            JsonNode items = page.has("check_runs") ? page.get("check_runs") : page;
            if (!items.isArray()) {
                throw new ForgeException("GitHub không trả về danh sách cho " + strip(url));
            }
            items.forEach(out::add);
            // Trang đầy mà không có trang sau: có thể là phản hồi 304 của lúc chưa có trang sau, nên phải hỏi thử.
            url = e.next() != null ? e.next() : items.size() == PAGE ? first + "&page=" + (number + 1) : null;
        }
        return out;
    }

    private static JsonNode parse(String body) {
        try {
            return Json.MAPPER.readTree(body);
        } catch (IOException e) {
            throw new ForgeException("GitHub trả nội dung không phải JSON: " + e.getMessage());
        }
    }

    private synchronized HttpCache.Entry fetch(String url) {
        Optional<HttpCache.Entry> cached = cache.get(url);
        if (options.offline()) {
            fromCache++;
            HttpCache.Entry e = cached.orElseThrow(() -> new ForgeException(
                    "Chế độ ngoại tuyến nhưng chưa có trong cache: " + strip(url)));
            if (e.error() != 0) {
                throw new ForgeException(message(e.error(), url, e.body()), e.error());
            }
            return e;
        }
        for (int attempt = 0; ; attempt++) {
            waitForLimit();
            Response res;
            try {
                requests++;
                res = send(url, cached.map(HttpCache.Entry::etag).orElse(null));
            } catch (IOException e) {
                throw new ForgeException("Không gọi được GitHub (" + strip(url) + "): " + e.getMessage());
            }
            int status = res.status();
            // Hết hạn mức chính (remaining = 0) hoặc hạn mức phụ (có Retry-After). 403 còn lại là thiếu quyền.
            boolean limited = status == 429 || status == 403 && ("0".equals(header(res, "x-ratelimit-remaining"))
                    || header(res, "retry-after") != null);
            if (limited && attempt == 0) {
                resumeAt = reset(res);
                continue;
            }
            if (status == 304 && cached.isPresent()) {
                notModified++;
                throttle(res);
                return cached.get();
            }
            if (status / 100 != 2) {
                if (!limited && (status == 403 || status == 404 || status == 422)) {
                    cache.put(new HttpCache.Entry(url, null, null, res.body(), clock.now(), status));
                }
                throw new ForgeException(message(status, url, res.body()), limited ? 429 : status);
            }
            String next = null;
            Matcher m = NEXT.matcher(header(res, "link") == null ? "" : header(res, "link"));
            if (m.find()) {
                next = m.group(1);
            }
            HttpCache.Entry e = new HttpCache.Entry(url, header(res, "etag"), next, res.body(), clock.now(), 0);
            cache.put(e);
            throttle(res);
            return e;
        }
    }

    private record Response(int status, String body, HttpURLConnection con) {
    }

    /**
     * Gửi yêu cầu, tự đi theo chuyển hướng (repo đổi tên) nhưng chỉ trong cùng máy chủ API: {@link HttpURLConnection}
     * tự chuyển hướng thì mang theo cả header {@code Authorization}, token có thể lọt sang máy chủ khác.
     */
    private Response send(String url, String etag) throws IOException {
        String at = url;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            if (!sameServer(at)) {
                throw new IOException("GitHub chuyển hướng sang máy chủ khác, không đi theo");
            }
            Response r = once(at, etag);
            String location = header(r, "Location");
            if (r.status() / 100 != 3 || r.status() == 304 || location == null) {
                return r;
            }
            at = URI.create(at).resolve(location).toString();
        }
        throw new IOException("GitHub chuyển hướng quá nhiều lần");
    }

    private boolean sameServer(String url) {
        URI a = URI.create(url);
        URI b = options.baseUrl();
        return b.getScheme().equalsIgnoreCase(a.getScheme()) && b.getHost().equalsIgnoreCase(a.getHost())
                && b.getPort() == a.getPort();
    }

    private Response once(String url, String etag) throws IOException {
        HttpURLConnection con = (HttpURLConnection) URI.create(url).toURL().openConnection();
        con.setConnectTimeout(20_000);
        con.setReadTimeout(60_000);
        con.setInstanceFollowRedirects(false);
        con.setRequestProperty("Accept", "application/vnd.github+json");
        con.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        con.setRequestProperty("User-Agent", "contriblens");
        if (options.token() != null && !options.token().isBlank()) {
            con.setRequestProperty("Authorization", "Bearer " + options.token());
        }
        if (etag != null) {
            con.setRequestProperty("If-None-Match", etag);
        }
        int status = con.getResponseCode();
        String body = "";
        if (status != 304) {
            try (InputStream in = status >= 400 ? con.getErrorStream() : con.getInputStream()) {
                body = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return new Response(status, body, con);
    }

    /** Còn ít lượt gọi thì lần gọi mạng sau phải chờ tới lúc hạn mức được làm mới, để không bị từ chối. */
    private void throttle(Response res) {
        String remaining = header(res, "x-ratelimit-remaining");
        if (remaining != null && Integer.parseInt(remaining) <= options.minRemaining()) {
            resumeAt = reset(res);
        }
    }

    private Instant reset(Response res) {
        String after = header(res, "retry-after");
        if (after != null && after.matches("\\d{1,9}")) {
            return clock.now().plusSeconds(Long.parseLong(after));
        }
        String reset = header(res, "x-ratelimit-reset");
        return reset == null ? clock.now().plusSeconds(60) : Instant.ofEpochSecond(Long.parseLong(reset));
    }

    private void waitForLimit() {
        if (resumeAt == null) {
            return;
        }
        Instant at = resumeAt;
        resumeAt = null;
        Duration wait = Duration.between(clock.now(), at).plusSeconds(1);
        if (wait.isNegative()) {
            return;
        }
        if (wait.compareTo(options.maxWait()) > 0) {
            throw new ForgeException("Hết hạn mức gọi GitHub; hạn mức được làm mới lúc " + at
                    + ". Phần đã lấy được giữ trong cache: chạy lại sau lúc đó sẽ lấy tiếp.", 429);
        }
        try {
            clock.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ForgeException("Bị ngắt khi chờ hạn mức GitHub");
        }
    }

    private static String header(Response res, String name) {
        return res.con().getHeaderField(name);
    }

    private String strip(String url) {
        return url.startsWith(options.baseUrl().toString()) ? url.substring(options.baseUrl().toString().length()) : url;
    }

    private String message(int status, String url, String body) {
        String detail = "";
        try {
            JsonNode n = Json.MAPPER.readTree(body);
            if (n.has("message")) {
                detail = ": " + n.get("message").asText();
            }
        } catch (IOException ignored) {
            // nội dung không phải JSON
        }
        String hint = switch (status) {
            case 401 -> " (token sai hoặc hết hạn)";
            case 403 -> " (token thiếu quyền đọc repo này)";
            case 404 -> " (không có, hoặc repo riêng tư mà token không có quyền)";
            default -> "";
        };
        return "GitHub trả " + status + " cho " + strip(url) + detail + hint;
    }
}
