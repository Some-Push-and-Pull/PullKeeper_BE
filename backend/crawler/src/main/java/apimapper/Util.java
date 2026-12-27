package apimapper;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.*;
import com.microsoft.playwright.*;

import java.io.InputStream;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.regex.*;

/** 공통 유틸: 경로 템플릿화, 파라미터 추출, 저장, 화면 대기, 범위 밖 차단 */
public final class Util {
    public static final ObjectMapper M = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    static final int CI = Pattern.CASE_INSENSITIVE;
    static final Pattern UUID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", CI);
    static final Pattern HEX = Pattern.compile("[0-9a-f]{16,}", CI);
    static final Pattern ASSET = Pattern.compile("\\.(js|mjs|css|map|png|jpe?g|gif|svg|ico|webp|woff2?|ttf|eot|mp4|webm)(\\?|\\z)", CI);
    static final Pattern POLL = Pattern.compile("[?&]transport=polling(?![A-Za-z0-9_])");
    static final Set<String> READ = Set.of("GET", "HEAD", "OPTIONS");
    static final boolean DEBUG = System.getenv("APIMAPPER_DEBUG") != null && !System.getenv("APIMAPPER_DEBUG").isEmpty();

    static { System.setProperty("jdk.httpclient.allowRestrictedHeaders", "connection,content-length,expect,host,upgrade"); }

    static Pattern rx(String s) { return Pattern.compile(s, CI); }
    static boolean has(Pattern p, String s) { return s != null && p.matcher(s).find(); }

    static String templSegment(String s) {
        if (s.isEmpty()) return s;
        if (s.matches("[0-9]+")) return "{id}";
        if (UUID.matcher(s).matches()) return "{uuid}";
        if (HEX.matcher(s).matches()) return "{hash}";
        if (s.matches("(?s)\\d{4}-\\d{2}-\\d{2}.*")) return "{date}";
        // 길고 숫자/영문이 섞인 토큰 (공유 링크, 리셋 토큰 등)
        if (s.length() >= 20 && s.matches("(?s).*[0-9].*") && s.matches("(?s).*[A-Za-z].*") && !s.contains(".")) return "{token}";
        return s;
    }
    static String templatePath(String p) {
        String[] a = p.split("/", -1);
        for (int i = 0; i < a.length; i++) a[i] = templSegment(a[i]);
        return String.join("/", a);
    }
    static String endpointKey(String method, String url) { return method.toUpperCase(Locale.ROOT) + " " + templatePath(U.of(url).pathname); }
    static boolean isAsset(String url) { try { return has(ASSET, U.of(url).pathname); } catch (Exception e) { return true; } }
    /** 실시간 통신(engine.io) 폴링은 쓰기 성공이나 요청 발생으로 세지 않는다 */
    static boolean isPolling(String url) { return has(POLL, url); }
    static boolean isHttp(String url) { return url.startsWith("http://") || url.startsWith("https://"); }

    static boolean inScope(String url, List<String> scope) {
        try { String h = U.of(url).host; return scope.stream().anyMatch(s -> h.equals(s) || h.endsWith("." + s)); } catch (Exception e) { return false; }
    }

    static void flattenKeys(JsonNode o, String prefix, Set<String> out, int depth) {
        if (depth > 6 || o == null || !o.isContainerNode()) return;
        if (o.isArray()) { for (int i = 0; i < Math.min(3, o.size()); i++) flattenKeys(o.get(i), prefix + "[]", out, depth + 1); return; }
        o.fields().forEachRemaining(e -> {
            String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
            out.add(key);
            flattenKeys(e.getValue(), key, out, depth + 1);
        });
    }
    static Set<String> jsonKeys(String text) {
        Set<String> out = new LinkedHashSet<>();
        JsonNode j = parse(text);
        if (j != null) flattenKeys(j, "", out, 0);
        return out;
    }
    /** JSON 이 아니면 null */
    static JsonNode parse(String text) {
        if (text == null || text.isBlank()) return null;
        try (var p = M.getFactory().createParser(text)) { JsonNode n = M.readTree(p); return p.nextToken() == null ? n : null; } catch (Exception e) { return null; }
    }

    record Body(String kind, Collection<String> keys) {}
    static Body parseBodyParams(String post, String ct) {
        if (post == null || post.isEmpty()) return new Body(null, List.of());
        ct = ct == null ? "" : ct.toLowerCase(Locale.ROOT);
        String t = post.trim();
        if (ct.contains("json") || t.startsWith("{") || t.startsWith("[")) { if (parse(post) != null) return new Body("json", jsonKeys(post)); }
        if (ct.contains("x-www-form-urlencoded")) return new Body("form", U.params(post).stream().map(a -> a[0]).toList());
        if (ct.contains("multipart")) {
            Set<String> k = new LinkedHashSet<>();
            Matcher m = Pattern.compile("name=\"([^\"]+)\"").matcher(post);
            while (m.find()) k.add(m.group(1));
            return new Body("multipart", k);
        }
        return new Body("raw", List.of());
    }

    /** 요청 본문: 파일이 섞인 multipart 는 바이트로 읽고, 깨지는 바이너리 구간은 <binary> 로 줄인다 */
    static String bodyOf(Request req) {
        String s = null;
        try { s = req.postData(); } catch (Exception e) { /* */ }
        if (s == null || s.indexOf('\uFFFD') >= 0) try {
            byte[] b = req.postDataBuffer();
            if (b != null && b.length > 0) s = new String(b, StandardCharsets.UTF_8).replaceAll("\uFFFD[\\s\\S]{0,40}?(?=\\r\\n--|\uFFFD|\\z)", "<binary>").replaceAll("(<binary>)+", "<binary>");
        } catch (Exception e) { /* */ }
        return truncate(s, 20000);
    }
    static String truncate(String s, int n) { return s == null || s.length() <= n ? s : s.substring(0, n) + "…(+" + (s.length() - n) + ")"; }
    static String cut(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) : s; }

    static Map<String, String> maskHeaders(Map<String, String> h) {
        Map<String, String> out = new LinkedHashMap<>();
        if (h != null) h.forEach((k, v) -> out.put(k, k.toLowerCase(Locale.ROOT).matches("authorization|cookie|set-cookie") ? cut(v, 18) + "…" : v));
        return out;
    }

    static void writeJson(Path f, Object data) {
        try { Files.createDirectories(f.getParent()); M.writerWithDefaultPrettyPrinter().writeValue(f.toFile(), data); } catch (Exception e) { throw new RuntimeException(e); }
    }
    static <T> T readJson(Path f, TypeReference<T> t, T fallback) { try { return M.readValue(f.toFile(), t); } catch (Exception e) { return fallback; } }

    static volatile Path logFile;
    static synchronized void log(String s) {
        String line = LocalTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("HH:mm:ss")) + " " + s;
        System.out.println(line);
        if (logFile != null) try { Files.writeString(logFile, line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (Exception e) { /* */ }
    }

    // ---------- 예외를 값으로 바꾸는 작은 도우미 (원본의 .catch(() => 기본값)) ----------
    static boolean ok(Runnable r) { try { r.run(); return true; } catch (RuntimeException e) { return false; } }
    static <T> T or(Supplier<T> s, T def) { try { T v = s.get(); return v == null ? def : v; } catch (RuntimeException e) { return def; } }
    static int cnt(Locator l) { return or(l::count, 0); }
    static boolean truthy(Object o) { return Boolean.TRUE.equals(o); }

    static final Map<String, String> JS = new ConcurrentHashMap<>();
    /** 화면 안에서 실행하는 스크립트 (resources/js). 브라우저가 실행하는 코드라 언어를 옮겨도 그대로 쓴다 */
    static String js(String name) {
        return JS.computeIfAbsent(name, n -> {
            try (InputStream in = Util.class.getResourceAsStream("/js/" + n + ".js")) { return new String(in.readAllBytes(), StandardCharsets.UTF_8); } catch (Exception e) { throw new RuntimeException("js/" + n, e); }
        });
    }
    static String am(String sig) { return "[data-am=\"" + sig.replace("\"", "\\\"") + "\"]"; }

    // ---------- Playwright 공통 ----------
    /** 자바용 Playwright 는 여러 스레드가 같이 쓸 수 없다. 스레드마다 하나씩 띄우고 끝나면 닫는다 */
    static final class Session implements AutoCloseable {
        final Playwright pw = Playwright.create();
        final Browser browser;
        Session(Cfg cfg) {
            var o = new BrowserType.LaunchOptions().setHeadless(cfg.crawl.headless).setArgs(List.of("--disable-features=LocalNetworkAccessChecks,LocalNetworkAccessChecksWebSockets"));
            String exe = System.getenv("APIMAPPER_CHROMIUM"); // 설치된 크로미움을 직접 지정할 때
            if (exe != null && !exe.isEmpty()) o.setExecutablePath(Paths.get(exe));
            browser = pw.chromium().launch(o);
        }
        public void close() { ok(browser::close); ok(pw::close); }
    }
    static Browser.NewContextOptions ctxOpts(boolean viewport) {
        var o = new Browser.NewContextOptions().setIgnoreHTTPSErrors(true).setLocale("ko-KR");
        return viewport ? o.setViewportSize(1440, 900) : o;
    }
    /** 기다리는 동안에도 브라우저 이벤트(요청 기록, 요청 보류)를 처리해야 하므로 Thread.sleep 을 쓰지 않는다 */
    static void sleep(Page page, int ms) {
        try { page.waitForTimeout(ms); } catch (RuntimeException e) { nap(Math.min(ms, 100)); }
    }
    static void nap(int ms) { if (ms > 0) try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    static final class Net { final Set<Request> open = Collections.newSetFromMap(new IdentityHashMap<>()); long last; int quiet; }
    static final Map<BrowserContext, Net> NETS = Collections.synchronizedMap(new WeakHashMap<>());
    private static void trackNet(BrowserContext c, Cfg cfg) {
        Net st = new Net(); st.quiet = cfg.crawl.quietMs; NETS.put(c, st);
        c.onRequest(r -> {
            if (!inScope(r.url(), cfg.scope) || isPolling(r.url()) || r.resourceType().matches("eventsource|websocket")) return;
            st.open.add(r); st.last = System.currentTimeMillis();
        });
        Consumer<Request> end = r -> { if (st.open.remove(r)) st.last = System.currentTimeMillis(); };
        c.onRequestFinished(end); c.onRequestFailed(end);
    }
    static void settle(Page p) { settle(p, 2500); }
    /** 범위 안 요청이 모두 끝나고 잠시 조용해질 때까지 기다린 뒤, 화면 변화가 멈출 때까지 기다린다 */
    static void settle(Page page, int max) {
        Net st = NETS.get(page.context());
        long t0 = System.currentTimeMillis();
        int quiet = max >= 4000 ? Math.max(300, st.quiet) : st.quiet;
        while (System.currentTimeMillis() - t0 < max && (!st.open.isEmpty() || System.currentTimeMillis() - Math.max(st.last, t0) < quiet)) sleep(page, 25);
        ok(() -> page.evaluate(js("settle")));
    }
    static Response open(Page page, String url, int timeout) {
        return or(() -> page.navigate(url, new Page.NavigateOptions().setWaitUntil(com.microsoft.playwright.options.WaitUntilState.DOMCONTENTLOADED).setTimeout(timeout)), null);
    }
    static Response open(Page page, String url) { return open(page, url, 30000); }

    /** 범위 밖 차단(안전망): 외부로 넘어가는 문서 이동과 범위 밖으로 가는 쓰기 요청을 브라우저 단에서 막는다 */
    static void scopeGuard(BrowserContext c, Cfg cfg) {
        trackNet(c, cfg);
        c.route((String u) -> isHttp(u) && !inScope(u, cfg.scope), route -> {
            Request req = route.request();
            boolean nav = or(req::isNavigationRequest, false) || req.resourceType().equals("document");
            if (nav || !READ.contains(req.method())) ok(() -> route.abort("blockedbyclient")); else ok(route::resume);
        });
        // 범위 안 주소가 서버 리다이렉트로 밖을 가리키면 따라가기 전에 막는다. 막으면 빈 화면을 주고 원래 상태 코드는 x-apimapper-status 에 남긴다
        c.route((String u) -> isHttp(u) && inScope(u, cfg.scope) && !isAsset(u) && !isPolling(u), route -> {
            Request req = route.request();
            if (!req.method().equals("GET") || !req.resourceType().equals("document")) { ok(route::fallback); return; }
            try {
                APIResponse resp = route.fetch(new Route.FetchOptions().setMaxRedirects(0));
                String loc = resp.headers().get("location");
                String dest = loc != null && resp.status() >= 300 && resp.status() < 400 ? U.of(loc, req.url()).href() : null;
                if (dest != null && isHttp(dest) && !inScope(dest, cfg.scope)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200).setContentType("text/html").setBody("").setHeaders(Map.of("location", loc, "x-apimapper-status", String.valueOf(resp.status()))));
                    return;
                }
                route.fulfill(new Route.FulfillOptions().setResponse(resp));
            } catch (RuntimeException e) { ok(route::abort); }
        });
    }

    // ---------- 브라우저 없이 보내는 요청 ----------
    static final HttpClient HTTP = client(HttpClient.Redirect.NEVER), HTTP_FOLLOW = client(HttpClient.Redirect.NORMAL);
    private static HttpClient client(HttpClient.Redirect r) {
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(r).connectTimeout(Duration.ofSeconds(8))
                .executor(Executors.newCachedThreadPool(x -> { Thread t = new Thread(x, "http"); t.setDaemon(true); return t; })).build();
    }
    record Res(int status, Map<String, List<String>> headers, String body) {
        String h(String k) { return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(k)).map(e -> String.join(", ", e.getValue())).findFirst().orElse(null); }
        String ct() { String c = h("content-type"); return c == null ? "" : c; }
    }
    static Res send(HttpClient c, String method, String url, Map<String, String> headers, String body, int timeoutMs) {
        CompletableFuture<HttpResponse<byte[]>> f = null;
        try {
            var b = HttpRequest.newBuilder(U.uri(url)).timeout(Duration.ofMillis(timeoutMs));
            for (var e : headers.entrySet()) try { b.setHeader(e.getKey(), e.getValue()); } catch (IllegalArgumentException x) { /* 보낼 수 없는 헤더 */ }
            b.method(method, READ.contains(method) || body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
            f = c.sendAsync(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            var r = f.get(timeoutMs, TimeUnit.MILLISECONDS); // 끝나지 않는 스트림도 시간 안에 끊는다
            return new Res(r.statusCode(), r.headers().map(), new String(r.body(), StandardCharsets.UTF_8));
        } catch (Exception e) { if (f != null) f.cancel(true); return new Res(0, Map.of(), ""); }
    }

    /** localeCompare 와 비슷한 순서: 기호 < 숫자 < 영문(대소문자 무시) < 그 밖 */
    private static final String ORD = "_-,;:!?.'\"()[]{}@*/\\&#%`^+<=>|~$0123456789abcdefghijklmnopqrstuvwxyz";
    static int lc(String a, String b) {
        int n = Math.min(a.length(), b.length());
        for (int i = 0; i < n; i++) { int x = w(a.charAt(i)), y = w(b.charAt(i)); if (x != y) return Integer.compare(x, y); }
        return a.length() != b.length() ? Integer.compare(a.length(), b.length()) : b.compareTo(a);
    }
    private static int w(char c) { int i = ORD.indexOf(Character.toLowerCase(c)); return i >= 0 ? i : 1000 + c; }

    static String iso() { return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC).format(Instant.now()); }
}
