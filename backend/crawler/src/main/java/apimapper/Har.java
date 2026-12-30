package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.*;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.*;
import static apimapper.Util.*;

/** 역할마다 주고받은 요청과 응답의 원문을 HAR 로 저장하고 빠진 요청을 센다 (3.4.1, 3.4.2). 저장하지 못해도 실행은 이어 간다 */
final class Har {
    /** 본문 파일 하나에 남기는 최대 크기. 잘린 자리에 걸친 비밀번호도 가리도록 EXTRA 만큼 더 읽는다 */
    static int maxBody = 5 << 20; private static final int EXTRA = 64 << 10, WAIT_MS = 5000;
    private static final Map<BrowserContext, Har> OPEN = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Map<Path, Integer> LAST = new ConcurrentHashMap<>();
    private static final Map<String, HarCheck> ROWS = new LinkedHashMap<>();

    private record Sent(String method, String url, String type, boolean worker) { String key() { return method + " " + url.replaceFirst("#.*", ""); } }
    private final Cfg cfg; private final String role; private final Path dir, part; private final int no; private String fail;
    private final List<Sent> sent = new ArrayList<>(); private final Set<Request> open = Collections.newSetFromMap(new IdentityHashMap<>());

    private Har(Cfg cfg, String role) {
        this.cfg = cfg; this.role = role; dir = folder(cfg, role);
        no = LAST.compute(dir, (d, n) -> { int i = n == null ? 1 : n + 1; while (Files.exists(d.resolve(i + ".har"))) i++; return i; }); part = dir.resolve(no + ".part");
    }
    /** 역할 이름 그대로. 폴더 이름에 쓸 수 없는 글자만 바꾼다 */
    static Path folder(Cfg cfg, String role) { return cfg.out.resolve("har").resolve(role.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]|[. ]+\\z", "_")); }

    /** 새로 돌리는 역할의 지난 기록을 지운다. 나머지 역할의 파일과 줄은 그대로 둔다 */
    static void begin(Cfg cfg, java.util.function.Predicate<String> again) {
        synchronized (ROWS) {
            ROWS.clear(); LAST.clear();
            for (HarCheck c : readJson(cfg.out.resolve("har-check.json"), new com.fasterxml.jackson.core.type.TypeReference<List<HarCheck>>() {}, List.of())) if (again.test(c.role)) drop(folder(cfg, c.role)); else ROWS.put(c.role, c);
        }
    }

    /** 역할의 브라우저 컨텍스트를 HAR 기록을 켜고 연다 */
    static BrowserContext open(Browser browser, Cfg cfg, Cfg.Role role) {
        if (cfg.out == null) return browser.newContext(ctxOpts());
        Har h = new Har(cfg, role.name); BrowserContext c;
        try {
            Files.createDirectories(h.part);
            c = browser.newContext(ctxOpts().setRecordHarPath(h.part.resolve(h.no + ".har")).setRecordHarMode(HarMode.FULL).setRecordHarContent(HarContentPolicy.ATTACH));
        } catch (IOException | RuntimeException e) { h.failed(e); c = browser.newContext(ctxOpts()); }
        OPEN.put(c, h);
        c.onRequest(r -> { h.sent.add(new Sent(r.method(), r.url(), r.resourceType(), worker(r))); if (!r.resourceType().equals("eventsource") && !isPolling(r.url())) h.open.add(r); });
        c.onRequestFinished(h.open::remove); c.onRequestFailed(h.open::remove);
        return c;
    }
    /** Service Worker 가 보낸 요청은 속한 화면이 없다 */
    private static boolean worker(Request r) { try { return r.frame() == null; } catch (RuntimeException e) { return !r.isNavigationRequest(); } }
    /** 열린 요청을 5초까지 기다린 뒤 닫는다. HAR 는 닫을 때 저장된다 */
    static void close(BrowserContext c) {
        Har h = OPEN.remove(c);
        if (h == null) { ok(c::close); return; }
        ok(() -> c.waitForCondition(h.open::isEmpty, new BrowserContext.WaitForConditionOptions().setTimeout(WAIT_MS)));
        for (Page p : c.pages()) ok(p::close); // 탭이 열린 채로 HAR 를 저장하면 1분 넘게 멈추는 일이 있다
        try { c.close(); } catch (RuntimeException e) { h.failed(e); }
        h.finish();
    }
    private void failed(Throwable e) { if (fail == null) fail = "HAR를 저장하지 못함: " + cut(String.valueOf(e.getMessage()).split("\\R", 2)[0], 200); }

    private void finish() {
        List<String> saved = List.of(); int n = 0;
        if (fail == null) try {
            Path har = part.resolve(no + ".har"); JsonNode root = M.readTree(har.toFile()); Set<String> cutOff = bodies();
            saved = entries(root, cutOff); n = saved.size(); clean(root); M.writeValue(har.toFile(), root);
            try (var l = Files.list(part)) { for (Path p : l.toList()) Files.move(p, dir.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException | RuntimeException | StackOverflowError | OutOfMemoryError e) { failed(e); saved = List.of(); n = 0; ok(() -> { try { Files.deleteIfExists(dir.resolve(no + ".har")); } catch (IOException x) { throw new UncheckedIOException(x); } }); }
        drop(part); // 가리지 못한 원문은 남기지 않는다
        if (fail != null) log("[har:" + role + "] " + fail);
        Map<String, Integer> left = new HashMap<>(); saved.forEach(k -> left.merge(k, 1, Integer::sum));
        synchronized (ROWS) {
            HarCheck row = ROWS.computeIfAbsent(role, k -> { HarCheck r = new HarCheck(); r.role = k; return r; });
            row.harCount += n; row.eventCount += sent.size();
            for (Sent s : sent) {
                if (left.merge(s.key(), -1, Integer::sum) >= 0) continue;
                HarMiss m = new HarMiss(); m.method = s.method; m.url = s.url; m.resourceType = s.type;
                m.reason = fail != null ? fail : s.worker ? "Service Worker가 보낸 요청" : "HAR에 없음"; row.missing.add(m);
            }
        }
        save(cfg);
    }
    static void save(Cfg cfg) {
        synchronized (ROWS) {
            List<String> order = cfg.roles.stream().map(r -> r.name).toList();
            writeJson(cfg.out.resolve("har-check.json"), ROWS.values().stream().sorted(Comparator.comparingInt(r -> { int i = order.indexOf(r.role); return i < 0 ? order.size() : i; })).toList());
        }
    }

    /** 브라우저가 보낸 요청만 센다. 엔진이 따로 보낸 요청과 웹소켓은 요청 이벤트가 없다 */
    private static List<String> entries(JsonNode root, Set<String> cutOff) {
        List<String> out = new ArrayList<>();
        for (JsonNode e : root.path("log").path("entries")) {
            JsonNode req = e.path("request");
            for (JsonNode b : List.of(e.path("response").path("content"), req.path("postData"))) if (cutOff.contains(b.path("_file").asText())) ((ObjectNode) b).put("_truncated", true);
            if (!e.path("_apiRequest").asBoolean() && !e.path("_resourceType").asText().equals("websocket")) out.add(req.path("method").asText() + " " + req.path("url").asText().replaceFirst("#.*", ""));
        }
        return out;
    }

    /** 본문 파일마다 비밀번호를 가리고 5MB 까지만 남긴다. 잘린 파일의 이름을 돌려준다 */
    private Set<String> bodies() throws IOException {
        Set<String> out = new HashSet<>(); List<Path> files; try (var l = Files.list(part)) { files = l.filter(p -> !p.toString().endsWith(".har")).toList(); }
        for (Path p : files) {
            boolean big = Files.size(p) > maxBody; byte[] b; try (InputStream in = Files.newInputStream(p)) { b = in.readNBytes(big ? maxBody + EXTRA : maxBody); }
            byte[] m = masked(b, big);
            if (big) { out.add(p.getFileName().toString()); m = Arrays.copyOf(m, Math.min(m.length, maxBody)); }
            if (big || m != b) Files.write(p, m);
        }
        return out;
    }
    private static byte[] masked(byte[] b, boolean cut) {
        int n = b.length; if (cut) while (n > 0 && b.length - n < 4 && (b[n - 1] & 0x80) != 0) n--; // 잘린 글자
        for (Charset cs : List.of(StandardCharsets.UTF_8, StandardCharsets.ISO_8859_1)) try { // 글자가 아닌 본문은 바이트를 그대로 둔 채 찾는다
            String s = cs.newDecoder().decode(java.nio.ByteBuffer.wrap(b, 0, n)).toString(), t = Mask.content(s);
            if (t.equals(s)) return b;
            if (cs == StandardCharsets.UTF_8) return t.getBytes(cs);
            var o = new ByteArrayOutputStream(t.length() + 64); t.chars().forEach(c -> { if (c < 256) o.write(c); else o.writeBytes(String.valueOf((char) c).getBytes(StandardCharsets.UTF_8)); }); // 가린 표시만 한글이다
            return o.toByteArray();
        } catch (CharacterCodingException e) { /* 다음 글자 집합 */ }
        return b;
    }
    /** HAR 안의 주소, 헤더, 본문에서 비밀번호를 가린다. 이름이 password 인 칸은 값과 상관없이 가린다 */
    private static void clean(JsonNode n) {
        if (n instanceof ArrayNode a) a.forEach(Har::clean);
        if (!(n instanceof ObjectNode o)) return;
        boolean secret = o.path("name").isTextual() && o.path("value").isTextual() && !o.path("value").asText().isEmpty() && !Mask.content(o.path("name").asText() + "=x").equals(o.path("name").asText() + "=x");
        List<String> keys = new ArrayList<>(); o.fieldNames().forEachRemaining(keys::add);
        for (String k : keys) {
            JsonNode v = o.get(k);
            if (!v.isTextual()) { clean(v); continue; }
            String s = v.asText(), t = secret && k.equals("value") && !s.startsWith("[가림:") ? Mask.tag(s.length()) : k.matches("url|value|text|data|redirectURL|title|_failureText") ? Mask.content(s) : k.startsWith("_file") ? s : Mask.text(s);
            if (!t.equals(s)) o.put(k, t);
        }
    }
    private static void drop(Path d) {
        if (Files.exists(d)) try (Stream<Path> w = Files.walk(d)) { for (Path p : w.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p); } catch (IOException e) { log("[har] 지우지 못함: " + d); }
    }
}
