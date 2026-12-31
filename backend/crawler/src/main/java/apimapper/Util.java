package apimapper;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.*;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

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

    static String hostOnly(String s) { return s.replaceFirst(":\\d+\\z", "").toLowerCase(Locale.ROOT); }
    /** 호스트 이름이 같으면 포트가 달라도 범위 안 (3.8.4). 화면으로 이동해도 되는 곳 */
    static boolean inScope(String url, List<String> scope) {
        try { String h = U.of(url).hostname; return !h.isEmpty() && scope.stream().anyMatch(s -> h.equals(hostOnly(s))); } catch (Exception e) { return false; }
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
            Matcher m = Pattern.compile("(?<!file)name=\"([^\"]+)\"").matcher(post); // filename 은 파라미터가 아니다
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
    /** 결과 파일에 담는 응답 본문의 최대 글자 수 */
    static final int MAX_BODY = 20000;
    static String truncate(String s, int n) { return s == null || s.length() <= n ? s : s.substring(0, n) + "…(+" + (s.length() - n) + ")"; }
    static String cut(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) : s; }

    static Map<String, String> maskHeaders(Map<String, String> h) {
        Map<String, String> out = new LinkedHashMap<>();
        if (h != null) h.forEach((k, v) -> out.put(k, k.toLowerCase(Locale.ROOT).matches("authorization|cookie|set-cookie") ? cut(v, 18) + "…" : v));
        return out;
    }

    /** 파일로 나가는 글자는 모두 여기서 비밀번호를 가린다. 요청과 응답의 내용이면 짧은 비밀번호까지 가린다 */
    static final ObjectMapper OUT = M.copy().registerModule(new com.fasterxml.jackson.databind.module.SimpleModule().addSerializer(String.class, new com.fasterxml.jackson.databind.ser.std.StdScalarSerializer<>(String.class) {
        @Override public void serialize(String v, com.fasterxml.jackson.core.JsonGenerator g, SerializerProvider p) throws java.io.IOException {
            var at = g.getOutputContext(); String name = at.getCurrentName(), up = at.getParent() == null ? null : at.getParent().getCurrentName();
            boolean content = name != null && name.matches("postData|resBody|bodySample|sample|url|sampleUrl") || up != null && up.matches("reqHeaders|resHeaders");
            g.writeString(content ? Mask.content(v) : Mask.text(v));
        }
    }).addKeySerializer(String.class, new JsonSerializer<String>() { // 화면 주소처럼 이름 자리에 쓰는 글자
        @Override public void serialize(String v, com.fasterxml.jackson.core.JsonGenerator g, SerializerProvider p) throws java.io.IOException { g.writeFieldName(Mask.text(v)); }
    }));
    static void writeJson(Path f, Object data) {
        if (data instanceof JsonNode || data instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof JsonNode) data = M.convertValue(data, Object.class);
        try { Files.createDirectories(f.getParent()); OUT.writerWithDefaultPrettyPrinter().writeValue(f.toFile(), data); } catch (Exception e) { throw new RuntimeException(e); }
    }
    static <T> T readJson(Path f, TypeReference<T> t, T fallback) { try { return M.readValue(f.toFile(), t); } catch (Exception e) { return fallback; } }

    static volatile Path logFile;
    static synchronized void log(String s) {
        String line = LocalTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("HH:mm:ss")) + " " + Mask.text(s);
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
    /** 화면 사진의 크기를 정하므로 모든 브라우저가 같은 창 크기를 쓴다 (3.3.3) */
    static final int VIEW_W = 1280, VIEW_H = 800;
    static Browser.NewContextOptions ctxOpts() {
        var o = new Browser.NewContextOptions().setIgnoreHTTPSErrors(true).setLocale("ko-KR");
        Cfg cfg = Guard.active; // 서비스 워커가 보내는 요청은 검사할 수 없다
        if (cfg != null && (cfg.crawl.readOnly || !cfg.excluded.isEmpty())) o.setServiceWorkers(ServiceWorkerPolicy.BLOCK);
        return o.setViewportSize(VIEW_W, VIEW_H);
    }
    /** 기다리는 동안에도 브라우저 이벤트(요청 기록, 요청 보류)를 처리해야 하므로 Thread.sleep 을 쓰지 않는다 */
    static void sleep(Page page, int ms) {
        try { page.waitForTimeout(ms); } catch (RuntimeException e) { nap(Math.min(ms, 100)); }
    }
    /** 끝난 요청을 차례로 하나씩 처리한다. 화면 이동을 붙잡고 있는 동안 앞 화면의 응답 본문을 읽으면 서로 기다리다 멈추므로, 놓아준 뒤에 처리한다 */
    static Consumer<Request> inTurn(BrowserContext c, Consumer<Request> one) {
        Net st = NETS.get(c); Deque<Request> wait = new ArrayDeque<>(); boolean[] busy = {false};
        Runnable run = () -> {
            if (busy[0] || st.holding > 0) return;
            busy[0] = true; try { for (Request q; st.holding == 0 && (q = wait.poll()) != null; ) one.accept(q); } finally { busy[0] = false; }
        };
        st.after.add(run); return r -> { wait.add(r); run.run(); };
    }
    /** 요청을 붙잡고 서버에 먼저 물어보는 동안을 표시한다 */
    private static Consumer<Route> holding(BrowserContext c, Consumer<Route> h) {
        Net st = NETS.get(c); return r -> { st.holding++; try { h.accept(r); } finally { if (--st.holding == 0) st.after.forEach(Runnable::run); } };
    }
    static void nap(int ms) { if (ms > 0) try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    static final class Net { final Set<Request> open = Collections.newSetFromMap(new IdentityHashMap<>()); long last; int quiet, holding; final List<Runnable> after = new ArrayList<>(); }
    static final Map<BrowserContext, Net> NETS = Collections.synchronizedMap(new WeakHashMap<>());
    private static void trackNet(BrowserContext c, Cfg cfg) {
        Net st = new Net(); st.quiet = cfg.crawl.quietMs; NETS.put(c, st);
        c.onRequest(r -> {
            if (!Guard.apiScope(r.url(), cfg) || isPolling(r.url()) || r.resourceType().matches("eventsource|websocket")) return;
            st.open.add(r); st.last = System.currentTimeMillis();
        });
        Consumer<Request> end = r -> { if (st.open.remove(r)) st.last = System.currentTimeMillis(); };
        c.onRequestFinished(end); c.onRequestFailed(end);
        c.onResponse(r -> ok(() -> {
            String url = r.url(), m = r.request().method(); if (!Guard.apiScope(url, cfg)) return;
            Throttle.answered = true; if (isAsset(url) || isPolling(url)) return;
            Guard.Who w = Guard.who(c); String who = w.role == null ? "" : w.role.name, k = m + " " + url; int s = r.status();
            if (!Throttle.limited(s)) { Throttle.passed(who, m, url); w.limited.remove(k); }
            else if (Throttle.blocked(who, m, url, s, r.headers().get("retry-after"))) w.limited.add(k);
        }));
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
    /** 사진을 찍어도 될 때까지 기다린다: 범위 안 요청이 끝나고, 문서와 보이는 그림을 다 불렀고, 0.3초 동안 화면이 바뀌지 않는다. max 가 지나면 false */
    static boolean still(Page page, int max) {
        Net st = NETS.get(page.context());
        for (long end = System.currentTimeMillis() + max, left; (left = end - System.currentTimeMillis()) > 0; ) {
            if (st != null && !st.open.isEmpty()) { sleep(page, 25); continue; }
            final long ms = Math.min(left, 1000);
            Object quiet = or(() -> page.evaluate(STILL, ms), null);
            if (quiet == null) sleep(page, 50); // 화면이 옮겨 가는 중
            else if (Boolean.TRUE.equals(quiet) && (st == null || st.open.isEmpty())) return true;
        }
        return false;
    }
    private static final String STILL = """
        (max) => new Promise((res) => {
          const busy = () => document.readyState !== 'complete' || [...document.images].some((i) => !i.complete && i.loading !== 'lazy' && i.getClientRects().length);
          let t; const cap = setTimeout(() => end(false), max), mo = new MutationObserver(wait);
          function end(ok) { mo.disconnect(); clearTimeout(t); clearTimeout(cap); res(ok); }
          function wait() { clearTimeout(t); t = setTimeout(() => busy() ? wait() : end(true), 300); }
          mo.observe(document, { childList: true, subtree: true, attributes: true, characterData: true }); wait();
        })""";
    private static final String HOP = "x-apimapper-hop";
    static Response open(Page page, String url, int timeout) {
        Throttle.hold(url, page);
        Response r = or(() -> page.navigate(url, new Page.NavigateOptions().setWaitUntil(com.microsoft.playwright.options.WaitUntilState.DOMCONTENTLOADED).setTimeout(timeout)), null);
        if (r == null || !r.headers().containsKey(HOP)) return r;
        // 검사하며 옮겨 가는 중이면 화면이 멈출 때까지 기다린다
        for (long t0 = System.currentTimeMillis(); System.currentTimeMillis() - t0 < timeout; ) { sleep(page, 50); if (or(() -> (Boolean) page.evaluate("() => document.readyState !== 'loading' && !(document.scripts.length === 1 && /^location\\.replace\\(/.test(document.scripts[0].text) && !document.body?.children.length)"), false)) break; }
        return null;
    }
    static Response open(Page page, String url) { return open(page, url, 30000); }

    /** 브라우저가 보내는 모든 요청을 검사한다. 범위 밖(3.8.4)과 제외 범위, 안전 모드(2.4.4)에 걸리면 서버로 보내지 않는다 */
    static Guard.Who scopeGuard(BrowserContext c, Cfg cfg) {
        trackNet(c, cfg);
        Guard.Who who = Guard.who(c);
        // 범위 안 주소가 서버 리다이렉트로 밖이나 제외 범위를 가리키면 따라가기 전에 막는다. 막으면 빈 화면을 주고 원래 상태 코드와 크기는 x-apimapper-status, x-apimapper-size 에 남긴다
        c.route((String u) -> isHttp(u) && Guard.apiScope(u, cfg) && !isAsset(u) && !isPolling(u), holding(c, route -> {
            Request req = route.request();
            boolean step = !cfg.excluded.isEmpty();
            if (step && req.resourceType().matches("xhr|fetch|image") && !or(req::headers, Map.<String, String>of()).toString().matches("(?is).*(text/event-stream|multipart/).*")) { hops(c, cfg, who, route); return; }
            if (!req.method().equals("GET") && !step || !req.resourceType().equals("document")) { ok(route::fallback); return; }
            try {
                APIResponse resp = route.fetch(new Route.FetchOptions().setMaxRedirects(0));
                String loc = resp.headers().get("location");
                String dest = loc != null && resp.status() >= 300 && resp.status() < 400 ? U.of(loc, req.url()).href() : null;
                if (dest != null && isHttp(dest) && (!inScope(dest, cfg.scope) || Guard.excluded(dest, cfg))) {
                    if (!inScope(dest, cfg.scope)) Progress.blocked("GET", dest); else who.onRedirect.accept(dest);
                    route.fulfill(new Route.FulfillOptions().setStatus(200).setContentType("text/html").setBody("").setHeaders(Map.of("location", loc, "x-apimapper-status", String.valueOf(resp.status()), "x-apimapper-size", String.valueOf(resp.body().length))));
                    return;
                }
                if (step && dest != null && isHttp(dest) && resp.status() != 307 && resp.status() != 308) {
                    // 브라우저가 알아서 따라가는 리다이렉트는 검사할 수 없다. 화면이 직접 옮겨 가게 해서 한 번씩 검사한다
                    Map<String, String> h = new LinkedHashMap<>(resp.headers()); h.keySet().removeIf(k -> k.matches("location|content-.*|transfer-encoding")); h.put("x-apimapper-status", String.valueOf(resp.status())); h.put("x-apimapper-size", String.valueOf(resp.body().length)); h.put(HOP, "1");
                    route.fulfill(new Route.FulfillOptions().setStatus(200).setContentType("text/html").setHeaders(h).setBody("<script>location.replace(" + M.writeValueAsString(dest).replace("<", "\\u003c") + ")</script>"));
                    return;
                }
                route.fulfill(new Route.FulfillOptions().setResponse(resp));
            } catch (Exception e) { ok(route::abort); }
        }));
        c.route((String u) -> isHttp(u), route -> { // 나중에 등록한 것이 먼저 돈다
            Request req = route.request(); String url = req.url(), m = req.method(), rt = req.resourceType();
            Guard.Zone z = Guard.zone(url, cfg);
            boolean nav = or(req::isNavigationRequest, false) || rt.equals("document");
            if (z != Guard.Zone.IN && nav || z == Guard.Zone.OUT && !(READ.contains(m) && (isAsset(url) || rt.matches("stylesheet|script|font")))) {
                Progress.blocked(m, url); ok(() -> route.abort("blockedbyclient")); return;
            }
            String why = z == Guard.Zone.OUT ? null : Guard.why(cfg, who, m, url, READ.contains(m) ? null : bodyOf(req));
            if (why == null) {
                if (z != Guard.Zone.OUT && !isAsset(url) && !isPolling(url) && rt.matches("xhr|fetch|document")) {
                    if (Throttle.fake(m, url)) { ok(() -> route.fulfill(new Route.FulfillOptions().setStatus(429).setContentType("text/plain").setBody(""))); return; }
                }
                ok(route::fallback); return;
            }
            if (who.onBlocked != null && !(isAsset(url) && READ.contains(m)) && !isPolling(url)) ok(() -> who.onBlocked.accept(req, why));
            ok(() -> route.abort("aborted"));
        });
        if (cfg.crawl.readOnly || !cfg.excluded.isEmpty()) // 웹소켓으로 나가는 말은 읽기인지 알 수 없다. 여기서 서버로 잇지 않으면 아무것도 나가지 않는다
            c.routeWebSocket((String u) -> cfg.crawl.readOnly || Guard.excluded(u.replaceFirst("^ws", "http"), cfg) || Guard.zone(u.replaceFirst("^ws", "http"), cfg) == Guard.Zone.OUT, ws -> { });
        return who;
    }

    /**
     * 화면이 fetch 로 부른 주소를 서버가 다른 곳으로 보내면, 브라우저가 따라가기 전에 어디까지 가는지 먼저 본다. 막을 곳이 나오면 원래 응답에서 location 만 빼고 준다.
     * 그래서 옮겨 간 주소의 조회는 두 번 나간다. 저장 요청을 그대로 옮기는 307, 308 은 두 번 보낼 수 없어 첫 주소만 본다
     */
    private static void hops(BrowserContext c, Cfg cfg, Guard.Who who, Route route) {
        Request req = route.request();
        try {
            APIResponse first = route.fetch(new Route.FetchOptions().setMaxRedirects(0)), resp = first; String url = req.url(), m = req.method();
            for (int hop = 0; ; hop++) {
                String loc = resp.headers().get("location"); int st = resp.status();
                if (loc == null || !Set.of(301, 302, 303, 307, 308).contains(st)) break;
                String dest = U.of(loc, url).href(); if (!isHttp(dest)) break;
                if (st < 307 && !READ.contains(m)) m = "GET";
                boolean out = !Guard.apiScope(dest, cfg); String why = out ? null : Guard.why(cfg, who, m, dest, READ.contains(m) ? null : bodyOf(req));
                if (out || why != null || hop >= 10) {
                    if (out) Progress.blocked(m, dest); else if (Guard.EXCLUDED.equals(why) && m.equals("GET")) who.onRedirect.accept(dest); else log("[guard] 서버가 옮기려 한 주소를 막음: " + m + " " + cut(dest, 100));
                    Map<String, String> h = new LinkedHashMap<>(first.headers()); h.remove("location");
                    route.fulfill(new Route.FulfillOptions().setStatus(first.status()).setHeaders(h).setBodyBytes(first.body())); return;
                }
                if (!READ.contains(m)) break;
                Map<String, String> h = new LinkedHashMap<>(req.headers()); boolean same = U.of(dest).host.equals(U.of(req.url()).host);
                h.keySet().removeIf(k -> k.matches("(?i)content-.*|host|cookie") || !same && k.equalsIgnoreCase("authorization"));
                var o = com.microsoft.playwright.options.RequestOptions.create().setMethod(m).setMaxRedirects(0); h.forEach(o::setHeader);
                resp = c.request().fetch(dest, o); url = dest;
            }
            route.fulfill(new Route.FulfillOptions().setResponse(first));
        } catch (Exception e) { ok(route::abort); }
    }

    // ---------- 브라우저 없이 보내는 요청 ----------
    static final HttpClient HTTP = client(HttpClient.Redirect.NEVER), HTTP_FOLLOW = client(HttpClient.Redirect.NEVER);
    private static HttpClient client(HttpClient.Redirect r) {
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(r).connectTimeout(Duration.ofSeconds(8))
                .executor(Executors.newCachedThreadPool(x -> { Thread t = new Thread(x, "http"); t.setDaemon(true); return t; })).build();
    }
    /** timeMs, size: 걸린 시간과 응답 크기(바이트). 응답이 없으면 null */
    record Res(int status, Map<String, List<String>> headers, String body, Integer timeMs, Integer size) {
        Res(int status, Map<String, List<String>> headers, String body) { this(status, headers, body, null, null); }
        Map<String, String> flat() { Map<String, String> m = new LinkedHashMap<>(); headers.forEach((k, v) -> m.put(k, String.join(", ", v))); return m; }
        String h(String k) { return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(k)).map(e -> String.join(", ", e.getValue())).findFirst().orElse(null); }
        String ct() { String c = h("content-type"); return c == null ? "" : c; }
    }
    /** 리다이렉트도 한 번씩 검사하며 따라간다. 범위 밖이나 제외 범위로는 보내지 않고 status 0 을 돌려준다 */
    static Res send(HttpClient c, String method, String url, Map<String, String> headers, String body, int timeoutMs) {
        for (int hop = 0; ; hop++) {
            if (!Guard.mayCall(method, url, body)) return new Res(0, Map.of(), "");
            String at = url; Res r = Throttle.send(method, at, () -> once(c, method, at, headers, body, timeoutMs));
            String loc = r.h("location");
            if (c != HTTP_FOLLOW || hop >= 10 || r.status() < 300 || r.status() > 399 || loc == null) return r;
            url = U.of(loc, url).href();
        }
    }
    private static Res once(HttpClient c, String method, String url, Map<String, String> headers, String body, int timeoutMs) {
        CompletableFuture<HttpResponse<byte[]>> f = null; long t0 = System.nanoTime();
        try {
            var b = HttpRequest.newBuilder(U.uri(url)).timeout(Duration.ofMillis(timeoutMs));
            for (var e : headers.entrySet()) try { b.setHeader(e.getKey(), e.getValue()); } catch (IllegalArgumentException x) { /* 보낼 수 없는 헤더 */ }
            b.method(method, READ.contains(method) || body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
            f = c.sendAsync(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            var r = f.get(timeoutMs, TimeUnit.MILLISECONDS); // 끝나지 않는 스트림도 시간 안에 끊는다
            Throttle.answered = true;
            return new Res(r.statusCode(), r.headers().map(), new String(r.body(), StandardCharsets.UTF_8), (int) ((System.nanoTime() - t0) / 1_000_000), r.body().length);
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
