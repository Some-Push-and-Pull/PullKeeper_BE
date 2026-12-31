package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.options.Cookie;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.stream.*;
import static apimapper.Util.*;

/** 권한 재검증: 각 API 를 모든 권한의 인증 정보로 다시 호출해 접근 가능 여부를 판정하고, 숨은 경로 후보를 확인한다 */
final class Replay {
    // 다른 권한 계정의 세션이나 계정을 망가뜨리는 경로는 재호출하지 않는다
    static final Pattern NEVER = rx("logout|signout|withdraw|unregister|password|passwd|signup|register|refresh");
    static final Pattern PRIV = rx("rank|role|admin|level|grade|perm|authori|is_?admin|owner|privilege|group");
    private static final Pattern OBJECT = rx("\\{(id|uuid|hash|token)\\}");
    static final Set<String> ABSENT = Set.of("NOT_FOUND", "ERROR", "METHOD_NA");
    static final class AuthInfo { String authorization; Map<String, String> extra = new LinkedHashMap<>(); List<Cookie> cookies = List.of(); }

    final Cfg cfg; final List<Cfg.Role> roles; final Map<String, AuthInfo> auth; final Map<String, Integer> level = new HashMap<>(); String spaIndex;
    final Map<String, CompletableFuture<Object[]>> baseCache = new ConcurrentHashMap<>();
    Cfg.Role top;

    Replay(Cfg cfg, List<Cfg.Role> all, Map<String, AuthInfo> auth) {
        this.cfg = cfg; this.auth = auth;
        roles = all.stream().filter(r -> !r.disposable && !r.spent).toList(); // 일회용 계정은 이미 탈퇴했다
        all.stream().filter(r -> !r.disposable).forEach(r -> level.put(r.name, r.level));
        top = roles.stream().sorted((a, b) -> b.level - a.level).findFirst().orElse(null);
    }

    /** 재검증 직전에 권한별로 새로 로그인해 신선한 토큰과 쿠키를 얻는다 */
    static Map<String, AuthInfo> freshAuth(Cfg cfg, List<Cfg.Role> roles) {
        Map<String, AuthInfo> out = new LinkedHashMap<>();
        try (Session s = new Session(cfg)) {
            for (Cfg.Role role : roles) {
                if (role.disposable || role.spent) continue;
                AuthInfo a = new AuthInfo(); out.put(role.name, a);
                if (role.username == null) continue;
                BrowserContext c = s.browser.newContext(new com.microsoft.playwright.Browser.NewContextOptions().setIgnoreHTTPSErrors(true));
                scopeGuard(c, cfg);
                Auth.Store st = new Auth.Store(); Auth.sniff(c, st, cfg);
                Auth.Result r = Auth.login(c, cfg, role);
                for (int i = 0; i < 10 && st.authorization == null; i++) sleep(r.page(), 300); // 첫 화면 API 가 토큰 헤더를 보낼 때까지
                a.authorization = st.authorization; a.extra = new LinkedHashMap<>(st.extraHeaders); a.cookies = c.cookies();
                log("[replay] " + role.name + " 인증 준비: " + (r.ok() ? "ok" : "FAIL") + ", bearer=" + (a.authorization != null ? "yes" : "no") + ", cookies=" + a.cookies.size());
                c.close();
            }
        }
        return out;
    }

    private Map<String, String> headers(String url, Map<String, String> raw, String role, String ok, String ov) {
        Map<String, String> h = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        raw.forEach((k, v) -> {
            String l = k.toLowerCase(Locale.ROOT);
            if (l.matches("authorization|cookie|host|content-length|connection|accept-encoding") || k.startsWith(":")) return;
            if (l.startsWith("x-") && !l.contains("requested-with")) return; // 원래 요청자의 커스텀 헤더는 대상 권한의 것으로 바꾼다
            h.put(k, v);
        });
        AuthInfo a = auth.get(role);
        if (a != null) {
            if (a.authorization != null) h.put("authorization", a.authorization);
            h.putAll(a.extra);
            U u = U.of(url);
            String ck = a.cookies.stream().filter(c -> (u.hostname.equals(c.domain.replaceFirst("^\\.", "")) || u.hostname.endsWith(c.domain)) && u.pathname.startsWith(c.path == null ? "/" : c.path)).map(c -> c.name + "=" + c.value).collect(Collectors.joining("; "));
            if (!ck.isEmpty()) h.put("cookie", ck);
        }
        if (ok != null) h.put(ok, ov);
        return h;
    }
    private Res call(String method, String url, Map<String, String> h, String body) { return send(HTTP, method, url, h, body, 15000); }

    /** 권한이 없거나 로그인하지 않아 거부했다는 뜻의 코드와 문구 */
    private static final Pattern REFUSED = rx("forbidden|unauthori|not[_ ]authori|unauthenticated|denied|permission|privilege|log ?in required|(please|must|need to) (log|sign) ?in"
            + "|권한이?\\s*(없|부족|필요)|접근.{0,8}(거부|제한|불가|없)|로그인(이|을)? ?(필요|후|하세요|해 ?주|하지 않)|인증(이|을|정보가)? ?(필요|없|되지 않|받지 않)");
    static String classify(Res r, String spa) {
        int s = r.status();
        if (s == 0) return "ERROR"; if (s == 401) return "DENY_401"; if (s == 403) return "DENY_403"; if (s == 404) return "NOT_FOUND"; if (s == 405) return "METHOD_NA";
        if (s >= 300 && s < 400) return has(rx("login|signin"), r.h("location")) ? "DENY_REDIRECT" : "REDIRECT";
        if (s >= 500) return "ERROR_5XX"; if (s >= 400) return "CLIENT_" + s;
        if (r.ct().contains("text/html") && spa != null && r.body().equals(spa)) return "NOT_FOUND";
        if (r.ct().contains("json")) {
            JsonNode j = parse(r.body());
            if (j != null && j.isObject()) {
                String code = Stream.of("error", "code", "status").map(j::get).filter(n -> n != null && !n.isNull() && !(n.isBoolean() && !n.asBoolean()) && !(n.isTextual() && n.asText().isEmpty()) && !(n.isNumber() && n.asDouble() == 0)).findFirst().map(JsonNode::toString).orElse("");
                if (has(Pattern.compile("FORBIDDEN|UNAUTHORI|NOT[_ ]AUTHORI|DENIED|NO[_ ]PERMISSION|권한이?\\s*(없|부족)|접근이?\\s*(거부|불가|제한)"), code.toUpperCase(Locale.ROOT))) return "DENY_BODY";
                if (j.path("success").isBoolean() && !j.get("success").asBoolean()) { // 권한 때문이 아닌 실패(이미 저장된 값 등)는 거부로 적지 않는다
                    String why = Stream.of("code", "error", "errorCode", "status", "message", "msg", "detail", "reason").map(k -> j.path(k).toString()).collect(Collectors.joining(" "));
                    return has(REFUSED, why) || Stream.of("code", "errorCode", "status").anyMatch(k -> j.path(k).asText().matches("40[13]")) ? "DENY_BODY" : "CLIENT_" + s;
                }
            }
        }
        return "ALLOW";
    }
    static String shape(String text) { return parse(text) == null ? null : jsonKeys(text).stream().sorted().collect(Collectors.joining(",")); }

    ReplayResult run(List<Endpoint> inv, List<Candidate> cands) {
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            Res idx = send(HTTP_FOLLOW, "GET", cfg.target, Map.of(), null, 30000);
            spaIndex = idx.status() == 0 ? null : idx.body();
            ReplayResult out = new ReplayResult(); out.anyAuthRole = top == null ? null : top.name;
            // GET → POST/PUT/PATCH → DELETE (먼저 지우면 뒤 검증 대상이 사라짐)
            List<Endpoint> ordered = new ArrayList<>(inv);
            ordered.sort(Comparator.comparingInt(e -> READ.contains(e.method) ? 0 : e.method.equals("DELETE") ? 2 : 1));
            for (Endpoint ep : ordered) { Row row = check(ep, pool); out.results.add(row); out.results.addAll(peers(ep, row)); }

            // 관찰되지 않은 후보는 GET 으로 존재 여부만 확인. 탐침은 여러 개를 동시에 보내고, 도는 중에 새 후보가 생길 수 있어 빌 때까지 돈다
            List<Cfg.Role> quick = new ArrayList<>(); if (top != null) quick.add(top);
            roles.stream().filter(r -> r.level == 0).findFirst().ifPresent(quick::add);
            Queue<Candidate> q = new ConcurrentLinkedQueue<>(cands);
            Set<String> seenT = ConcurrentHashMap.newKeySet(), known = inv.stream().map(e -> e.template).collect(Collectors.toSet()); cands.forEach(c -> seenT.add(c.template));
            List<ProbeRow> probes = Collections.synchronizedList(out.probes);
            while (!q.isEmpty()) {
                List<Future<?>> fs = new ArrayList<>();
                for (int i = 0; i < Math.max(1, cfg.replay.concurrency); i++) fs.add(pool.submit(() -> { for (Candidate c; (c = q.poll()) != null; ) probe(c, quick, q, seenT, probes); }));
                for (var f : fs) join(f);
            }
            for (ProbeRow p : out.probes) out.probeExchanges.addAll(proven(p));
            out.probes.removeIf(p -> p.blockReason != null && known.contains(p.template)); // 다른 메서드로 이미 목록에 있는 주소
            for (ProbeRow p : out.probes) if ((p.blockReason != null || truthy(p.inconclusive)) && !known.contains(p.template)) p.recordState = "ADDRESS_ONLY";
            out.probes.sort((a, b) -> lc(a.template, b.template));
            out.results.sort((a, b) -> { int c = lc(a.template, b.template); return c != 0 ? c : lc(a.method, b.method); });
            long peer = out.results.stream().filter(r -> truthy(r.peer)).count();
            log("[replay] endpoints=" + (out.results.size() - peer) + ", 같은 직급의 주소=" + peer + ", candidate probes=" + out.probes.size() + " (존재 추정 " + out.probes.stream().filter(p -> p.exists).count() + ")");
            return out;
        } finally { pool.shutdownNow(); }
    }
    static void join(Future<?> f) { try { f.get(); } catch (ExecutionException e) { throw new RuntimeException(e.getCause()); } catch (InterruptedException e) { throw new RuntimeException(e); } }

    private Row check(Endpoint ep, ExecutorService pool) {
        Row row = new Row(); row.key = ep.key; row.method = ep.method; row.template = ep.template;
        List<Sample> usable = ep.samples.stream().filter(s -> level.containsKey(s.role) && s.status > 0).toList();
        if (ep.heldOnly || usable.isEmpty()) { // 보류만 하고 보낸 적 없는 API, 일회용 계정만 부른 API 는 재호출하지 않는다
            row.sampleUrl = ep.samples.get(0).url; row.sampleRole = ep.samples.get(0).role; row.held = ep.heldOnly;
            for (var r : roles) row.roles.put(r.name, cell(ep, r, ep.heldOnly ? "SKIPPED_HELD" : "SKIPPED_UNSAFE"));
            return row;
        }
        List<Sample> good = usable.stream().filter(s -> s.status < 400).toList();
        Sample sm = (good.isEmpty() ? usable : good).stream().sorted((a, b) -> level.get(b.role) - level.get(a.role)).findFirst().get(); // 가장 높은 권한이 성공한 샘플
        row.sampleUrl = sm.url; row.sampleRole = sm.role;
        boolean safe = READ.contains(ep.method);
        boolean wanted = listed(ep.method) || cfg.replay.allowUnsafeMethods && !safe && !ep.method.equals("DELETE") && !has(NEVER, ep.template);
        boolean testable = wanted && Guard.mayCall(ep.method, sm.url, sm.postData); // 삭제, 결제, 제외 범위는 다시 보내지 않는다 (3.7.2)
        String owner = shape(sm.resBody);
        Map<String, Cell> cells = new ConcurrentHashMap<>();
        java.util.function.Consumer<Cfg.Role> one = role -> {
            if (!testable) { cells.put(role.name, cell(ep, role, "SKIPPED_UNSAFE")); return; }
            cells.put(role.name, again(ep, role, sm, sm.url, owner));
        };
        // 조회는 계정별로 동시에, 쓰기는 앞 계정의 결과가 뒤 계정에 영향을 주므로 차례로
        if (safe) { var fs = roles.stream().map(r -> pool.submit(() -> one.accept(r))).toList(); fs.forEach(Replay::join); } else roles.forEach(one);
        roles.forEach(r -> row.roles.put(r.name, cells.get(r.name)));
        if (testable && cfg.replay.tamperHeaders) { // 하위 권한 요청에 상위 권한의 헤더 값을 넣어 본다
            Map<String, String> hs = new LinkedHashMap<>();
            sm.rawReqHeaders.forEach((k, v) -> { if (k.toLowerCase(Locale.ROOT).startsWith("x-") && has(PRIV, k)) hs.put(k, v); });
            cfg.privHeaders.forEach((k, v) -> { if (hs.keySet().stream().noneMatch(k::equalsIgnoreCase)) hs.put(k, v); });
            int max = roles.stream().mapToInt(r -> r.level).max().orElse(0);
            hs.forEach((k, v) -> {
                Set<String> vals = new LinkedHashSet<>(); if (v != null && !v.isEmpty()) { vals.add(v); if (v.matches("\\d+")) vals.add(String.valueOf(max)); }
                for (var role : roles) {
                    if (role.level >= level.get(sm.role) || row.roles.get(role.name).result.equals("ALLOW")) continue;
                    for (String val : vals) {
                        Res r = call(ep.method, sm.url, headers(sm.url, sm.rawReqHeaders, role.name, k, val), sm.postData);
                        Tamper t = new Tamper(); t.role = role.name; t.header = k; t.value = val; t.result = classify(r, spaIndex); t.status = r.status();
                        row.tamper.add(t);
                        if (t.result.equals("ALLOW")) break;
                    }
                }
            });
        }
        return row;
    }
    /** replay.methods 에 있어 다시 부를 메서드인지 */
    private boolean listed(String method) { return cfg.replay.methods.stream().anyMatch(m -> m.equalsIgnoreCase(method)); }
    /** 한 계정으로 다시 부르고 요청과 응답을 남긴다 */
    private Cell again(Endpoint ep, Cfg.Role role, Sample sm, String url, String owner) {
        Map<String, String> h = headers(url, sm.rawReqHeaders, role.name, null, null); Res r = call(ep.method, url, h, sm.postData);
        Cell c = cell(ep, role, classify(r, spaIndex)); keep(c, url, h, sm.postData, r);
        c.status = r.status(); c.sameShapeAsOwner = c.result.equals("ALLOW") && owner != null && owner.equals(shape(r.body()));
        nap(cfg.replay.delayMs);
        return c;
    }
    /** 번호가 든 조회 주소는 같은 직급의 다른 계정이 본 것도 부른다. 두 계정 사이에 한 번이고, 직접 봤거나 이미 부른 주소는 다시 부르지 않는다 */
    private List<Row> peers(Endpoint ep, Row main) {
        Map<String, Row> out = new LinkedHashMap<>();
        if (!READ.contains(ep.method) || !listed(ep.method) || !has(OBJECT, ep.template)) return List.of();
        for (var own : roles) {
            List<Sample> good = ep.samples.stream().filter(s -> own.name.equals(s.role) && s.status > 0 && s.status < 400).toList();
            if (good.isEmpty() || own.level == 0) continue;
            Sample sm = good.get(0); Set<String> urls = good.stream().map(s -> s.url).collect(Collectors.toCollection(LinkedHashSet::new));
            if (ep.byRole.get(own.name).statuses.keySet().stream().allMatch(s -> s.matches("[23]\\d\\d"))) urls.addAll(ep.byRole.get(own.name).urls); // 샘플은 둘까지만 남는다
            for (var role : roles) {
                if (role == own || role.level != own.level) continue;
                List<String> fresh = urls.stream().filter(u -> !saw(ep, role.name, u) && Guard.mayCall(ep.method, u, sm.postData)).toList();
                Cell first = main.roles.get(role.name);
                if (fresh.isEmpty() || first != null && first.url != null && fresh.stream().anyMatch(u -> path(u).equals(path(first.url)))) continue;
                Row row = out.computeIfAbsent(fresh.get(0), u -> { Row n = new Row(); n.key = ep.key; n.method = ep.method; n.template = ep.template; n.sampleUrl = u; n.sampleRole = own.name; n.peer = true; return n; });
                row.roles.put(role.name, again(ep, role, sm, row.sampleUrl, shape(sm.resBody)));
            }
        }
        return new ArrayList<>(out.values());
    }
    private static String path(String url) { return url.replaceFirst("[?#].*\\z", ""); }
    private static boolean saw(Endpoint ep, String role, String url) { ByRole r = ep.byRole.get(role); return r != null && r.allUrls.stream().anyMatch(u -> path(u).equals(path(url))); }
    private static Cell cell(Endpoint ep, Cfg.Role r, String result) { Cell c = new Cell(); c.observed = ep.byRole.containsKey(r.name); c.result = result; return c; }

    /** 역할을 바꿔 다시 부른 요청과 응답을 남긴다. 토큰과 쿠키는 자르지 않는다 (명세 C.6) */
    static void keep(Cell c, String url, Map<String, String> h, String body, Res r) {
        c.url = url; c.reqHeaders = new LinkedHashMap<>(h); c.postData = body; c.ts = System.currentTimeMillis();
        if (r.status() == 0) return;
        c.resHeaders = r.flat(); c.resBody = truncate(r.body(), MAX_BODY); c.timeMs = r.timeMs(); c.resSizeBytes = r.size(); c.resTruncated = r.body().length() > MAX_BODY;
    }

    private Res get(String url, Cfg.Role role) { return call("GET", url, headers(url, Map.of("accept", "application/json"), role.name, null, null), null); }
    /** 탐침의 요청과 응답을 크롤 기록과 같은 모양으로 남긴다 */
    private Res ask(ProbeRow row, String url, Cfg.Role role) {
        Map<String, String> h = headers(url, Map.of("accept", "application/json"), role.name, null, null); Res r = call("GET", url, h, null);
        if (r.status() == 0) return r;
        Exchange x = new Exchange(); x.role = role.name; x.action = "probe"; x.method = "GET"; x.url = url; x.resourceType = "probe"; x.reqHeaders = new LinkedHashMap<>(h); x.ts = System.currentTimeMillis();
        x.status = r.status(); x.resHeaders = r.flat(); x.resBody = truncate(r.body(), MAX_BODY);
        x.timeMs = r.timeMs(); x.resSizeBytes = r.size(); x.resTruncated = r.body().length() > MAX_BODY;
        row.calls.add(x);
        return r;
    }
    /** 응답으로 있는 것이 확인된 탐침만: 성공했거나, 값이 틀렸거나 권한이 없다고 답한 것. 401 과 오류(5xx)만 받은 것은 진짜인지 알 수 없다. 역할별 404 와 500번대는 마지막에 고른 주소로 보낸 것만 남긴다 */
    static List<Exchange> proven(ProbeRow row) {
        List<Exchange> all; synchronized (row.calls) { all = new ArrayList<>(row.calls); }
        if (!row.exists || row.roles.values().stream().noneMatch(c -> truthy(c.differs) && c.result.matches("ALLOW|CLIENT_\\d+|DENY_403|DENY_BODY"))) return List.of();
        all.removeIf(x -> { Cell c = row.roles.get(x.role); return (x.status == 404 || x.status >= 500) && !x.url.equals(c != null && c.url != null ? c.url : row.url); });
        all.sort(Comparator.comparingInt(x -> x.status < 300 ? 0 : 1));
        return all;
    }
    /** 기준선: 같은 부모 아래 '일부러 없는 경로'의 응답(상태 코드, 본문 구조). 후보 응답이 이것과 다를 때만 존재로 본다 */
    private Object[] baseline(String url, Cfg.Role role) {
        U u = U.of(url);
        String parent = u.pathname.replaceFirst("/[^/]*\\z", ""), k = parent + "|" + role.name;
        CompletableFuture<Object[]> mine = new CompletableFuture<>(), old = baseCache.putIfAbsent(k, mine);
        if (old != null) return old.join();
        Res r = get(u.origin() + parent + "/zz" + Long.toString(ThreadLocalRandom.current().nextLong(1L << 40), 36), role);
        Object[] v = {r.status(), shape(r.body())};
        mine.complete(v);
        return v;
    }
    private void probe(Candidate c, List<Cfg.Role> quick, Queue<Candidate> q, Set<String> seenT, List<ProbeRow> out) {
        ProbeRow row = new ProbeRow(); row.template = c.template; row.source = c.source;
        row.url = c.url != null ? c.url : U.of(c.template.replaceAll("\\{[a-z]+\\}", "1"), cfg.target).href();
        if (!Guard.mayCall("GET", row.url, null)) { // 웹에서 찾은 주소는 부르지 않았다는 것과 이유를 남긴다. 사전으로 만든 주소는 남기지 않는다
            if (!c.dictionary && Guard.zone(row.url, cfg) != Guard.Zone.OUT) { row.blockReason = Guard.why(cfg, new Guard.Who(), "GET", row.url, null); out.add(row); }
            return;
        }
        String url = row.url;
        java.util.function.Consumer<Cfg.Role> one = role -> {
            Res r = ask(row, url, role); Object[] b = baseline(url, role);
            Cell x = new Cell(); x.result = classify(r, spaIndex); x.status = r.status(); x.baseline = (Integer) b[0];
            x.differs = r.status() != (Integer) b[0] || r.status() < 300 && !Objects.equals(shape(r.body()), b[1]);
            row.roles.put(role.name, x);
            nap(cfg.replay.delayMs);
        };
        List<Cfg.Role> first = c.dictionary ? quick : roles; // 사전 후보는 최고 권한과 비로그인으로 먼저 보고, 있을 때만 나머지까지
        first.forEach(one);
        java.util.function.BooleanSupplier hit = () -> row.roles.values().stream().anyMatch(r -> truthy(r.differs) && !ABSENT.contains(r.result));
        // 401 이나 500번대만으로는 있는지 알 수 없어, 다른 값으로 채운 주소도 불러 본다
        java.util.function.BooleanSupplier sure = () -> row.roles.values().stream().anyMatch(r -> truthy(r.differs) && !ABSENT.contains(r.result) && !unsure(r));
        for (String alt : c.altUrls) {
            if (sure.getAsBoolean()) break;
            Res r = ask(row, alt, top);
            if (r.status() == (Integer) baseline(alt, top)[0] || ABSENT.contains(classify(r, spaIndex))) continue;
            row.url = alt;
            for (var role : roles) {
                Res r2 = role == top ? r : ask(row, alt, role); int b2 = (Integer) baseline(alt, role)[0];
                Cell x = new Cell(); x.result = classify(r2, spaIndex); x.status = r2.status(); x.baseline = b2; x.differs = r2.status() != b2; row.roles.put(role.name, x);
            }
        }
        for (var role : roles) { // 계정마다 자기 값으로 채운 주소로 확인 (본인 것만 보이는 자원)
            if (sure.getAsBoolean()) break;
            String ru = c.roleUrls.get(role.name);
            if (ru == null || ru.equals(row.url)) continue;
            Res r2 = ask(row, ru, role); int b2 = (Integer) baseline(ru, role)[0]; String res2 = classify(r2, spaIndex);
            if (r2.status() == b2 || ABSENT.contains(res2)) continue;
            Cell x = new Cell(); x.result = res2; x.status = r2.status(); x.baseline = b2; x.differs = true; x.url = ru; row.roles.put(role.name, x);
        }
        if (c.dictionary && hit.getAsBoolean()) roles.stream().filter(r -> !first.contains(r)).forEach(one);
        decide(row, hit.getAsBoolean(), c.dictionary);
        if (c.dictionary && !row.exists && row.inconclusive == null) return; // 사전 후보 중 없는 것은 남기지 않는다
        out.add(row);
        String last = c.template.substring(c.template.lastIndexOf('/') + 1);
        if (row.exists && !last.matches("\\{.*\\}") && !c.suffixed && row.roles.values().stream().anyMatch(r -> r.result.equals("ALLOW")))
            for (String w : cfg.probe.suffixWords) { // 새로 확인한 경로에도 접미 단어를 붙여 한 단계 더
                String t = c.template + w;
                if (ApiDocs.forbidden(t) || !seenT.add(t)) continue;
                Candidate n = new Candidate(); n.template = t; n.url = url.replaceFirst("[?#].*\\z", "") + w; n.source = "dictionary(suffix, 2단계)"; n.dictionary = n.suffixed = true;
                q.add(n);
            }
    }

    private static boolean unsure(Cell c) { return c.result.matches("DENY_401|ERROR_5XX"); }
    /** 있는 주소인지 정한다. 401 이나 500번대만 온 것은 있는지 알 수 없다. 사전으로 만든 주소는 없는 주소와 다르게 답했을 때만 적는다 */
    static void decide(ProbeRow row, boolean hit, boolean dictionary) {
        row.exists = hit && row.roles.values().stream().anyMatch(c -> truthy(c.differs) && !ABSENT.contains(c.result) && !unsure(c));
        if (!row.exists && (hit || !dictionary && !row.roles.isEmpty() && row.roles.values().stream().allMatch(Replay::unsure))) row.inconclusive = true;
    }

    /** 재검증 결과에서 권한 이상 징후를 뽑는다 */
    static List<Issue> findIssues(List<Cfg.Role> roles, List<Endpoint> inv, ReplayResult rp) {
        Map<String, Integer> lv = new HashMap<>(); roles.forEach(r -> lv.put(r.name, r.level));
        Map<String, Endpoint> by = new HashMap<>(); inv.forEach(e -> by.put(e.key, e));
        List<Issue> out = new ArrayList<>();
        for (Row row : rp.results) {
            Endpoint ep = by.get(row.key);
            if (ep == null) continue;
            List<String> obs = ep.byRole.entrySet().stream().filter(e -> e.getValue().statuses.keySet().stream().mapToInt(Integer::parseInt).anyMatch(s -> s > 0 && s < 400)).map(Map.Entry::getKey).toList();
            if (obs.isEmpty()) continue;
            int min = obs.stream().mapToInt(r -> lv.getOrDefault(r, 0)).min().getAsInt();
            for (var role : roles) {
                Cell c = row.roles.get(role.name);
                if (c == null || !"ALLOW".equals(c.result)) continue;
                boolean peer = role.level > 0 && !role.name.equals(row.sampleRole) && lv.getOrDefault(row.sampleRole, -1) == role.level; // 화면에서 부른 적이 있어도 남의 주소일 수 있다
                if (truthy(c.observed) && !peer) continue;
                if (role.level < min) out.add(new Issue(role.level == 0 ? "high" : "medium", role.level == 0 ? "비인증 접근 가능" : "하위 권한 접근 가능 (수직 권한 상승 의심)", row.key, role.name, row.sampleUrl,
                        "화면에서는 " + String.join(", ", obs) + "만 호출했는데 " + role.name + " 권한으로 재호출해도 성공" + (truthy(c.sameShapeAsOwner) ? " (응답 구조 동일)" : "")));
                else if ((peer || role.level == min) && has(OBJECT, row.template)) {
                    if (!saw(ep, role.name, row.sampleUrl)) out.add(new Issue("medium", "같은 등급 타 사용자 객체 접근 (IDOR 의심)", row.key, role.name, row.sampleUrl, row.sampleRole + "의 객체를 " + role.name + "이 재호출해 성공. 공유 데이터인지 사람이 확인 필요"));
                }
            }
            for (Tamper t : row.tamper) if (t.result.equals("ALLOW")) out.add(new Issue("high", "권한 헤더 변조로 권한 상승", row.key, t.role, row.sampleUrl, t.role + " 요청에 " + t.header + ": " + t.value + " 를 넣자 거부 → 성공으로 바뀜"));
        }
        Map<String, List<String>> priv = new LinkedHashMap<>();
        for (Endpoint e : inv) Stream.of(e.query, e.body, e.headers).flatMap(Collection::stream).filter(n -> has(PRIV, n)).forEach(n -> priv.computeIfAbsent(n, k -> new ArrayList<>()).add(e.key));
        priv.forEach((n, e) -> out.add(new Issue("info", "권한 관련 파라미터/헤더 (변조 테스트 대상)", n, "-", "", e.size() + "개 엔드포인트에서 사용: " + e.stream().limit(6).collect(Collectors.joining(", ")) + (e.size() > 6 ? " …" : ""))));
        for (ProbeRow p : rp.probes) if (p.exists) {
            String al = p.roles.entrySet().stream().filter(e -> e.getValue().result.equals("ALLOW")).map(Map.Entry::getKey).collect(Collectors.joining(","));
            out.add(new Issue("info", "화면에서 호출되지 않은 숨은 API 후보", "GET " + p.template, al.isEmpty() ? "-" : al, p.url, "출처 " + p.source + "; " + p.roles.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().status).collect(Collectors.joining(" "))));
        }
        out.sort(Comparator.comparingInt(i -> List.of("high", "medium", "info").indexOf(i.severity)));
        return out;
    }
}
