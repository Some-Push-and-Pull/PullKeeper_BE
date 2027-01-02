package apimapper;

import com.sun.net.httpserver.HttpServer;
import com.microsoft.playwright.*;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** 자체 점검: 보내도 되는 요청인지, 비밀번호 가리기, 바뀐 버튼 찾기, 범위 밖 리다이렉트 차단, 늦은 응답의 동작 기록, 공개 API 문서 찾기, 역할별 화면 진입 판정, 화면 사진, 폼 제출, HAR 저장. 실행: java -cp ... apimapper.SelfTest */
public class SelfTest {
    static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }
    /** 놓쳤을 수 있는 것 (3.9.4): 부르지 않은 주소만 후보로 남기고, 새 API 가 더 늘지 않은 때를 찾는다 */
    static Model.Cell cell(String result) { var c = new Model.Cell(); c.result = result; return c; }
    static void missing() throws Exception {
        Model.Endpoint post = new Model.Endpoint(); post.key = "POST /api/send"; post.template = "/api/send"; Model.Endpoint probed = new Model.Endpoint(); probed.key = "GET /api/export"; probed.template = "/api/export"; probed.probed = true;
        List<Model.Candidate> cs = new ArrayList<>(); for (String t : List.of("/api/send", "/api/export", "/api/ghost", "/api/word")) { var c = new Model.Candidate(); c.template = t; c.source = "js-bundle"; c.dictionary = t.endsWith("word"); cs.add(c); }
        Model.ProbeRow gone = new Model.ProbeRow(); gone.template = "/api/ghost"; Model.Cell none = new Model.Cell(); none.result = "NOT_FOUND"; gone.roles.put("a", none);
        Model.Exchange x = new Model.Exchange(); x.role = "a"; x.method = "POST"; x.url = "http://h/api/send"; x.ts = 90_000;
        Model.Summary s = new Model.Summary(); s.role = "a"; s.ok = true; s.startedAt = 1; s.endedAt = 600_000;
        java.util.function.Supplier<Missing.Estimate> find = () -> Missing.find(List.of(s), List.of(x), List.of(post, probed), cs, List.of(gone), List.of());
        var e = find.get();
        eq(e.candidates().stream().map(Missing.Unlisted::path).toList(), List.of("/api/export"));
        gone.roles.put("anonymous", cell("DENY_401")); gone.roles.put("b", cell("DENY_REDIRECT")); eq(find.get().candidates().size(), 1); // 401 과 로그인 이동은 빼고 본다
        gone.roles.remove("a"); eq(find.get().candidates().size(), 2); gone.roles.put("a", none); // 모두 막혔으면 있는지 몰라 남긴다
        post.template = "/api/docs/{uuid}"; cs.get(1).template = "/api/docs/{id}"; eq(find.get().candidates().stream().map(Missing.Unlisted::path).toList(), List.of("/api/send")); // 변수 이름만 다르면 같은 주소
        eq(e.discovery().size(), 10); eq(e.discovery().get(0).total(), 0); eq(e.discovery().get(1).newApis(), 1); eq(e.discovery().get(9).total(), 1);
        eq(e.saturatedAt(), "1970-01-01T00:06:30Z"); s.endedAt = 200_000; eq(find.get().saturatedAt(), "1970-01-01T00:03:20Z"); // 5분이 지나기 전에 끝나면 끝난 때
        s.limit = "pages"; s.limitPage = "/b"; eq(find.get().saturatedAt(), null); eq(find.get().budget(), List.of(new Missing.Budget("a", "pages", "/b")));

        // 한도에 걸리면 열지 못한 화면과 누르지 못한 버튼을 남긴다
        String page = "<script>const u='/api/late'</script><a href=/one>1</a> <a href=/two>2</a> <button>가</button><p><button>나</button></p><div><b><button>다</button></b></div>";
        var web = srv(r -> send(r, 200, page));
        for (String limit : List.of("maxPagesPerRole", "maxClicksPerPage")) {
            java.nio.file.Path out = java.nio.file.Files.createTempDirectory("missing"), file = out.resolve("config.json");
            Util.M.writeValue(file.toFile(), Map.of("target", "http://127.0.0.1:" + web.getAddress().getPort() + "/", "outDir", out.toString(), "roles", List.of(Map.of("name", "anonymous", "level", 0)), "crawl", Map.of("readOnly", true, "screenshots", false, limit, 1), "discover", Map.of("useKatana", false, "dictionaryProbe", false)));
            Main.cfg = Cfg.load(file); Guard.active = Main.cfg; Throttle.begin(Main.cfg); Main.run();
            var j = Util.M.readTree(out.resolve("missing-estimate.json").toFile()); boolean pages = limit.startsWith("maxPages");
            eq(j.get("unvisited").size(), pages ? 2 : 0); eq(j.get("budget").size(), pages ? 1 : 0); eq(j.get("saturatedAt").isNull(), pages);
            eq(j.get("unclicked").get(0).get("reason").asText(), pages ? "화면 수 한도" : "동작 수 한도");
            Main.cfg = null; Guard.active = null;
        }
        web.stop(0);
        System.out.println("ok 놓쳤을 수 있는 것을 모음");
    }

    static String sim(List<String> items, String t, boolean last) {
        List<Model.Item> l = new ArrayList<>();
        for (String x : items) { var i = new Model.Item(); i.sig = "BUTTON||" + x + "|button#0"; i.text = x; l.add(i); }
        var r = Destructive.similar(l, "BUTTON||" + t + "|button#0", last); return r == null ? null : r.text;
    }
    static HttpServer srv(com.sun.net.httpserver.HttpHandler h) throws Exception { var s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/", h); s.setExecutor(Executors.newCachedThreadPool(r -> { var t = new Thread(r); t.setDaemon(true); return t; })); s.start(); return s; }
    static void send(com.sun.net.httpserver.HttpExchange x, int st, String b) throws java.io.IOException { byte[] d = b.getBytes(java.nio.charset.StandardCharsets.UTF_8); x.sendResponseHeaders(st, d.length == 0 ? -1 : d.length); x.getResponseBody().write(d); x.close(); }

    static String why(Cfg c, Guard.Who w, String m, String u) { return Guard.why(c, w, m, u, null); }
    static void learn(Cfg c, String m, String u, String body, long at) { c.owned.learn(m, u, 200, body, null, at, at); }
    static void guard() {
        Cfg c = new Cfg(); c.scope = List.of("www.example.co.kr"); String b = "https://www.example.co.kr";
        eq(Guard.zone(b + ":8443/x", c), Guard.Zone.IN); eq(Guard.zone("https://api.example.co.kr/x", c), Guard.Zone.SIBLING);
        eq(Guard.zone("https://other.co.kr/x", c), Guard.Zone.OUT); eq(Guard.zone("https://www.example.co.kr.evil.com/x", c), Guard.Zone.OUT);
        c.scope = List.of("mine.github.io"); eq(Guard.zone("https://yours.github.io/x", c), Guard.Zone.OUT);
        c.scope = List.of("www.example.co.kr");
        c.excluded = Guard.rules(List.of("/admin/system/*", "/a", "https://api.example.co.kr/*", "/#/hidden/*"));
        for (String u : List.of("/admin/system", "/admin/system/x?y=1", "/ADMIN//system/x", "/admin/%73ystem/x", "/admin/system;v=1/x", "/a", "/a/", "/a?x=1", "/#/hidden/z")) eq(Guard.excluded(b + u, c), true);
        for (String u : List.of("/admin/systems", "/api", "/a/b", "/")) eq(Guard.excluded(b + u, c), false);
        eq(Guard.excluded("https://api.example.co.kr/v1/z", c), true);
        System.out.println("ok 범위와 제외 범위");

        Guard.Who w = new Guard.Who(); w.role = new Cfg.Role(); w.role.username = "u1";
        eq(why(c, w, "POST", b + "/posts"), null); eq(why(c, w, "GET", b + "/posts/1/delete"), Guard.DANGEROUS); eq(why(c, w, "POST", b + "/payments"), Guard.DANGEROUS);
        eq(why(c, w, "PUT", b + "/users/me/password"), Guard.DANGEROUS); eq(why(c, w, "GET", b + "/admin/system/x"), Guard.EXCLUDED);
        // 원래 있던 것(5)은 막고, 도구가 만든 것(9)은 삭제 단계에서만 보낸다. 마지막 숫자는 시각
        learn(c, "GET", b + "/posts", "[{\"id\":5}]", 1); learn(c, "POST", b + "/posts", "{\"id\":9}", 2); learn(c, "POST", b + "/posts", "{\"id\":5}", 3);
        learn(c, "POST", b + "/carts/items", "{\"id\":1,\"items\":[]}", 4);
        eq(why(c, w, "DELETE", b + "/posts/9"), Guard.DANGEROUS); w.deletePhase = true;
        eq(why(c, w, "DELETE", b + "/posts/9"), null); eq(why(c, w, "DELETE", b + "/posts/5"), Guard.DANGEROUS); eq(why(c, w, "DELETE", b + "/carts/items/1"), Guard.DANGEROUS);
        eq(why(c, w, "DELETE", b + "/posts/9/comments/5"), null); eq(why(c, w, "DELETE", b + "/posts/5/comments/9"), Guard.DANGEROUS); // 만든 글의 아래는 되고, 원래 있던 글의 아래는 안 된다
        // 번호 이름이 다른 것(unitId), 한꺼번에 만든 것, 다른 계정의 조회 응답을 먼저 읽은 것
        learn(c, "POST", b + "/ops/org-units", "{\"data\":{\"unitId\":3}}", 10); eq(why(c, w, "DELETE", b + "/ops/org-units/3"), null); eq(why(c, w, "DELETE", b + "/ops/org-units/3/members/77"), null); eq(why(c, w, "DELETE", b + "/ops/org-units/4/members/77"), Guard.DANGEROUS);
        learn(c, "POST", b + "/documents/bulk", "{\"data\":{\"results\":[{\"documentId\":21},{\"documentId\":22}]}}", 11); eq(why(c, w, "DELETE", b + "/documents/22"), null);
        learn(c, "GET", b + "/messages", "[{\"messageId\":31}]", 13); learn(c, "POST", b + "/messages", "{\"messageId\":31}", 12); eq(why(c, w, "DELETE", b + "/messages/31"), null);
        // 같은 번호의 다른 댓글, 도구가 고치기만 한 글, 이름만 바꾼 사람 계정은 막는다
        learn(c, "POST", b + "/documents/21/comments", "{\"commentId\":7}", 14); eq(why(c, w, "DELETE", b + "/board/comments/7"), Guard.DANGEROUS); eq(why(c, w, "DELETE", b + "/comments/7"), null);
        learn(c, "PATCH", b + "/notes/6", "{}", 15); learn(c, "GET", b + "/notes", "[{\"id\":6,\"title\":\"apimapper-test\"},{\"id\":8,\"title\":\"apimapper-test\"}]", 16); eq(why(c, w, "DELETE", b + "/notes/6"), Guard.DANGEROUS); eq(why(c, w, "DELETE", b + "/notes/8"), null);
        learn(c, "GET", b + "/ops/users", "[{\"id\":2,\"name\":\"apimapper-test\"}]", 17); eq(why(c, w, "DELETE", b + "/ops/users/2"), Guard.DANGEROUS);
        eq(c.owned.others(b + "/documents/5", 3), List.of(b + "/documents/22", b + "/documents/21"));
        w.purge = true; eq(why(c, w, "PATCH", b + "/posts/5"), Guard.DANGEROUS); w.purge = false;
        c.crawl.readOnly = true;
        eq(why(c, w, "POST", b + "/posts"), Guard.SAFE_MODE); eq(why(c, w, "DELETE", b + "/posts/9"), Guard.DANGEROUS); eq(why(c, w, "GET", b + "/posts"), null);
        eq(why(c, w, "POST", b + "/auth/login"), Guard.SAFE_MODE); w.login = true; eq(why(c, w, "POST", b + "/auth/login"), null); eq(why(c, w, "POST", b + "/posts"), Guard.SAFE_MODE);
        w.login = false; eq(why(c, w, "POST", b + "/auth/refresh"), null); eq(why(c, w, "DELETE", b + "/sessions/3"), Guard.DANGEROUS);
        System.out.println("ok 막는 이유와 도구가 만든 데이터");
    }
    static void mask() throws Exception {
        Mask.add("Ab1!x/y z&\"q"); Mask.add("admin");
        for (String s : List.of("p=Ab1!x/y z&\"q", "p=Ab1%21x%2Fy+z%26%22q", "p=Ab1!x%2fy%20z%26%22q", "{\"k\":\"Ab1!x/y z&\\\"q\"}")) eq(Mask.text(s).contains("[가림:비밀번호:12]") && !Mask.text(s).contains("Ab1"), true);
        eq(Mask.text("{\"newPassword\":\"zz\",\"token\":\"t\"}"), "{\"newPassword\":\"[가림:비밀번호:2]\",\"token\":\"t\"}");
        eq(Mask.content("/api/admin?id=admin&pwd=1234"), "/api/admin?id=[가림:비밀번호:5]&pwd=[가림:비밀번호:4]"); eq(Mask.text("role admin"), "role admin");
        // 화면 주소는 JSON 의 이름 자리에도 쓴다
        String page = "/reset/Zq9!kept_pw"; Mask.add("Zq9!kept_pw"); Model.Endpoint e = new Model.Endpoint(); e.pages.put(page, List.of("load")); Model.Summary sum = new Model.Summary(); sum.screens.put(page, "1.png");
        for (Object o : List.of(e, sum, Map.of("paths", Map.of(page, Map.of())), Util.M.convertValue(Map.of(page, List.of(1)), Object.class))) { String j = Util.OUT.writeValueAsString(o); eq(j.contains("kept_pw"), false); eq(j.contains("\"/reset/[가림:비밀번호:11]\":"), true); }
        Mask.add("Kept2026Word"); eq(Crawl.shotName(page), "reset_11"); eq(Crawl.shotName("/reset/Kept2026Word"), "reset_12"); eq(Crawl.shotName("/orders/{id}?tab=1"), "orders_{id}_tab_1"); // 캡처 파일의 이름
        eq(Util.OUT.writeValueAsString(Map.of("/admin/users", 1)), "{\"/admin/users\":1}");
        System.out.println("ok 비밀번호 가리기");
    }

    static Util.Res res(int st, String body, String... h) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (int i = 0; i < h.length; i += 2) m.computeIfAbsent(h[i], k -> new ArrayList<>()).add(h[i + 1]);
        return new Util.Res(st, m, body);
    }
    static Model.Fp tech(Util.Res root, Util.Res err, String... scripts) { var f = new Model.Fp(); f.scripts.addAll(List.of(scripts)); TechStack.identify(f, root, err); return f; }
    static String names(Model.Fp f) { return String.join(",", f.techStack.stream().map(t -> t.kind + "=" + t.name).toList()); }
    static final Util.Res NONE = res(0, "");
    static void stack() throws Exception {
        String root = "<div id=\"root\"></div>", ng = "<app-root></app-root><script src=\"main.js\" type=\"module\"></script>";
        // PushMe 모양. 버전을 알려 주는 헤더가 없어도 Spring 까지는 안다
        String[] spring = {"vary", "Origin", "vary", "Access-Control-Request-Method", "vary", "Access-Control-Request-Headers", "x-xss-protection", "0"};
        eq(names(tech(res(200, root, "server", "nginx/1.18.0"), res(401, "{}", spring), "/assets/index-CSDLbxnF.js")), "frontend=React,backend=Java/Spring,webServer=nginx,buildTool=Vite");
        var f = tech(res(200, root, "server", "nginx/1.18.0"), res(404, "<h1>Whitelabel Error Page</h1>", "server", "nginx/1.18.0", "set-cookie", "JSESSIONID=secret; Path=/"));
        eq(names(f), "frontend=React,backend=Spring Boot,webServer=nginx"); eq(f.techStack.get(1).evidence.size(), 2); eq(f.techStack.toString().contains("secret") || f.techStack.get(1).evidence.toString().contains("secret"), false);
        eq(f.versionLeaks.size(), 1); eq(f.versionLeaks.get(0).value, "nginx/1.18.0"); eq(tech(res(200, "", "server", "nginx"), NONE).versionLeaks.size(), 0);
        // Juice Shop 모양. type=module 만으로 Vite 라고 하지 않는다
        eq(names(tech(res(200, ng), res(500, "<title>Error: Unexpected path: /api/x</title><h1>OWASP Juice Shop (Express ^4.21.0)</h1>"), "main.js")), "frontend=Angular,backend=Express");
        eq(names(tech(res(200, ""), res(404, "<pre>Cannot GET /api/x</pre>"))), "backend=Express");
        eq(names(tech(res(200, ""), res(404, "{\"detail\":\"Not Found\"}"))), "backend=FastAPI"); eq(names(tech(res(200, ""), res(404, "{\"detail\":\"Not found.\"}"))), "backend=백엔드 미식별");
        eq(names(tech(res(200, "", "set-cookie", "csrftoken=a", "set-cookie", "x=1"), NONE)), "backend=Django"); eq(names(tech(res(200, "", "set-cookie", "PHPSESSID=a"), NONE)), "backend=PHP");
        eq(names(tech(res(200, "<script id=\"__NEXT_DATA__\"></script><div id=\"root\">"), NONE, "/_next/static/a.js")), "frontend=Next.js,backend=백엔드 미식별"); eq(names(tech(res(200, ""), NONE, "/_nuxt/a.js")), "frontend=Nuxt,backend=백엔드 미식별");
        eq(names(tech(res(200, "<meta content='Hugo 0.120.4' name='generator'>"), NONE)), "backend=백엔드 미식별,buildTool=Hugo");
        eq(names(tech(res(200, "Cannot GET /x"), res(200, "Cannot GET /x"))), "backend=백엔드 미식별"); // 첫 화면과 같은 응답은 오류 페이지가 아니다

        // 오류 페이지 요청은 한 번만, 제외 범위에 있으면 보내지 않는다
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        var s = srv(x -> { calls.add(x.getRequestMethod() + " " + x.getRequestURI()); send(x, x.getRequestURI().getPath().equals("/") ? 200 : 404, "Cannot GET /"); });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.discover.probeWellKnown = false; Guard.active = c;
        Discover.fingerprint(c); eq(calls, List.of("GET /", "GET " + TechStack.MISSING_PATH));
        calls.clear(); c.excluded = Guard.rules(List.of("/api/*")); eq(Discover.fingerprint(c).errorPage, null); eq(calls, List.of("GET /"));
        Guard.active = null; s.stop(0);
        System.out.println("ok 기술 스택 식별과 추가 요청 횟수");
    }

    /** 종류에 맞는 수집 설정 고르기와 적용 (T60) */
    static void site() throws Exception {
        String spa = "<div id=\"root\"></div><script type=\"module\" src=\"a.js\"></script>";
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(); String to = Map.of("/", "/app/", "/far", "http://out.invalid/", "/no", "/ex/a", "/loop", "/loop").get(p);
            if (to != null) { x.getResponseHeaders().add("location", to); send(x, 302, ""); return; }
            send(x, p.startsWith("/api") ? 404 : 200, p.equals("/app/") ? spa : p.equals("/app/a.js") ? "f('/api/docs')" : p.equals("/ssr") ? "<div id=\"app\">" + "글".repeat(500) + "</div>" : "");
        });
        Cfg c = new Cfg(); String base = "http://127.0.0.1:" + s.getAddress().getPort(); c.scope = List.of("127.0.0.1"); c.discover.probeWellKnown = false; c.excluded = Guard.rules(List.of("/ex/*")); Guard.active = c;
        // 첫 주소가 넘어가면 도착한 화면으로 판별하고, 스크립트도 그 주소를 기준으로 찾는다
        c.target = base + "/"; var f = Discover.fingerprint(c);
        eq(f.landed, base + "/app/"); eq(f.type.startsWith("SPA"), true); eq(f.siteProfile + " " + f.appliedProfile, "spa spa"); eq(f.siteProfileReason.contains("reactRoot"), true); eq(Discover.scanBundles(c, f).candidates.get(0).path, "/api/docs");
        // 모르면 혼합형을 고르고 이번에는 SPA 설정으로 돈다. 범위 밖과 제외 범위로는 따라가지 않는다
        c.target = base + "/ssr"; f = Discover.fingerprint(c); eq(f.landed, null); eq(f.siteProfile + " " + f.appliedProfile, "hybrid spa");
        for (String p : List.of("/far", "/no", "/loop")) { c.target = base + p; f = Discover.fingerprint(c); eq(f.landed, null); eq(f.status, 302); eq(f.siteProfile, "hybrid"); }
        Guard.active = null; s.stop(0);

        // 설정 파일에 적은 값이 먼저고, 안전 모드 같은 값은 종류별 설정이 바꾸지 못한다
        for (String n : List.of("spa", "ssr", "hybrid")) for (var e : Map.of("crawl", List.of("maxPagesPerRole", "maxActionsPerRole", "maxMinutesPerRole", "maxClicksPerPage"), "discover", List.of("jsBundles", "useKatana")).entrySet())
            for (var it = Util.M.readTree(Cfg.root().resolve("profiles/site-" + n + ".json").toFile()).path(e.getKey()).fieldNames(); it.hasNext(); ) eq(e.getValue().contains(it.next()), true);
        java.nio.file.Path cf = java.nio.file.Files.createTempFile("site", ".json");
        java.nio.file.Files.writeString(cf, "{\"target\":\"http://h/\",\"crawl\":{\"readOnly\":true,\"maxPagesPerRole\":7}}");
        Cfg l = Cfg.load(cf); l.site("spa"); java.nio.file.Files.delete(cf);
        eq(l.crawl.maxPagesPerRole + " " + l.crawl.maxActionsPerRole + " " + l.crawl.maxMinutesPerRole + " " + l.crawl.readOnly + " " + l.discover.useKatana, "7 1200 25.0 true false");
        // 종류별 설정 파일이 없거나 깨졌으면 엔진의 기본값으로 이어 간다
        java.nio.file.Path bad = Cfg.root().resolve("profiles/site-selftest.json"); int pages = new Cfg().crawl.maxPagesPerRole;
        try {
            for (String b : new String[]{null, "", "{\"crawl\":", "{\"crawl\":{\"maxPagesPerRole\":9},\"discover\":{\"jsBundles\":\"x\"}}"}) {
                if (b != null) java.nio.file.Files.writeString(bad, b);
                Cfg d = new Cfg(); boolean js = d.discover.jsBundles; eq(d.site("selftest"), false); eq(d.crawl.maxPagesPerRole, pages); eq(d.discover.jsBundles, js);
            }
        } finally { java.nio.file.Files.deleteIfExists(bad); }
        System.out.println("ok 사이트 종류별 수집 설정");
    }

    static void docs() throws Exception {
        java.util.function.BiFunction<Integer, String, Util.Res> json = (s, b) -> res(s, b, "content-type", "application/json");
        String doc = "{\"openapi\":\"3.0.1\",\"servers\":[{\"url\":\"/api\"}],\"paths\":{\"/docs/{docId}\":{\"get\":{},\"delete\":{},\"parameters\":[]},\"/hidden\":{\"get\":{}}}}";
        eq(ApiDocs.judge("/v3/api-docs", json.apply(200, doc), 401), ApiDocs.FOUND);
        // 없는 주소에 첫 화면이나 401 을 주는 웹에서 문서가 있다고 하지 않는다
        eq(ApiDocs.judge("/docs", res(200, "<div id=root></div>", "content-type", "text/html"), 404), ApiDocs.NONE); eq(ApiDocs.judge("/docs", res(200, doc, "content-type", "text/html"), 404), ApiDocs.NONE);
        eq(ApiDocs.judge("/api/docs", json.apply(200, "{\"data\":[]}"), 404), ApiDocs.UNKNOWN); eq(ApiDocs.judge("/api/docs", json.apply(200, "{\"paths\":3}"), 404), ApiDocs.UNKNOWN);
        eq(ApiDocs.judge("/api/docs", json.apply(401, "{}"), 401), ApiDocs.UNKNOWN); eq(ApiDocs.judge("/api/docs", json.apply(401, "{}"), 404), ApiDocs.RESTRICTED); eq(ApiDocs.judge("/api/docs", json.apply(403, "{}"), 0), ApiDocs.UNKNOWN);
        eq(ApiDocs.judge("/docs", json.apply(404, doc), 404), ApiDocs.NONE); eq(ApiDocs.judge("/docs", NONE, 404), ApiDocs.UNKNOWN); eq(ApiDocs.judge("/docs", res(500, "x"), 500), ApiDocs.UNKNOWN);
        eq(ApiDocs.judge("/graphql", json.apply(400, "{\"errors\":[{\"message\":\"Must provide query\"}]}"), 404), ApiDocs.GRAPHQL); eq(ApiDocs.judge("/api", json.apply(400, "{\"errors\":[{\"message\":\"x\"}]}"), 404), ApiDocs.UNKNOWN);

        Cfg c = new Cfg(); c.scope = List.of("h"); Set<String> ps = new LinkedHashSet<>();
        eq(ApiDocs.read(c, "http://h/v3/api-docs", Util.parse(doc), ps), 3); eq(ps, Set.of("/api/docs/{docId}", "/api/hidden")); ps.clear();
        eq(ApiDocs.read(c, "http://h/v2/api-docs", Util.parse("{\"swagger\":\"2.0\",\"basePath\":\"/v1/\",\"paths\":{\"/a\":{\"post\":{}}}}"), ps), 1); eq(ps, Set.of("/v1/a")); ps.clear();
        eq(ApiDocs.read(c, "http://h/openapi.json", Util.parse(doc.replace("\"/api\"", "\"https://other.test/api\"")), ps), 3); eq(ps, Set.of()); // 다른 호스트의 API 는 후보로 넘기지 않는다

        // 문서나 자바스크립트에 적혀 있어도 /actuator 아래는 mappings 말고는 부르지 않는다
        for (String p : List.of("/actuator/env", "/api/actuator/heapdump", "/Actuator/env/", "/actuator/{name}", "/manage/actuator/metrics/jvm", "/actuator/mappings2")) eq(p + ApiDocs.forbidden(p), p + true);
        for (String p : List.of("/actuator", "/actuator/", "/actuator/mappings", "/api/actuator/mappings/", "/actuators/1")) eq(p + ApiDocs.forbidden(p), p + false);
        eq(ApiDocs.read(c, "http://h/v3/api-docs", Util.parse("{\"openapi\":\"3\",\"paths\":{\"/actuator/env\":{\"get\":{}},\"/actuator/mappings\":{\"get\":{}},\"/a\":{\"get\":{}}}}"), ps), 3); eq(ps, Set.of("/actuator/mappings", "/a"));
        var js = new Model.Discovered(); for (String[] k : new String[][]{{"/api/actuator/env", "unknown"}, {"/actuator/heapdump", "unknown"}, {"/actuator/env", "route"}, {"/api/ok", "unknown"}}) { var pc = new Model.PathCand(); pc.path = k[0]; pc.kind = k[1]; js.candidates.add(pc); }
        eq(Normalize.unobserved(List.of(), js, new Model.Katana(), "/api").stream().map(x -> x.template).toList(), List.of("/api/ok")); var t0 = new Cfg(); t0.target = "http://h/"; eq(Normalize.routeSeeds(js, new Model.Katana(), t0, "/api"), List.of());

        // 식별한 백엔드의 주소부터 부르고, 막힌 actuator 주소는 목록에 없다
        var spring = new Model.Tech(); spring.kind = TechStack.BACKEND; spring.name = "Java/Spring"; var fast = new Model.Tech(); fast.kind = TechStack.BACKEND; fast.name = "FastAPI";
        eq(ApiDocs.order(List.of(spring)).subList(0, 2), List.of("/v3/api-docs", "/api/v3/api-docs")); eq(ApiDocs.order(List.of(spring)).get(10), "/graphql"); eq(ApiDocs.order(List.of(fast)).get(0), "/openapi.json");
        eq(ApiDocs.order(List.of()).stream().filter(p -> p.contains("actuator")).sorted().toList(), List.of("/actuator", "/actuator/mappings", "/api/actuator", "/api/actuator/mappings"));

        // 모든 주소에 첫 화면을 주는 웹: 문서만 확보로 적고, 문서 요청은 20번까지, 제외 범위는 부르지 않는다
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        var s = srv(x -> { String p = x.getRequestURI().getPath(); calls.add(x.getRequestMethod() + " " + p); boolean d = p.equals("/api/v3/api-docs"); boolean act = p.equals("/actuator"); x.getResponseHeaders().add("content-type", d || act ? "application/json" : "text/html"); send(x, 200, d ? doc : act ? "{\"_links\":{}}" : p.equals("/swagger-ui/index.html") ? "<title>Swagger UI</title>" : "<div id=\"root\"></div>"); });
        c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.excluded = Guard.rules(List.of("/api/actuator/*")); Guard.active = c;
        var f = Discover.fingerprint(c);
        eq(f.apiDocs.stream().filter(d -> d.result.equals(ApiDocs.FOUND)).map(d -> d.path + " " + d.endpointCount).toList(), List.of("/api/v3/api-docs 3")); eq(f.apiDocs.size(), 19); eq(calls.stream().filter(x -> x.equals("GET " + ApiDocs.MISSING_PAGE)).count(), 1L); // 없는 화면 주소 한 번도 20번 안에 센다
        eq(f.wellKnown.stream().map(w -> w.path).toList(), List.of("/api/v3/api-docs", "/swagger-ui/index.html", "/actuator")); // 로그인 없이 열린 주소는 문서가 아니어도 적고, 첫 화면은 적지 않는다
        eq(calls.size(), 2 + Discover.WELL_KNOWN.size() + 20); eq(calls.stream().allMatch(x -> x.startsWith("GET ")), true); eq(calls.stream().anyMatch(x -> x.contains("/api/actuator")), false);
        // 문서의 주소는 화면 후보가 아니라 API 후보로 넘어간다
        var disc = Discover.scanBundles(c, f); var none = new Model.Katana();
        eq(Normalize.unobserved(List.of(), disc, none, "").stream().map(x -> x.template + " " + x.source).toList(), List.of("/api/docs/{id} api-doc", "/api/hidden api-doc")); eq(Normalize.unobserved(List.of(), disc, none, "/api").size(), 2);
        eq(Normalize.routeSeeds(disc, none, c, ""), List.of());
        c.discover.jsBundles = false; f.scripts.add("a.js"); int n0 = calls.size(); eq(Discover.scanBundles(c, f).candidates.stream().map(x -> x.path + " " + x.kind).sorted().toList(), List.of("/api/docs/{docId} api-doc", "/api/hidden api-doc")); eq(calls.size(), n0); // 번들을 읽지 않아도 문서의 주소는 넘긴다
        s.stop(0);

        // /api 밖만 401 로 지키는 웹과 /api 만 지키는 웹: 같은 쪽의 없는 주소와 견준다
        for (boolean outside : List.of(true, false)) {
            var s2 = srv(x -> { String p = x.getRequestURI().getPath(); send(x, p.equals("/") ? 200 : p.equals("/api/redoc") || p.equals("/redoc") ? 403 : p.startsWith("/api") != outside ? 401 : 404, "{}"); });
            Cfg c2 = new Cfg(); c2.target = "http://127.0.0.1:" + s2.getAddress().getPort() + "/"; c2.scope = List.of("127.0.0.1"); Guard.active = c2; var f2 = Discover.fingerprint(c2);
            eq(f2.apiDocs.stream().filter(d -> d.result.equals(ApiDocs.RESTRICTED)).map(d -> d.path).sorted().toList(), List.of("/api/redoc", "/redoc")); eq(f2.apiDocs.stream().filter(d -> d.path.equals("/v3/api-docs")).findFirst().get().result, outside ? ApiDocs.UNKNOWN : ApiDocs.NONE); s2.stop(0);
        }
        Guard.active = null;
        System.out.println("ok 공개 API 문서 찾기");
    }
    static ScreenAccess.Look look(String u, ScreenAccess.Kind k) { return new ScreenAccess.Look("http://h" + u, k, "이유", null); }
    static Model.Summary seen(String role, ScreenAccess.Look... ls) {
        var s = new Model.Summary(); s.role = role; s.ok = true; s.pagesVisited = Arrays.stream(ls).map(l -> Crawl.pageKey(l.url())).distinct().toList();
        s.notFound = Arrays.stream(ls).filter(l -> l.kind() == ScreenAccess.Kind.MISSING).map(l -> Crawl.pageKey(l.url())).toList();
        for (var l : ls) { ScreenAccess.add(s, ScreenAccess.of(l.url()), l); if (l.kind() == ScreenAccess.Kind.OPEN) s.screens.put(Crawl.pageKey(l.url()), "x.jpg"); }
        return s;
    }
    static String cells(List<Model.Access> l, String t) { return String.join(",", l.stream().filter(a -> a.template.equals(t)).map(a -> a.role + "=" + a.access + (a.isEstimated ? "?" : "")).toList()); }
    static void access() throws Exception {
        var O = ScreenAccess.Kind.OPEN; var N = ScreenAccess.Kind.MISSING; var D = ScreenAccess.Kind.DENIED; var L = ScreenAccess.Kind.LOGIN; var F = ScreenAccess.Kind.FAILED; var B = ScreenAccess.Kind.BLOCKED;
        var admin = seen("admin", look("/docs/1", O), look("/docs/2", O), look("/ops", O), look("/gone", N), look("/set?tab=pass", O), look("/leave", B));
        var staff = seen("staff", look("/docs/1", N), look("/docs/3", O), look("/ops", D), look("/gone", N), look("/half", N), look("/set", O));
        var anon = seen("anon", look("/ops", L), look("/gone", F));
        var fail = new Model.Summary(); fail.role = "bad";
        var all = List.of(anon, staff, admin);
        // 안 연 화면만, 다른 역할에서 열린 주소부터. 이미 열렸거나 로그인으로 넘어간 화면은 다시 열지 않는다
        eq(ScreenAccess.rest(staff, all), Map.of("/leave", List.of("http://h/leave"))); eq(ScreenAccess.rest(anon, all).get("/docs/{id}"), List.of("http://h/docs/3", "http://h/docs/1", "http://h/docs/2"));
        eq(ScreenAccess.rest(anon, all).containsKey("/ops"), false); eq(ScreenAccess.rest(anon, all).get("/set"), List.of("http://h/set")); eq(ScreenAccess.rest(anon, all).get("/gone"), List.of("http://h/gone"));
        var rows = ScreenAccess.rows(List.of("anon", "staff", "admin", "bad"), List.of(anon, staff, admin, fail), List.of());
        eq(cells(rows, "/ops"), "anon=LOGIN_REDIRECT,staff=DENIED,admin=ENTERED,bad=UNKNOWN"); eq(cells(rows, "/gone"), ""); // 열어 본 역할 모두에서 404 면 뺀다
        var doc = rows.stream().filter(x -> x.template.equals("/docs/{id}") && x.role.equals("staff")).findFirst().get(); eq(doc.access, "ENTERED"); eq(doc.blockedUrls, List.of("/docs/1"));
        eq(cells(rows, "/half"), ""); eq(rows.size() % 4, 0); eq(rows.stream().allMatch(x -> x.access.equals("UNKNOWN") == (x.reason != null)), true);
        eq(cells(ScreenAccess.rows(List.of("a", "b"), List.of(seen("a", look("/docs/1", O)), seen("b", look("/docs/1", N))), List.of()), "/docs/{id}"), "a=ENTERED,b=DENIED?");
        eq(cells(ScreenAccess.rows(List.of("a", "b"), List.of(seen("a", look("/x", L)), seen("b", look("/x", N))), List.of()), "/x"), "a=LOGIN_REDIRECT,b=UNKNOWN");
        // 변수가 있는 화면은 다른 역할에서 열린 바로 그 주소가 404 일 때만 추정한다. 시간 초과면 알 수 없다
        for (var k : List.of(F, N)) {
            var r = ScreenAccess.rows(List.of("a", "b"), List.of(seen("a", look("/docs/1", O)), seen("b", look("/docs/9", N), look("/docs/1", k))), List.of()).get(1);
            eq(r.access + " " + r.isEstimated + " " + r.reason + " " + r.url, k == F ? "UNKNOWN false 다른 역할에서 열린 주소를 확인하지 못함: 이유 http://h/docs/1" : "DENIED true null http://h/docs/1");
        }
        eq(cells(ScreenAccess.rows(List.of("a", "b"), List.of(seen("a", look("/docs/1", O)), seen("b", look("/docs/9", N))), List.of()), "/docs/{id}"), "a=ENTERED,b=UNKNOWN");
        // 비로그인이 본 것이 다른 계정이 찾은 로그인 화면인지
        Cfg lc = new Cfg(); lc.target = "http://h/"; Map<String, Integer> form = Map.of("이메일", 1, "비밀번호", 1, "로그인", 2), join = Map.of("이메일", 1, "비밀번호", 2, "가입", 2);
        java.util.function.BiFunction<ScreenAccess.Look, Map<String, Integer>, ScreenAccess.Kind> as = (l, f) -> ScreenAccess.asLogin(l.withForm(f), lc).kind();
        var moved = new ScreenAccess.Look("http://h/docs", ScreenAccess.Kind.MOVED, "다른 화면으로 넘어감", "/signin?next=a"); eq(as.apply(moved, null), ScreenAccess.Kind.MOVED);
        lc.loginPages.add(new Cfg.LoginPage("http://h/signin", form));
        eq(as.apply(moved, null), L); eq(as.apply(look("/docs", O), form), L); eq(as.apply(look("/docs", N), form), L);
        eq(as.apply(look("/join", O), join), O); eq(as.apply(look("/docs", O), null), O); eq(as.apply(look("/signin", O), form), O); eq(as.apply(look("/docs", F), form), F);
        // 거부 문구: 권한을 다루는 정상 화면은 거부가 아니다
        var words = new ArrayList<String>(); Util.M.readTree(java.nio.file.Path.of("profiles/general.json").toFile()).path("deniedWords").forEach(w -> words.add(w.asText())); var denied = Cfg.wordsRegex(words);
        for (String w : List.of("접근 권한 관리", "관리자만 이용할 수 있는 메뉴 목록")) eq(w + Util.has(denied, w), w + false);
        for (String w : List.of("접근 권한이 없습니다", "관리자만 이용할 수 있는 화면입니다", "팀장만 접근할 수 있습니다")) eq(w + Util.has(denied, w), w + true);
        admin.screens.remove("/ops"); admin.notFound = List.of("/ops"); // 정리 단계에서 가짜 화면으로 본 것
        eq(cells(ScreenAccess.rows(List.of("admin"), List.of(admin), List.of()), "/ops"), "");
        var x1 = new Model.Exchange(); var x2 = new Model.Exchange(); x2.forced = true; eq(Main.used(List.of(x1, x2)), List.of(x1));
        System.out.println("ok 역할별 화면 진입 합치기");
    }
    /** 로그인이 있는 작은 웹. 관리자, 사원, 비로그인에게 다른 화면을 준다 */
    static HttpServer site(List<String> calls, String login) throws Exception {
        return srv(x -> {
            String p = x.getRequestURI().getPath(), ck = String.valueOf(x.getRequestHeaders().getFirst("cookie")), who = ck.contains("token=admin") ? "admin" : ck.contains("token=staff") ? "staff" : "";
            calls.add(who + " " + x.getRequestMethod() + " " + p); x.getResponseHeaders().add("content-type", "text/html; charset=utf-8");
            String to = null; int st = 200; String b = "<main><h1>" + p + "</h1><p>" + who + " 화면 내용</p></main>";
            String form = "<form method=post action=" + login + "><input name=user><input type=password name=pw><button type=submit>로그인</button></form><script>fetch('/api/captcha')</script>";
            if (p.equals("/api/home")) b = "가".repeat(30000);
            else if (p.startsWith("/api/")) b = "{}";
            else if (p.equals(login)) {
                if (x.getRequestMethod().equals("POST")) { String f = new String(x.getRequestBody().readAllBytes()); x.getResponseHeaders().add("set-cookie", "token=" + (f.contains("admin") ? "admin" : "staff") + "; Path=/"); to = "/"; }
                else if (!who.isEmpty()) to = "/";
                else b = form;
            } else if (p.startsWith("/none") || p.contains("no-such")) { st = 404; b = "<p>찾을 수 없음</p>"; }
            else if (p.equals("/join")) b = "<form><input name=user><input type=password name=pw><button>가입하기</button></form>";
            else if (who.isEmpty() && p.equals("/ops") && login.equals("/signin")) b = form; // 주소는 그대로인데 로그인 폼만 보이는 화면
            else if (who.isEmpty()) to = login;
            else if (p.equals("/perm")) b = "<main><h1>접근 권한 관리</h1><p>" + who + "</p></main>";
            else if (p.equals("/") && who.equals("staff")) b += "<script>fetch('/api/home')</script>";
            else if (p.equals("/") && who.equals("admin")) b = "<a href=/docs/1>1</a> <a href=/ops>o</a> <a href=/say>s</a> <a href=/big>b</a> <a href=/hop>h</a> <a href=/err>e</a> <a href=/none>n</a> <a href=/ex/1>x</a> <a href=/save>v</a> <a href=/join>j</a> <a href=/perm>p</a>";
            else if (p.equals("/save")) b += "<script>fetch('/api/save',{method:'POST',body:'a'}).catch(()=>0)</script>";
            else if (who.equals("staff")) {
                if (p.equals("/docs/1")) { st = 404; b = "<p>찾을 수 없음</p>"; }
                if (p.equals("/ops")) st = 403;
                if (p.equals("/say")) b = "<main>접근 권한이 없습니다</main>";
                if (p.equals("/big")) b = "<p style='font-size:40px'>403</p><p>관리자 화면</p>";
                if (p.equals("/hop")) to = "/";
                if (p.equals("/err")) { st = 500; b = "오류"; }
            }
            if (to != null) { x.getResponseHeaders().add("location", to); send(x, 302, ""); } else send(x, st, b);
        });
    }
    static void screens(String login) throws Exception {
        List<String> calls = Collections.synchronizedList(new ArrayList<>()); var s = site(calls, login);
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.excluded = Guard.rules(List.of("/ex/*")); c.crawl.readOnly = true; c.crawl.dummyEmail = "a@b.c"; c.crawl.dummyEmails = List.of("a@b.c");
        c.out = java.nio.file.Files.createTempDirectory("access"); c.DENIED = Cfg.wordsRegex(List.of("권한이 없", "만 이용할 수 있습니다")); c.SUBMIT = c.CANCEL = c.EXIT = Util.rx("(?!)"); c.exemptRx = Util.rx("login"); if (login.equals("/login")) c.login.url = login; Guard.active = c;
        for (String n : List.of("anon", "staff", "admin")) { var r = new Cfg.Role(); r.name = n; if (!n.equals("anon")) { r.username = n; r.password = "pw-" + n + "-123"; } c.roles.add(r); }
        Main.cfg = c; Main.exchanges = new ArrayList<>(); Main.crawls = new ArrayList<>();
        var js = c.roles.stream().map(r -> CompletableFuture.supplyAsync(() -> { try (var b = new Util.Session(c)) { return new Crawl(c, r, new ArrayList<>()).run(b.browser, List.of()); } })).toList();
        js.forEach(j -> Main.crawls.add(j.join()));
        Main.openRest(c.roles);
        List<Model.Access> rows = Util.readJson(c.out.resolve("screen-access.json"), new com.fasterxml.jackson.core.type.TypeReference<>() {}, List.of());
        String all = "anon=LOGIN_REDIRECT,staff=%s,admin=ENTERED";
        for (String[] e : new String[][]{{"/docs/{id}", "DENIED?"}, {"/ops", "DENIED"}, {"/say", "DENIED"}, {"/big", "DENIED"}, {"/hop", "UNKNOWN"}, {"/err", "UNKNOWN"}, {"/save", "ENTERED"}, {"/perm", "ENTERED"}}) eq(e[0] + " " + cells(rows, e[0]), e[0] + " " + all.formatted(e[1]));
        eq(cells(rows, "/none"), ""); eq(cells(rows, login).startsWith("anon=ENTERED"), true); eq(cells(rows, "/join"), "anon=ENTERED,staff=ENTERED,admin=ENTERED");
        // 다른 화면으로 넘어가면, 넘어간 화면이 부른 API 는 그 화면의 것으로 적는다
        java.util.function.BiFunction<String, String, Set<String>> on = (r, api) -> { Set<String> o = new TreeSet<>(); Main.exchanges.stream().filter(x -> x.role.equals(r) && x.page != null && x.url.endsWith(api)).forEach(x -> o.add(x.page)); return o; };
        eq(on.apply("staff", "/api/home"), Set.of("/")); eq(on.apply("anon", "/api/captcha"), login.equals("/login") ? Set.of(login) : Set.of(login, "/ops"));
        eq(rows.stream().anyMatch(r -> r.template.startsWith("/ex")), false);
        var ops = rows.stream().filter(r -> r.template.equals("/ops") && r.role.equals("staff")).findFirst().get();
        eq(ops.url, c.target + "ops"); eq(ops.blockedUrls, List.of("/ops")); eq(java.nio.file.Files.exists(c.out.resolve(ops.capture)), true); eq(ops.capture, "screens/staff/ops.png"); eq(java.nio.file.Files.exists(c.out.resolve(Crawl.thumbOf(ops.capture))), true); eq(ops.capturedAt.length(), 19);
        eq(rows.stream().filter(r -> r.template.equals("/hop") && r.role.equals("staff")).findFirst().get().redirectTo, "/");
        // 새로 연 화면에도 안전 모드와 제외 범위를 적용한다. 막은 요청은 load 로 남고, 역할이 쓰는 API 로 세지 않는다
        eq(calls.stream().anyMatch(x -> x.contains("/ex/") || x.contains("/api/save")), false);
        var held = Main.exchanges.stream().filter(x -> x.role.equals("staff") && x.url.endsWith("/api/save")).findFirst().get(); eq(held.action, "load"); eq(held.blockReason, Guard.SAFE_MODE); eq(held.forced, true);
        // 응답을 받은 요청에는 시간과 크기가 모두 있고, 막은 요청에는 없다. 잘라도 원래 크기를 적는다
        var saved = Util.M.readTree(c.out.resolve("03-exchanges.json").toFile()); int sent = 0;
        for (var x : saved) { boolean got = x.path("status").asInt() > 0; if (got) sent++; for (String k : List.of("timeMs", "resSizeBytes", "resTruncated")) eq(x.path("url").asText() + " " + k + " " + x.has(k), x.path("url").asText() + " " + k + " " + got); if (got) eq(x.path("timeMs").asInt() < 60000, true); }
        eq(sent > 3, true); eq(held.timeMs, null); var home = Main.exchanges.stream().filter(x -> x.url.endsWith("/api/home")).findFirst().get(); eq(home.resSizeBytes, 90000); eq(home.resTruncated, true); eq(home.resBody.length() < 20020, true);
        eq(Main.exchanges.stream().filter(x -> x.url.endsWith("/api/captcha")).allMatch(x -> x.resSizeBytes == 2 && !x.resTruncated), true);
        // 모든 요청에 화면과 동작이 있다 (3.5.2)
        eq(Main.exchanges.stream().filter(x -> x.page == null || !x.page.startsWith("/") || x.action == null).map(x -> x.url).toList(), List.of());
        // 로그인 요청은 로그인 화면의 login 으로 적는다. 다른 요청은 login 이 아니다
        eq(Main.exchanges.stream().filter(x -> "login".equals(x.action)).map(x -> x.role + " " + x.method + " " + x.page).collect(java.util.stream.Collectors.toCollection(TreeSet::new)), new TreeSet<>(List.of("admin POST " + login, "staff POST " + login)));
        eq(Main.exchanges.stream().filter(x -> x.method.equals("POST") && x.url.endsWith(login)).allMatch(x -> "login".equals(x.action)), true);
        var sample = Normalize.buildInventory(List.of(home)).get(0).samples.get(0); eq(List.of(sample.ts, sample.timeMs, sample.resSizeBytes, sample.resTruncated), List.of(home.ts, home.timeMs, 90000, true));
        eq(Util.M.readTree(c.out.resolve("status-404.json").toFile()).size(), 3);
        String crawls = java.nio.file.Files.readString(c.out.resolve("03-crawls.json")); eq(crawls.contains("looks") || crawls.contains("shotAt") || crawls.contains("blank"), false);
        Guard.active = null; s.stop(0);
        System.out.println("ok 안 연 화면을 열어 진입 판정 (로그인 " + login + ")");
    }

    static String line(Model.Edge e) { return e.from + ">" + e.to + (e.viaGlobalMenu ? " 메뉴" : "") + (e.isRedirect ? " 리다이렉트" : "") + " " + e.text; }
    static List<String> lines(List<Model.Edge> es, String role) { return es.stream().filter(e -> e.role.equals(role)).map(SelfTest::line).sorted().toList(); }
    static void edges() throws Exception {
        // 합치기: 메뉴는 연 화면의 절반 이상이고 3개 이상일 때만
        var O = ScreenAccess.Kind.OPEN; Cfg m = new Cfg(); m.target = "http://h/"; String h = "http://h";
        for (int[] n : new int[][]{{2, 2, 0}, {3, 6, 1}, {3, 7, 0}}) { // 링크가 있는 화면, 연 화면, 메뉴인지
            var ls = new ArrayList<ScreenAccess.Look>(List.of(look("/to", O))); for (int i = 0; i < n[1]; i++) ls.add(look("/p" + (char) ('a' + i), O));
            var one = seen("a", ls.toArray(ScreenAccess.Look[]::new)); for (int i = 0; i < n[1]; i++) one.linkScreens.add("/p" + (char) ('a' + i));
            for (int i = 0; i < n[0]; i++) one.moves.add(Edges.move(h + "/p" + (char) ('a' + i), h + "/to", " 가는\n 곳 ", true));
            var es = Edges.rows(m, List.of("a"), List.of(one), ScreenAccess.rows(List.of("a"), List.of(one), List.of()), List.of());
            eq(es.size(), n[0]); eq(es.stream().allMatch(e -> e.viaGlobalMenu == (n[2] == 1) && e.text.equals("가는 곳")), true);
            var idle = new Model.Summary(); idle.role = "a"; idle.ok = true; eq(Edges.rows(m, List.of("a"), List.of(idle), ScreenAccess.rows(List.of("a"), List.of(one), List.of()), es).size(), n[0]); // 다시 돌지 않은 역할은 지난 결과를 둔다
        }

        // 실제 화면에서 모으기
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(), to = null; boolean in = String.valueOf(x.getRequestHeaders().getFirst("cookie")).contains("token="); int st = 200;
            x.getResponseHeaders().add("content-type", "text/html; charset=utf-8");
            String nav = "<nav><a href=/>홈</a> <a href=/docs>글</a> <a href=/team>팀</a></nav>", b = nav + "<h1>" + p + "</h1><p>이 화면의 내용</p>";
            if (p.equals("/")) b += "<a href=/me>내 정보</a> <a href=/ops>관리</a> <a href=/old>예전 팀</a> <a href=/none>없는 곳</a> <a href=http://other.test/>밖</a> <a href=/secret style='display:none'>숨김</a> <a href=#x>아래로</a>";
            else if (p.equals("/docs")) b += "<a href=/docs/1>첫 글</a> <a href=/docs/2>둘째 글</a> <button onclick=\"location.href='/write'\">글쓰기</button>";
            else if (p.equals("/login")) {
                if (x.getRequestMethod().equals("POST")) { x.getResponseHeaders().add("set-cookie", "token=1; Path=/"); to = "/"; }
                else b = "<form method=post action=/login><input name=user><input type=password name=pw><button type=submit>로그인</button></form>";
            } else if (p.equals("/old")) to = "/team";
            else if (p.equals("/me") && !in) to = "/login";
            else if (p.equals("/ops")) { if (in) st = 403; else to = "/login"; }
            else if (!Set.of("/team", "/me", "/write", "/secret", "/docs/1", "/docs/2").contains(p)) { st = 404; b = "<p>찾을 수 없음</p>"; }
            if (to != null) { x.getResponseHeaders().add("location", to); send(x, 302, ""); } else send(x, st, b);
        });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.crawl.readOnly = true; c.crawl.dummyEmail = "a@b.c"; c.crawl.dummyEmails = List.of("a@b.c"); c.crawl.screenshots = false;
        c.out = java.nio.file.Files.createTempDirectory("edges"); c.DENIED = c.SUBMIT = c.CANCEL = c.EXIT = Util.rx("(?!)"); c.exemptRx = Util.rx("login"); c.login.url = "/login"; Guard.active = c;
        for (String n : List.of("anon", "staff")) { var r = new Cfg.Role(); r.name = n; if (!n.equals("anon")) { r.username = n; r.password = "pw-" + n + "-123"; } c.roles.add(r); }
        Main.cfg = c; Main.exchanges = new ArrayList<>(); Main.crawls = new ArrayList<>();
        var js = c.roles.stream().map(r -> CompletableFuture.supplyAsync(() -> { try (var b = new Util.Session(c)) { return new Crawl(c, r, new ArrayList<>()).run(b.browser, List.of()); } })).toList();
        js.forEach(j -> Main.crawls.add(j.join())); Main.openRest(c.roles);
        List<Model.Edge> got = Util.readJson(c.out.resolve("screen-edges.json"), new com.fasterxml.jackson.core.type.TypeReference<>() {}, List.of());
        List<String> same = List.of("/>/team 예전 팀", "/docs>/docs/{id} 첫 글", "/docs>/write 글쓰기");
        for (String r : List.of("anon", "staff")) {
            var plain = lines(got, r).stream().filter(x -> !x.contains(" 메뉴") && !x.contains(" 리다이렉트")).toList(); eq(plain.containsAll(same), true);
            eq(plain.stream().filter(x -> !same.contains(x)).toList(), r.equals("staff") ? List.of("/>/me 내 정보") : List.of());
            for (String f : List.of("/", "/docs", "/team", "/docs/{id}", "/write")) for (String[] t : new String[][]{{"/", "홈"}, {"/docs", "글"}, {"/team", "팀"}}) if (!f.equals(t[0])) eq(r + f + t[0] + lines(got, r).contains(f + ">" + t[0] + " 메뉴 " + t[1]), r + f + t[0] + true);
        }
        eq(lines(got, "anon").stream().filter(x -> x.contains(" 리다이렉트")).toList(), List.of("/>/login 리다이렉트 내 정보")); // 내 정보와 관리는 도착이 같아 하나로 합친다
        eq(lines(got, "staff").stream().filter(x -> x.contains(" 리다이렉트")).toList(), List.of("/>/ops 리다이렉트 관리"));
        eq(got.stream().anyMatch(e -> (e.to + e.toUrl).matches(".*(none|secret|other|#).*")), false); // 숨은 링크로도 화면은 열지만 이동으로 적지는 않는다
        var w = got.stream().filter(e -> e.to.equals("/write")).findFirst().get(); eq(w.fromUrl + " " + w.toUrl, c.target + "docs " + c.target + "write");
        Guard.active = null; s.stop(0);
        System.out.println("ok 화면 이동 관계");
    }

    /** 요청마다 부른 화면과 동작 (3.5.2). 주소만 바꾸는 웹에서 본다 */
    static void origin() throws Exception {
        String app = "<div id=r></div><script>const g=(u,o)=>fetch(u,o).catch(()=>0);function show(){const p=location.pathname;g('/api/v'+(p==='/'?'/home':p));r.innerHTML='<h1>'+p+'</h1>'+(p==='/docs'"
                + "?'<button onclick=\"history.pushState({},\\'\\',\\'/write\\');show()\">글쓰기</button><button onclick=\"history.replaceState({},\\'\\',\\'?sort=a\\');g(\\'/api/v/sorted\\')\">정렬</button><button onclick=\"d.showModal();g(\\'/api/v/preview\\')\">미리 보기</button><dialog id=d role=dialog><p>내용</p><button onclick=d.close()>닫기</button></dialog>'"
                + ":p==='/write'?'<form onsubmit=\"event.preventDefault();g(\\'/api/v/save\\',{method:\\'POST\\',body:\\'a\\'}).then(()=>{history.pushState({},\\'\\',\\'/done\\');show()})\"><input name=title><button type=submit>저장</button></form>':'<a href=/docs>글</a> <a href=/write>쓰기</a>')}show()</script>";
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(), to = null; boolean in = String.valueOf(x.getRequestHeaders().getFirst("cookie")).contains("token="); String b = app;
            x.getResponseHeaders().add("content-type", p.startsWith("/api") ? "application/json" : "text/html; charset=utf-8");
            if (p.startsWith("/api")) b = "{\"a\":1}";
            else if (p.equals("/login")) {
                if (x.getRequestMethod().equals("POST")) { x.getResponseHeaders().add("set-cookie", "token=1; Path=/"); to = "/"; }
                else b = "<form method=post action=/login><input name=user><input type=password name=pw><button type=submit>로그인</button></form><script>fetch('/api/v/captcha')</script>";
            } else if (!in) to = "/login";
            if (to != null) { x.getResponseHeaders().add("location", to); send(x, 302, ""); } else send(x, 200, b);
        });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.crawl.dummyEmail = "a@b.c"; c.crawl.dummyEmails = List.of("a@b.c"); c.crawl.screenshots = false; c.crawl.dryRunDanger = false; c.crawl.revisitAfterWrite = 0;
        c.out = java.nio.file.Files.createTempDirectory("origin"); c.DENIED = c.EXIT = Util.rx("(?!)"); c.SUBMIT = Util.rx("저장"); c.CANCEL = Util.rx("닫기"); c.exemptRx = Util.rx("login"); c.login.url = "/login"; Guard.active = c;
        var r = new Cfg.Role(); r.name = "staff"; r.username = "staff"; r.password = "pw-staff-123"; c.roles.add(r); List<Model.Exchange> sink = Collections.synchronizedList(new ArrayList<>());
        try (var b = new Util.Session(c)) { new Crawl(c, r, sink).run(b.browser, List.of()); }
        java.util.function.Function<String, Set<String>> on = api -> { Set<String> o = new TreeSet<>(); sink.stream().filter(x -> U.of(x.url).pathname.equals(api)).forEach(x -> o.add(ScreenAccess.template(x.page) + " " + x.action.split(":")[0])); return o; };
        eq(on.apply("/api/v/captcha"), Set.of("/login load")); eq(on.apply("/login"), Set.of("/login login")); eq(on.apply("/api/v/home"), Set.of("/ load"));
        eq(on.apply("/api/v/preview"), Set.of("/docs click")); eq(on.apply("/api/v/sorted"), Set.of("/docs click"));
        eq(on.apply("/api/v/write"), Set.of("/write load")); eq(on.apply("/api/v/save"), Set.of("/write submit")); eq(on.apply("/api/v/done"), Set.of("/done load")); // 눌러서 넘어간 화면이 부른 요청은 그 화면의 진입
        eq(sink.stream().filter(x -> x.page == null || x.action == null).toList(), List.of());
        Guard.active = null; s.stop(0);
        System.out.println("ok 요청마다 부른 화면과 동작");
    }

    /** 429, 503 으로 막는 웹에서 기다렸다가 끝까지 가는지 (3.8.3) */
    static void throttled() throws Exception {
        eq(Throttle.after("2", 0), 2000L); eq(Throttle.after(null, 0), -1L); eq(Throttle.after("x", 0), -1L); eq(Throttle.after("Thu, 01 Jan 1970 00:00:09 GMT", 4000), 5000L);
        Map<String, java.util.concurrent.atomic.AtomicInteger> n = new java.util.concurrent.ConcurrentHashMap<>();
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(), k = x.getRequestMethod() + " " + p; int i = n.computeIfAbsent(k, q -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
            x.getResponseHeaders().add("content-type", p.startsWith("/api") ? "application/json" : "text/html; charset=utf-8");
            if (k.equals("GET /api/v/list") && i <= 2 || k.equals("POST /api/v/save") && i == 1 || k.equals("GET /plain") && i == 1) { x.getResponseHeaders().add("retry-after", "1"); send(x, 429, "{}"); }
            else if (p.equals("/api/v/count") && i % 9 == 0) { x.getResponseHeaders().add("retry-after", "1"); send(x, 429, "{}"); }
            else if (p.equals("/live")) { if (i > 3) Util.nap(400); send(x, 200, "<h1>현황</h1><button onclick=\"fetch('/api/v/more')\">더 보기</button><script>setInterval(() => fetch('/api/v/count'), 100)</script>"); } // 계속 부르는 화면에서 막혀도 멈추지 않아야 한다
            else if (p.equals("/api/v/down")) { x.getResponseHeaders().add("retry-after", "0"); send(x, 503, "{}"); }
            else send(x, 200, p.startsWith("/api") ? "{\"a\":1}" : p.equals("/items") ? "<h1>목록</h1><button onclick=\"fetch('/api/v/save',{method:'POST',body:'a'})\">저장</button><script>fetch('/api/v/list')</script>" : "<h1>처음</h1><a href=/items>목록</a> <a href=/live>현황</a><script>fetch('/api/v/down')</script>");
        });
        String base = "http://127.0.0.1:" + s.getAddress().getPort();
        Cfg c = new Cfg(); c.target = base + "/"; c.scope = List.of("127.0.0.1"); c.crawl.dummyEmail = "a@b.c"; c.crawl.dummyEmails = List.of("a@b.c"); c.crawl.screenshots = false; c.crawl.dryRunDanger = false; c.crawl.revisitAfterWrite = 0;
        c.out = java.nio.file.Files.createTempDirectory("throttle"); c.DENIED = c.EXIT = Util.rx("(?!)"); c.SUBMIT = Util.rx("(?!)"); c.CANCEL = Util.rx("닫기"); c.exemptRx = Util.rx("login"); Guard.active = c; Throttle.begin(c);
        var r = new Cfg.Role(); r.name = "anon"; c.roles.add(r); List<Model.Exchange> sink = Collections.synchronizedList(new ArrayList<>());
        try (var b = new Util.Session(c)) { new Crawl(c, r, sink).run(b.browser, List.of()); }
        eq(sink.stream().anyMatch(x -> x.url.endsWith("/api/v/list") && x.status == 200), true); // 막힌 화면을 다시 열어 받았다
        eq(sink.stream().anyMatch(x -> x.url.endsWith("/api/v/more")), true); eq(n.get("GET /api/v/count").get() > 9, true);
        eq(n.get("POST /api/v/save").get(), 1); // 저장 요청은 막혀도 다시 보내지 않는다
        eq(Util.send(Util.HTTP, "GET", base + "/plain", Map.of(), null, 5000).status(), 200); eq(n.get("GET /plain").get(), 2);
        var row = Throttle.rows().get(0); eq(row.host, "127.0.0.1:" + s.getAddress().getPort()); eq(row.count429 > 4, true); eq(row.simulated, false); eq(row.retries >= 3 && row.waitedMs >= 1000 && row.maxDelayMs >= 1000, true);
        eq(List.copyOf(row.gaveUp).stream().filter(u -> !u.endsWith("/count")).sorted().toList(), List.of("GET " + base + "/api/v/down", "POST " + base + "/api/v/save"));
        // 밀린 응답이 있을 때 다른 화면을 열어도, 본문을 읽느라 화면 이동을 붙잡은 채 멈추지 않는다
        List<String> read = new ArrayList<>();
        java.util.concurrent.CompletableFuture.runAsync(() -> { try (var b = new Util.Session(c)) {
            var x = b.browser.newContext(); Util.scopeGuard(x, c); x.onRequestFinished(Util.inTurn(x, q -> read.add(q.url() + " " + (Crawl.bodyText(q.response()) != null))));
            Page q = x.newPage(); for (int i = 0; i < 6; i++) { Util.open(q, base + "/live"); Util.sleep(q, 300); Util.nap(1000); }
        } }).get(60, java.util.concurrent.TimeUnit.SECONDS);
        eq(read.stream().filter(u -> u.endsWith("/count true")).count() > 10, true);
        // 흉내 낸 429 는 서버로 보내지 않는다. 20번 이어서 성공하면 간격이 돌아온다
        c.replay.simulate429 = 3; Throttle.begin(c); int before = n.get("GET /plain").get();
        for (int i = 0; i < 2; i++) eq(Util.send(Util.HTTP, "GET", base + "/plain", Map.of(), null, 5000).status(), 200);
        eq(Util.send(Util.HTTP, "GET", base + "/plain", Map.of(), null, 5000).status(), 200); eq(n.get("GET /plain").get() - before, 3);
        row = Throttle.rows().get(0); eq(row.simulated, true); eq(row.count429, 1); eq(row.retries, 1); eq(row.gaveUp.size(), 0);
        c.replay.simulate429 = 0; Throttle.begin(c); Guard.active = null; s.stop(0);
        System.out.println("ok 429, 503 이 나오면 기다렸다가 다시 보냄");
    }

    /** 대상 웹이 한 번도 답하지 않으면 이유를 남기고 오류로 끝낸다 (2.1.1). 오류 응답이라도 오면 끝까지 돈다 */
    static void unreachable() throws Exception {
        for (int status : new int[]{0, 500}) {
            var s = srv(x -> send(x, status, "x")); int port = s.getAddress().getPort(); if (status == 0) s.stop(0);
            java.nio.file.Path out = java.nio.file.Files.createTempDirectory("unreachable"), file = out.resolve("config.json");
            Util.M.writeValue(file.toFile(), Map.of("target", "http://127.0.0.1:" + port + "/", "outDir", out.toString(), "roles", List.of(Map.of("name", "anonymous", "level", 0)), "crawl", Map.of("readOnly", true), "discover", Map.of("useKatana", false)));
            Main.cfg = Cfg.load(file); Guard.active = Main.cfg; Throttle.begin(Main.cfg);
            String why = null; try { Main.run(); } catch (IllegalStateException e) { why = e.getMessage(); }
            eq(why, status == 0 ? Main.UNREACHABLE : null); eq(java.nio.file.Files.exists(out.resolve("inventory.json")), status != 0);
            Main.cfg = null; Guard.active = null; if (status != 0) s.stop(0);
        }
        System.out.println("ok 접속할 수 없는 웹은 오류로 끝냄");
    }

    static int rgb(java.awt.image.BufferedImage i, int x, int y) { return i.getRGB(x, y) & 0xffffff; }
    /** 비슷한 색인지. JPG 는 색이 조금 달라진다 */
    static boolean near(int a, int b) { for (int k = 0; k < 24; k += 8) if (Math.abs((a >> k & 255) - (b >> k & 255)) > 12) return false; return true; }
    static void shots() throws Exception {
        // 늦게 온 응답으로 위쪽이 초록이 되고, 누르거나 입력하면 전체가 빨강이 되는 긴 화면
        String head = "<style>body{margin:0}#t{height:800px;background:#888}#b{height:2200px;background:#00f}</style>", body = "<div id=t>불러오는 중</div><button onclick=bad()>누르기</button><input id=q name=q oninput=bad()><div id=b></div>"
                + "<script>function bad(){document.body.innerHTML='<div style=\"height:3000px;background:#f00\">x</div>'};fetch('/api/slow').then(r=>r.text()).then(()=>{t.style.background='#0a0';t.textContent=''})</script>";
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(); x.getResponseHeaders().add("content-type", "text/html; charset=utf-8");
            if (p.equals("/api/slow")) try { Thread.sleep(1500); } catch (InterruptedException e) { return; }
            if (p.equals("/gone") || p.contains("no-such")) send(x, 404, "<p>없음</p>"); else if (p.startsWith("/api")) send(x, 200, "{}");
            else if (p.equals("/busy")) send(x, 200, "<p id=n></p><script>setInterval(()=>{n.textContent=Math.random()},50)</script>");
            else if (p.equals("/late")) send(x, 200, "<p>이동 중</p><script>fetch('/api/slow').then(()=>{location.href='/end'})</script>");
            else if (p.equals("/end")) send(x, 200, "<h1>도착</h1>");
            else if (p.equals("/pic.svg")) { try { Thread.sleep(500); } catch (InterruptedException e) { return; } x.getResponseHeaders().set("content-type", "image/svg+xml"); send(x, 200, "<svg xmlns='http://www.w3.org/2000/svg' width='1280' height='200'><rect width='1280' height='200' fill='#f0f'/></svg>"); }
            else if (p.equals("/below")) send(x, 200, "<style>body{margin:0}@keyframes f{from{opacity:0}to{opacity:1}}</style><div style='height:800px;background:#0a0;animation:f 60s'></div><div style='height:8000px'></div><img src=/pic.svg loading=lazy width=1280 height=200 style='display:block'>");
            else if (p.equals("/huge")) send(x, 200, "<style>body{margin:0}</style><div style='height:40000px;width:3000px;background:#0ff'></div>");
            else send(x, 200, head + body + "<a href=/gone>g</a><a href=/late>l</a><a href=/huge>h</a><a href=/below>b</a><script>alert('안내')</script>");
        });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.crawl.readOnly = true; c.crawl.dummyEmail = "a@b.c"; c.crawl.dummyEmails = List.of("a@b.c");
        c.out = java.nio.file.Files.createTempDirectory("shots"); c.DENIED = c.SUBMIT = c.CANCEL = c.EXIT = c.exemptRx = Util.rx("(?!)"); Guard.active = c;
        var role = new Cfg.Role(); role.name = "anon"; c.roles.add(role); Main.cfg = c;
        try (var b = new Util.Session(c)) {
            var sum = new Crawl(c, role, new ArrayList<>()).run(b.browser, List.of());
            eq(new TreeMap<>(sum.screens), new TreeMap<>(Map.of("/", "screens/anon/root.png", "/end", "screens/anon/end.png", "/huge", "screens/anon/huge.png", "/below", "screens/anon/below.png"))); eq(sum.notFound.contains("/gone"), true); eq(sum.shotAt.keySet(), sum.screens.keySet());
            for (String f : sum.screens.values()) { // 원본마다 작은 사진이 옆에 있다
                byte[] h = java.nio.file.Files.readAllBytes(c.out.resolve(Crawl.thumbOf(f))); eq(h[0] == (byte) 0xff && h[1] == (byte) 0xd8, true);
                var i = javax.imageio.ImageIO.read(c.out.resolve(Crawl.thumbOf(f)).toFile()); eq(i.getWidth() + "x" + i.getHeight(), "344x215");
                h = java.nio.file.Files.readAllBytes(c.out.resolve(f)); eq(new String(h, 1, 3), "PNG");
            }
            var full = javax.imageio.ImageIO.read(c.out.resolve("screens/anon/root.png").toFile()); var th = javax.imageio.ImageIO.read(c.out.resolve("screens/anon/root_thumb.jpg").toFile());
            eq(full.getWidth(), 1280); eq(full.getHeight() >= 3000, true);
            eq(rgb(full, 900, 400), 0x00aa00); eq(rgb(full, 900, 2900), 0x0000ff); // 다 뜬 뒤, 누르기 전의 모습을 끝까지
            eq(near(rgb(th, 300, 5), 0x00aa00) && near(rgb(th, 300, 210), 0x00aa00), true);
            var huge = javax.imageio.ImageIO.read(c.out.resolve("screens/anon/huge.png").toFile()); eq(huge.getWidth() + "x" + huge.getHeight(), "1280x" + Crawl.MAX_SHOT);
            // 화면을 내려야 불러오는 그림과 천천히 나타나는 화면도 다 뜬 모습으로
            var below = javax.imageio.ImageIO.read(c.out.resolve("screens/anon/below.png").toFile()); eq(below.getHeight(), 9000); eq(rgb(below, 600, 8900), 0xff00ff); eq(rgb(below, 600, 400), 0x00aa00);
            // 계속 바뀌는 화면은 상한까지만 기다린다
            var page = b.browser.newContext(Util.ctxOpts()).newPage(); page.navigate(c.target + "busy"); long t = System.currentTimeMillis(); eq(Util.still(page, 1500), false); eq(System.currentTimeMillis() - t < 3000, true);
            page.navigate(c.target + "end"); eq(Util.still(page, 3000), true);
        }
        eq(Crawl.thumbOf("screens/a.b/docs_{id}.png"), "screens/a.b/docs_{id}_thumb.jpg");
        Guard.active = null; s.stop(0);
        // 없는 주소를 확인할 때 이미 연 첫 화면도, 5초 넘게 걸리는 응답까지 기다려 찍는다
        var slow = srv(x -> {
            String p = x.getRequestURI().getPath(); x.getResponseHeaders().add("content-type", "text/html; charset=utf-8");
            if (p.equals("/api/slow")) try { Thread.sleep(7000); } catch (InterruptedException e) { return; }
            if (p.contains("no-such")) send(x, 404, "<p>없음</p>"); else if (p.startsWith("/api")) send(x, 200, "{}");
            else send(x, 200, "<style>body{margin:0}#t{height:800px;background:#888}</style><div id=t>불러오는 중</div><script>fetch('/api/slow').then(()=>{t.style.background='#0a0'})</script>");
        });
        c.target = "http://127.0.0.1:" + slow.getAddress().getPort() + "/"; c.out = java.nio.file.Files.createTempDirectory("shots"); Guard.active = c;
        try (var b = new Util.Session(c)) {
            new Crawl(c, role, new ArrayList<>()).run(b.browser, List.of());
            eq(rgb(javax.imageio.ImageIO.read(c.out.resolve("screens/anon/root.png").toFile()), 900, 400), 0x00aa00);
        }
        Guard.active = null; slow.stop(0);
        System.out.println("ok 화면 사진과 작은 사진");
    }

    /** 탐침 한 줄. r: 역할=결과 코드(뒤에 ! 가 있으면 없는 주소와 다르게 답함) */
    static Model.ProbeRow probe(boolean dictionary, String... r) {
        var p = new Model.ProbeRow(); p.url = "http://h/last"; boolean hit = false;
        for (String s : r) {
            String[] kv = s.split("="); var c = new Model.Cell(); c.differs = kv[1].endsWith("!"); c.status = Integer.valueOf(kv[1].replace("!", "")); c.result = Replay.classify(res(c.status, ""), null); p.roles.put(kv[0], c);
            if (c.differs && !Replay.ABSENT.contains(c.result)) hit = true;
            for (String u : List.of("http://h/first", "http://h/last")) { var x = new Model.Exchange(); x.role = kv[0]; x.status = c.status; x.url = u; p.calls.add(x); }
        }
        Replay.decide(p, hit, dictionary); return p;
    }
    /** 200 이면서 success 가 false 인 응답: 권한이나 로그인 때문일 때만 거부로 적는다 (3.7.3) */
    static void refusal() {
        java.util.function.Function<String, String> v = body -> Replay.classify(new Util.Res(200, Map.of("content-type", List.of("application/json")), body), null);
        for (String no : List.of("\"message\":\"권한이 없습니다.\"", "\"message\":\"접근할 수 없는 메뉴입니다\"", "\"message\":\"로그인이 필요합니다.\"", "\"message\":\"로그인 후 이용해 주세요\"", "\"code\":\"ACCESS_DENIED\"", "\"code\":403", "\"error\":{\"code\":\"FORBIDDEN\"}", "\"message\":\"You must log in\""))
            eq(no + " " + v.apply("{\"success\":false," + no + "}"), no + " DENY_BODY");
        for (String no : List.of("\"message\":\"이미 저장된 값입니다\"", "\"message\":\"이미 사용 중인 로그인 아이디입니다\"", "\"message\":\"인증번호가 틀렸습니다\"", "\"message\":\"File type not allowed\"", "\"code\":\"DUPLICATED\",\"message\":null"))
            eq(no + " " + v.apply("{\"success\":false," + no + "}"), no + " CLIENT_200");
        eq(v.apply("{\"success\":false}"), "CLIENT_200"); eq(v.apply("{\"code\":\"FORBIDDEN\"}"), "DENY_BODY"); eq(v.apply("{\"error\":\"접근 권한이 없습니다\"}"), "DENY_BODY"); eq(v.apply("{\"success\":true,\"message\":\"권한이 없습니다\"}"), "ALLOW");
        // 올린 파일의 이름은 파라미터로 세지 않는다
        String part = "--b\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n제목\r\n--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\nContent-Type: image/png\r\n\r\n<binary>\r\n--b--";
        eq(List.copyOf(Util.parseBodyParams(part, "multipart/form-data; boundary=b").keys()), List.of("title", "file"));
        System.out.println("ok 권한 거부와 일반 실패, 올린 파일의 이름");
    }
    static void replay() throws Exception {
        refusal();
        java.util.function.Function<Model.ProbeRow, String> v = p -> p.exists + " " + p.inconclusive;
        eq(v.apply(probe(false, "a=200!", "b=401")), "true null"); eq(v.apply(probe(false, "a=400!", "b=500!")), "true null"); eq(v.apply(probe(false, "a=403!")), "true null");
        eq(v.apply(probe(false, "a=500!", "b=401")), "false true"); eq(v.apply(probe(false, "a=401", "b=401")), "false true"); eq(v.apply(probe(false, "a=500!", "b=404")), "false true");
        eq(v.apply(probe(false, "a=404", "b=401")), "false null"); eq(v.apply(probe(false, "a=404")), "false null"); eq(v.apply(probe(true, "a=401", "b=401")), "false null"); eq(v.apply(probe(true, "a=500!")), "false true");
        // 확인된 API 는 역할별 404 와 500번대도 남긴다. 마지막에 고른 주소로 보낸 것만
        java.util.function.Function<Model.ProbeRow, List<String>> kept = p -> Replay.proven(p).stream().map(x -> x.role + x.status + x.url.substring(8)).toList();
        eq(kept.apply(probe(false, "a=200!", "b=404", "c=500")), List.of("a200/first", "a200/last", "b404/last", "c500/last")); eq(kept.apply(probe(false, "a=500!")), List.of());
        eq(kept.apply(probe(false, "a=403!", "b=401!", "c=404")), List.of("a403/first", "a403/last", "b401/first", "b401/last", "c404/last")); eq(kept.apply(probe(false, "a=401!")), List.of()); // 403 만 와도 있는 API 다
        var own = probe(false, "a=200!", "b=404"); own.roles.get("b").url = "http://h/first"; eq(kept.apply(own), List.of("a200/first", "a200/last", "b404/first"));

        // 다시 부른 요청과 응답을 남기고, 토큰과 쿠키는 자르지 않는다
        String token = "Bearer eyJhbGciOiJIUzI1NiJ9.abcdef", big = "나".repeat(25000);
        var s = srv(x -> { boolean ok = x.getRequestHeaders().getFirst("authorization") != null; x.getResponseHeaders().add("content-type", "application/json"); x.getResponseHeaders().add("set-cookie", "sid=very-long-session-value-123456"); send(x, ok ? 200 : 403, ok ? big : "{}"); });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.replay.tamperHeaders = false; Guard.active = c;
        for (String n : List.of("anon", "admin")) { var r = new Cfg.Role(); r.name = n; r.level = n.equals("admin") ? 2 : 0; c.roles.add(r); }
        var auth = new Replay.AuthInfo(); auth.authorization = token; auth.extra.put("x-csrf-token", "csrf-0123456789-0123456789");
        var x = new Model.Exchange(); x.role = "admin"; x.page = "/"; x.action = "load"; x.method = "GET"; x.url = c.target + "api/a"; x.status = 200; x.resBody = "{}"; x.reqHeaders = Map.of("accept", "application/json");
        var row = new Replay(c, c.roles, Map.of("admin", auth)).run(Normalize.buildInventory(List.of(x)), List.of()).results.get(0);
        var ad = row.roles.get("admin"); var an = row.roles.get("anon");
        eq(ad.reqHeaders.get("authorization"), token); eq(ad.reqHeaders.get("x-csrf-token"), "csrf-0123456789-0123456789"); eq(ad.resHeaders.get("set-cookie"), "sid=very-long-session-value-123456"); eq(ad.url, x.url); eq(ad.reqHeaders.get("accept"), "application/json");
        eq(ad.resSizeBytes, 75000); eq(ad.resTruncated, true); eq(ad.resBody.startsWith("나"), true); eq(an.status, 403); eq(an.resBody, "{}"); eq(an.resSizeBytes, 2); eq(an.resTruncated, false); eq(an.timeMs >= 0 && an.ts > 0, true);
        String json = Util.OUT.writeValueAsString(row); eq(json.contains("bodySample"), false); eq(json.contains(token), true);
        Guard.active = null; s.stop(0);
        System.out.println("ok 재호출과 탐침 결과에 남기는 값");

        // 확인된 /actuator 에 단어를 붙여 만든 주소도 막은 곳이면 부르지 않는다
        List<String> hit = Collections.synchronizedList(new ArrayList<>());
        var act = srv(e -> { String u = e.getRequestURI().getPath(); hit.add(u); e.getResponseHeaders().add("content-type", "application/json"); send(e, u.equals("/actuator") || u.equals("/api/box") ? 200 : 404, u.equals("/actuator") ? "{\"_links\":{}}" : "{\"a\":1}"); });
        c.target = "http://127.0.0.1:" + act.getAddress().getPort() + "/"; Guard.active = c; c.probe.suffixWords = List.of("/env", "/heapdump", "/mappings"); List<Model.Candidate> two = new ArrayList<>();
        for (String u : List.of("/actuator", "/api/box")) { var k = new Model.Candidate(); k.template = u; k.source = "api-doc"; two.add(k); }
        var done = new Replay(c, c.roles, Map.of("admin", auth)).run(List.of(), two); eq(done.probes.stream().filter(q -> q.exists).map(q -> q.template).sorted().toList(), List.of("/actuator", "/api/box"));
        eq(hit.stream().filter(ApiDocs::forbidden).filter(u -> !u.matches("/actuator/zz\\w+")).toList(), List.of()); /* zz 는 없는 주소의 답을 보려고 만든 이름 */ eq(hit.contains("/actuator/mappings"), true); eq(hit.contains("/api/box/env"), true);
        Guard.active = null; act.stop(0); c.probe.suffixWords = List.of();
        System.out.println("ok 막은 /actuator 주소는 짐작해서도 부르지 않음");

        // 첫 주소에서 401 이나 500 만 와도 다른 값으로 채운 주소를 더 불러 본다
        for (int bad : List.of(404, 500)) for (boolean own2 : List.of(false, true)) {
            var s2 = srv(e -> { boolean in = e.getRequestHeaders().getFirst("authorization") != null; String u = e.getRequestURI().getPath(); e.getResponseHeaders().add("content-type", "application/json");
                send(e, u.equals("/api/docs/7") ? in ? 200 : 401 : u.equals("/api/docs/1") ? in ? bad : 401 : 404, "{}"); });
            c.target = "http://127.0.0.1:" + s2.getAddress().getPort() + "/"; Guard.active = c;
            var cand = new Model.Candidate(); cand.template = "/api/docs/{id}"; cand.source = "js-bundle"; cand.url = c.target + "api/docs/1";
            if (own2) cand.roleUrls.put("admin", c.target + "api/docs/7"); else cand.altUrls = List.of(c.target + "api/docs/7");
            var p = new Replay(c, c.roles, Map.of("admin", auth)).run(List.of(), List.of(cand)).probes.get(0);
            eq(v.apply(p), "true null"); eq(p.roles.get("admin").status, 200);
            Guard.active = null; s2.stop(0);
        }
        System.out.println("ok 401 이나 500 이 먼저 와도 다른 주소로 확인");
    }

    /** 같은 직급의 계정끼리 서로의 주소를 부른다. 직접 본 주소와 저장 요청은 더 부르지 않는다 */
    static void peers() throws Exception {
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        var s = srv(x -> { String who = String.valueOf(x.getRequestHeaders().getFirst("authorization")), u = x.getRequestURI().toString(); if (u.startsWith("/api")) calls.add(who + " " + x.getRequestMethod() + " " + u);
            x.getResponseHeaders().add("content-type", "application/json"); send(x, u.startsWith("/api/safe/") && !u.endsWith("/" + Map.of("boss", 1, "a", 2, "b", 3).getOrDefault(who, 0)) ? 403 : 200, "{\"id\":1}"); });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.replay.tamperHeaders = false; c.replay.allowUnsafeMethods = true; Guard.active = c;
        Map<String, Replay.AuthInfo> auth = new HashMap<>();
        for (String n : List.of("anon0", "boss3", "a1", "b1")) { var r = new Cfg.Role(); r.name = n.substring(0, n.length() - 1); r.level = n.charAt(n.length() - 1) - '0'; c.roles.add(r); var i = new Replay.AuthInfo(); if (r.level > 0) i.authorization = r.name; auth.put(r.name, i); }
        List<Model.Exchange> xs = new ArrayList<>();
        for (String l : List.of("boss GET order/1", "a GET order/2", "b GET order/3", "boss GET safe/1", "a GET safe/2", "b GET safe/3", "a GET board/5", "b GET board/5", "a GET note/7", "a GET note/7", "a GET note/8", "b GET note/7", "a POST memo/2", "b POST memo/3", "a GET list", "b GET list")) {
            String[] p = l.split(" "); var x = new Model.Exchange(); x.role = p[0]; x.page = "/"; x.action = "load"; x.method = p[1]; x.url = c.target + "api/" + p[2]; x.status = 200; x.resBody = "{\"id\":1}"; x.reqHeaders = Map.of(); xs.add(x);
        }
        var inv = Normalize.buildInventory(xs); var rp = new Replay(c, c.roles, auth).run(inv, List.of());
        java.util.function.Function<String, List<String>> rows = k -> rp.results.stream().filter(r -> Util.truthy(r.peer) && r.template.contains(k)).flatMap(r -> r.roles.entrySet().stream().map(e -> e.getKey() + ">" + r.sampleRole + " " + e.getValue().url.replaceFirst(".*/", "") + " " + e.getValue().status)).sorted().toList();
        eq(rows.apply("order"), List.of("a>b 3 200", "b>a 2 200")); eq(rows.apply("safe"), List.of("a>b 3 403", "b>a 2 403"));
        eq(rows.apply("note"), List.of("b>a 8 200")); // 샘플 두 개가 모두 7번이어도 8번을 찾는다
        eq(rows.apply("board"), List.of()); eq(rows.apply("memo"), List.of()); eq(rows.apply("list"), List.of());
        eq(calls.size(), new HashSet<>(calls).size()); eq(calls.stream().filter(x -> x.contains("POST")).count(), 4L); // 같은 요청을 두 번 보내지 않는다
        eq(Replay.findIssues(c.roles, inv, rp).stream().filter(i -> i.type.contains("IDOR")).map(i -> i.endpoint + " " + i.role + " " + i.url.replaceFirst(".*/", "")).filter(x -> x.startsWith("GET")).sorted().toList(), List.of("GET /api/note/{id} b 8", "GET /api/order/{id} a 3", "GET /api/order/{id} b 2"));
        Guard.active = null; s.stop(0);
        System.out.println("ok 같은 직급의 계정끼리 서로의 주소를 부름");
    }

    /** 다시 부르지 않는 주소: 20개가 넘어 결과 파일에서 잘린 직접 본 주소, replay.methods 에 없는 메서드 */
    static void peerSkips() throws Exception {
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        var s = srv(x -> { String who = String.valueOf(x.getRequestHeaders().getFirst("authorization")), u = x.getRequestURI().toString(); if (u.startsWith("/api")) calls.add(who + " " + x.getRequestMethod() + " " + u.replaceFirst(".*/", ""));
            x.getResponseHeaders().add("content-type", "application/json"); send(x, 200, "{\"id\":1}"); });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.replay.tamperHeaders = false; Guard.active = c;
        Map<String, Replay.AuthInfo> auth = new HashMap<>();
        for (String n : List.of("a", "b")) { var r = new Cfg.Role(); r.name = n; r.level = 1; c.roles.add(r); var i = new Replay.AuthInfo(); i.authorization = n; auth.put(n, i); }
        List<String> seen = new ArrayList<>(java.util.stream.IntStream.rangeClosed(1, 25).mapToObj(i -> "b GET board/" + i).toList()); seen.addAll(List.of("a GET board/25", "a OPTIONS memo/1", "b OPTIONS memo/2"));
        List<Model.Exchange> xs = new ArrayList<>();
        for (String l : seen) { String[] p = l.split(" "); var x = new Model.Exchange(); x.role = p[0]; x.page = "/"; x.action = "load"; x.method = p[1]; x.url = c.target + "api/" + p[2]; x.status = 200; x.resBody = "{\"id\":1}"; x.reqHeaders = Map.of(); xs.add(x); }
        var inv = Normalize.buildInventory(xs); var rp = new Replay(c, c.roles, auth).run(inv, List.of());
        eq(inv.stream().filter(e -> e.method.equals("GET")).findFirst().orElseThrow().byRole.get("b").urls.size(), 20); // 결과 파일에는 지금처럼 20개
        eq(calls.contains("b GET 25"), false); eq(calls.stream().filter(x -> x.contains("OPTIONS")).toList(), List.of());
        eq(Replay.findIssues(c.roles, inv, rp).stream().filter(i -> i.type.contains("IDOR") && i.role.equals("b")).toList(), List.of());
        Guard.active = null; s.stop(0);
        System.out.println("ok 직접 본 주소와 설정에 없는 메서드는 다시 부르지 않음");
    }

    /** 일회용 계정 (3.3.7): 체크한 계정은 모두 쓰고, 없으면 모든 역할의 화면을 둘러본 뒤 새로 가입한다. 나머지 계정은 그대로 둔다 */
    static void disposable(String checked) throws Exception { disposable(checked, "/login"); }
    /** login: 로그인 화면의 주소. /signin 이면 첫 가입을 거절하고, / 이면 로그인해도 주소가 바뀌지 않는다 */
    static void disposable(String checked, String login) throws Exception {
        Map<String, String> pw = new ConcurrentHashMap<>(Map.of("lead1", "Lab-lead1", "lead2", "Lab-lead2", "staff1", "Lab-staff1", "staff2", "Lab-staff2")), sid = new ConcurrentHashMap<>();
        List<String> log = Collections.synchronizedList(new ArrayList<>()); Set<String> rejected = ConcurrentHashMap.newKeySet();
        String send = "<script>const send = (m, u, b, to) => fetch(u, { method: m, headers: { 'content-type': 'application/json' }, body: JSON.stringify(b) }).then((r) => { if (r.ok && to) location.href = to; });</script>";
        var s = srv(x -> {
            String m = x.getRequestMethod(), p = x.getRequestURI().getPath(), body = new String(x.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            var d = body.startsWith("{") ? Util.M.readTree(body) : Util.M.createObjectNode(); String id = d.path("id").asText(), key = String.valueOf(x.getRequestHeaders().getFirst("cookie")), me = sid.get(key);
            x.getResponseHeaders().add("content-type", p.startsWith("/api") ? "application/json" : "text/html; charset=utf-8");
            if (p.equals("/api/login")) { boolean ok = !id.isEmpty() && d.path("pw").asText().equals(pw.get(id)); if (ok) { String k = "sid=s" + sid.size(); sid.put(k, id); x.getResponseHeaders().add("set-cookie", k + "; Path=/"); } send(x, ok ? 200 : 401, "{}"); return; }
            if (p.equals("/api/signup") && login.equals("/signin") && rejected.add("signup")) { send(x, 400, "{}"); return; }
            if (p.equals("/api/signup")) { if (id.startsWith("apimapper-")) log.add("new signup"); pw.put(id, d.path("pw").asText()); send(x, 201, "{}"); return; } // 응답을 읽지 않고 바로 화면을 옮기는 웹
            if (p.equals(login) && (!login.equals("/") || me == null || !pw.containsKey(me))) { send(x, 200, send + "<form onsubmit=\"event.preventDefault(); send('POST', '/api/login', { id: a.value, pw: b.value }, '/')\"><input id=a name=user><input id=b type=password name=password><button type=submit>로그인</button></form>" + (checked.isEmpty() ? "<a href=/signup>회원가입</a>" : "")); return; }
            if (p.equals("/signup") && checked.isEmpty()) { send(x, 200, send + "<form onsubmit=\"event.preventDefault(); send('POST', '/api/signup', { id: a.value, pw: b.value }, '" + login + "')\"><input id=a type=email name=email><input id=b type=password name=password><button type=submit>가입</button></form>"); return; }
            if (me == null || !pw.containsKey(me)) { if (!p.startsWith("/api")) x.getResponseHeaders().add("location", login); send(x, p.startsWith("/api") ? 401 : 302, ""); return; }
            String who = me.startsWith("apimapper-") ? "new" : me;
            if (p.equals("/api/password") && d.path("now").asText().equals(pw.get(me))) { log.add(who + " password"); pw.put(me, d.path("next").asText()); }
            if (p.equals("/api/logout")) { log.add(who + " logout"); sid.remove(key); }
            if (p.equals("/api/me") && m.equals("DELETE")) { log.add(who + " leave"); pw.remove(me); }
            if (p.equals("/")) log.add(who + " page");
            send(x, p.equals("/") || p.startsWith("/api") ? 200 : 404, p.startsWith("/api") ? "{}" : p.equals("/") ? send + "<form onsubmit=\"event.preventDefault(); send('PUT', '/api/password', { now: a.value, next: b.value })\"><input id=a type=password name=currentPassword placeholder='현재 비밀번호'><input id=b type=password name=newPassword placeholder='새 비밀번호'><button type=submit>비밀번호 변경</button></form><button onclick=\"send('POST', '/api/logout', {}, '/login')\">로그아웃</button><button onclick=\"send('DELETE', '/api/me', {}, '/login')\">회원 탈퇴</button>" : "<h1>없음</h1>");
        });
        java.nio.file.Path out = java.nio.file.Files.createTempDirectory("disposable"), file = out.resolve("config.json"); List<String> names = checked.isEmpty() ? List.of("lead1", "staff1") : List.of("lead1", "lead2", "staff1", "staff2");
        Util.M.writeValue(file.toFile(), Map.of("target", "http://127.0.0.1:" + s.getAddress().getPort() + "/", "outDir", out.toString(), "login", Map.of("successNotUrlContains", "login"), "discover", Map.of("useKatana", false),
                "roles", names.stream().map(n -> Map.of("name", n, "level", n.startsWith("lead") ? 2 : 1, "username", n, "password", "Lab-" + n)).toList(),
                "crawl", Map.of("disposableAccount", true, "disposableRoles", checked.isEmpty() ? List.of() : List.of(checked.split(",")), "parallelRoles", 1, "screenshots", false, "maxMinutesPerRole", 1)));
        Main.cfg = Cfg.load(file); Guard.active = Main.cfg;
        Main.crawl(new Model.Discovered(), new Model.Katana());
        List<String> did = log.stream().filter(l -> !l.endsWith(" page")).distinct().toList();
        if (checked.isEmpty()) {
            eq(did, List.of("new signup", "new password", "new logout", "new leave"));
            int at = log.indexOf("new signup"); eq(log.subList(0, at).containsAll(List.of("lead1 page", "staff1 page")), true); eq(log.subList(at, log.size()).stream().anyMatch(l -> l.startsWith("lead1") || l.startsWith("staff1")), false);
        } else eq(did, List.of("lead2 password", "lead2 logout", "lead2 leave", "staff2 password", "staff2 logout", "staff2 leave"));
        eq(pw.get("lead1"), "Lab-lead1"); eq(pw.get("staff1"), "Lab-staff1"); // 일회용이 아닌 계정은 그대로
        Main.cfg = null; Guard.active = null; s.stop(0);
        System.out.println("ok 일회용 계정: " + (checked.isEmpty() ? "모든 역할이 끝난 뒤 새로 가입 (로그인 화면 " + login + ")" : "체크한 계정을 모두 실행"));
    }

    /** 역할마다 HAR 원문 저장: 요청 수 비교, 비밀번호 가리기, 잘린 본문, 순서, 저장 실패 */
    static void har() throws Exception {
        String pw = "Har#Pass-77&x"; Mask.add(pw); byte[] png = ("\u0089PNG\u00ff\u0000" + pw + "\u00fe").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(); x.getRequestBody().readAllBytes(); if (p.equals("/api/slow")) Util.nap(1200);
            x.getResponseHeaders().add("content-type", p.startsWith("/api") ? "application/json" : p.equals("/a.png") ? "image/png" : "text/html; charset=utf-8");
            if (p.equals("/a.png")) { x.sendResponseHeaders(200, png.length); x.getResponseBody().write(png); x.close(); return; }
            send(x, 200, p.equals("/api/me") ? "{\"password\":\"다른값\",\"memo\":\"" + pw + "\"}" : p.equals("/api/big") ? "가".repeat(330) + pw + "b".repeat(2000) : p.startsWith("/api") ? "{\"slow\":1}" : "<h1>x</h1>");
        });
        java.nio.file.Path out = java.nio.file.Files.createTempDirectory("har"); Cfg c = new Cfg(); c.out = out; c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.exemptRx = Util.rx("login|refresh"); Guard.active = c;
        var a = new Cfg.Role(); a.name = "staff#21"; var b = new Cfg.Role(); b.name = "lead/22"; c.roles.addAll(List.of(a, b)); eq(Har.folder(c, "lead/22").getFileName().toString(), "lead_22"); eq(Har.folder(c, "..").getFileName().toString(), "_");
        java.util.function.Supplier<Map<String, Model.HarCheck>> rows = () -> { Map<String, Model.HarCheck> m = new HashMap<>(); for (var r : Util.readJson(out.resolve("har-check.json"), new com.fasterxml.jackson.core.type.TypeReference<List<Model.HarCheck>>() {}, List.of())) m.put(r.role, r); return m; };
        java.util.function.BiConsumer<Browser, Object[]> visit = (br, v) -> { // 역할, 화면에서 부를 코드
            var k = Har.open(br, c, (Cfg.Role) v[0]); var w = Util.scopeGuard(k, c); w.role = (Cfg.Role) v[0]; var p = k.newPage(); p.navigate(c.target + "home"); p.evaluate((String) v[1]); Har.close(k);
        };
        int max = Har.maxBody; Har.maxBody = 1000; Har.begin(c, r -> true);
        try (var z = new Util.Session(c)) {
            visit.accept(z.browser, new Object[]{a, "async (pw) => { await fetch('/api/me?password=abc'); await fetch('/api/big'); await fetch('/a.png'); await fetch('/api/login', { method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body: 'user=u1&pwd=zzz' }); fetch('/api/slow'); }"});
            var har = Util.M.readTree(out.resolve("har/staff#21/1.har").toFile()).path("log").path("entries"); Map<String, com.fasterxml.jackson.databind.JsonNode> by = new HashMap<>(); har.forEach(e -> by.put(U.of(e.path("request").path("url").asText()).pathname, e));
            java.util.function.Function<String, byte[]> body = u -> { try { return java.nio.file.Files.readAllBytes(out.resolve("har/staff#21").resolve(by.get(u).path("response").path("content").path("_file").asText())); } catch (Exception e) { throw new RuntimeException(e); } };
            eq(rows.get().get("staff#21").harCount, 6); eq(rows.get().get("staff#21").eventCount, 6); eq(rows.get().get("staff#21").missing.size(), 0);
            eq(new String(body.apply("/api/slow"), "UTF-8"), "{\"slow\":1}"); // 닫기 전에 늦은 응답까지 기다린다
            eq(new String(body.apply("/api/me"), "UTF-8"), "{\"password\":\"" + Mask.tag(3) + "\",\"memo\":\"" + Mask.tag(13) + "\"}"); eq(by.get("/api/me").path("request").path("url").asText().endsWith("password=" + Mask.tag(3)), true); eq(by.get("/api/me").path("request").path("queryString").get(0).path("value").asText(), Mask.tag(3));
            byte[] big = body.apply("/api/big"); eq(big.length, 1000); eq(new String(big, "UTF-8").startsWith("가".repeat(330) + "[가림"), true); // 잘린 자리에 걸친 비밀번호
            var bc = by.get("/api/big").path("response").path("content"); eq(bc.path("_truncated").asBoolean(), true); eq(bc.path("size").asInt(), 990 + 13 + 2000); eq(by.get("/api/me").path("response").path("content").has("_truncated"), false);
            byte[] im = body.apply("/a.png"); eq(im[0], png[0]); eq(im[4], png[4]); eq(im[im.length - 1], png[png.length - 1]); eq(im.length, 7 + Mask.tag(13).getBytes("UTF-8").length); // 그림의 나머지 바이트는 그대로
            for (var q : by.get("/api/login").path("request").path("postData").path("params")) eq(q.path("value").asText(), q.path("name").asText().equals("pwd") ? Mask.tag(3) : "u1");
            c.crawl.readOnly = true; visit.accept(z.browser, new Object[]{a, "() => fetch('/api/docs', { method: 'POST', body: '{}' }).catch(() => {})"}); c.crawl.readOnly = false; // 막은 요청도 양쪽에 센다
            eq(java.nio.file.Files.exists(out.resolve("har/staff#21/2.har")), true); eq(rows.get().get("staff#21").harCount, 8); eq(rows.get().get("staff#21").eventCount, 8);
            java.nio.file.Files.writeString(out.resolve("har/lead_22"), "x"); visit.accept(z.browser, new Object[]{b, "() => fetch('/api/x')"}); // 폴더를 만들 수 없어도 실행은 이어 간다
            var bad = rows.get().get("lead/22"); eq(bad.harCount, 0); eq(bad.eventCount, 2); eq(bad.missing.size(), 2); eq(bad.missing.get(0).reason.startsWith("HAR를 저장하지 못함"), true); eq(bad.missing.get(1).url, c.target + "api/x");
            Har.begin(c, r -> r.equals("staff#21")); eq(java.nio.file.Files.exists(out.resolve("har/staff#21")), false); visit.accept(z.browser, new Object[]{a, "() => 1"}); // 다시 돌린 역할만 새로 센다
            eq(rows.get().get("staff#21").harCount, 1); eq(rows.get().get("lead/22").eventCount, 2);
        }
        try (var w = java.nio.file.Files.walk(out)) { for (var p : w.sorted(Comparator.reverseOrder()).toList()) { if (java.nio.file.Files.isRegularFile(p)) eq(new String(java.nio.file.Files.readAllBytes(p), java.nio.charset.StandardCharsets.ISO_8859_1).contains(pw), false); eq(p.toString().endsWith(".part"), false); java.nio.file.Files.delete(p); } }
        Har.maxBody = max; Guard.active = null; s.stop(0);
        System.out.println("ok 역할별 HAR 저장과 요청 수 비교");
    }

    /** 폼 제출: 직접 만든 드롭다운, 오류가 가리킨 칸만 고치기, 세 번까지, 이유 기록, 안전 모드 */
    static void forms(boolean readOnly) throws Exception {
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        String js = "<script>const val = (f) => Object.fromEntries([...f.querySelectorAll('input, textarea')].map((e) => [e.name, e.value])); async function go(e, u, b) { e.preventDefault(); const f = e.target, r = await fetch(u, { method: 'POST', body: JSON.stringify({ ...val(f), ...b }) }), j = await r.json().catch(() => ({})); f.querySelector('.error-text').textContent = r.ok ? '' : j.message || ''; }</script>";
        Map<String, String> pages = new HashMap<>();
        // 역할 표시가 없는 드롭다운 하나, 버튼 목록 하나. 고르지 않으면 400
        pages.put("/drop", js + "<form onsubmit=\"go(event, '/api/drop', { kind: k.textContent, city: c.textContent })\"><input name=title><div class=select-box><div id=k style='cursor:pointer' onclick=\"l.hidden = false\">선택하세요</div><ul id=l hidden><li onclick=\"k.textContent = '회의'; l.hidden = true\">회의</li><li onclick=\"k.textContent = '휴가'; l.hidden = true\">휴가</li></ul></div>"
                + "<button type=button id=c aria-haspopup=listbox onclick=\"m.hidden = false\">도시</button><div id=m role=listbox hidden><div role=option onclick=\"c.textContent = '서울'; m.hidden = true\">서울</div></div><p class=error-text></p><button type=submit>등록</button></form>");
        pages.put("/fix", js + "<form onsubmit=\"go(event, '/api/fix')\"><label>제목 <input name=title></label><label>연락처 <input name=contact></label><p class=error-text></p><button type=submit>저장</button></form>");
        pages.put("/dup", js + "<form onsubmit=\"go(event, '/api/dup')\"><label>별명 <input name=nick></label><p class=error-text></p><button type=submit>저장</button></form>");
        pages.put("/bad", js + "<form onsubmit=\"go(event, '/api/bad')\"><input name=title><p class=error-text></p><button type=submit>저장</button></form>");
        pages.put("/off", "<form onsubmit='return false'><input name=title><button type=submit disabled>저장</button></form>");
        pages.put("/none", "<form onsubmit='return false'><input name=title><button type=submit>저장</button></form>");
        pages.put("/native", js + "<form onsubmit=\"go(event, '/api/native')\"><input name=title><input name=code pattern='[0-9]{6}' required><p class=error-text></p><button type=submit>저장</button></form>");
        pages.put("/find", "<form action=/found><input name=q><button type=submit>검색</button></form>"); pages.put("/found", "<h1>결과</h1>");
        pages.put("/pw", js + "<form onsubmit=\"go(event, '/api/pw')\"><input name=nick><input type=password name=secret><p class=error-text></p><button type=submit>저장</button></form>");
        // 멘션 목록이 달린 여러 줄 칸, 주소에 session 이 든 저장, 저장 뒤 토큰 갱신 (이슈 113)
        pages.put("/talk", js + "<form onsubmit=\"go(event, '/api/talk')\"><textarea name=body role=combobox aria-autocomplete=list></textarea><p class=error-text></p><button type=submit>등록</button></form>");
        pages.put("/chat", js + "<form onsubmit=\"go(event, '/api/chat/sessions')\"><input name=q><p class=error-text></p><button type=submit>보내기</button></form>");
        pages.put("/again", js + "<form onsubmit=\"go(event, '/api/again').catch(() => {}).then(() => fetch('/api/auth/refresh', { method: 'POST' }))\"><input name=title><p class=error-text></p><button type=submit>저장</button></form>");
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(), b = new String(x.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); if (!x.getRequestMethod().equals("GET")) calls.add(p + " " + b);
            x.getResponseHeaders().add("content-type", (p.startsWith("/api") ? "application/json" : "text/html") + "; charset=utf-8");
            if (!p.startsWith("/api")) { send(x, pages.containsKey(p) ? 200 : 404, pages.getOrDefault(p, "x")); return; }
            boolean fine = switch (p) { case "/api/drop" -> (b.contains("회의") || b.contains("휴가")) && b.contains("서울"); case "/api/fix" -> b.contains("010-1234-5678"); case "/api/talk" -> b.contains("자동 입력 본문"); case "/api/native", "/api/chat/sessions", "/api/auth/refresh" -> true; default -> false; };
            send(x, fine ? 201 : p.equals("/api/dup") ? 409 : p.equals("/api/bad") ? 500 : 400, fine ? "{}" : "{\"message\":\"" + Map.of("/api/fix", "연락처 형식이 아닙니다 (전화번호)", "/api/dup", "이미 있는 별명입니다", "/api/bad", "서버 오류").getOrDefault(p, "값을 확인하세요") + "\"}");
        });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.crawl.readOnly = readOnly; c.crawl.allowPasswordForms = true; c.crawl.dummyEmail = "apimapper@example.com"; c.crawl.dummyEmails = List.of("apimapper@example.com"); c.apiPrefix = "/api"; c.exemptRx = Util.rx("refresh|token|login|signin|session"); Guard.active = c; Crawl.FORMS.clear();
        var r = new Cfg.Role(); r.name = "staff"; r.username = "u1"; r.level = 1; c.roles.add(r); Map<String, Model.FormLog> got = new HashMap<>();
        try (var b = new Util.Session(c)) {
            Crawl k = new Crawl(c, r, new ArrayList<>()); k.context = b.browser.newContext(Util.ctxOpts()); var w = Util.scopeGuard(k.context, c); w.role = r; w.onBlocked = k::hold; w.onRedirect = k::holdRedirect;
            k.stamp(); k.context.onRequestFinished(q -> { var z = q.response(); if (z != null && Crawl.apiLike(q, z, "/api")) { k.state.reqCount++; k.sink.add(k.exchange(q, z, Crawl.bodyText(z))); } });
            k.page = k.context.newPage(); k.state.pwCurrent = "Test-pw-12345";
            for (String u : List.of("/drop", "/fix", "/dup", "/bad", "/off", "/none", "/native", "/find", "/pw", "/talk", "/chat", "/again")) {
                Util.open(k.page, c.target + u.substring(1)); k.state.page = u; Util.settle(k.page); k.fillAndSubmit(k.forms().first()); eq(Crawl.FORMS.size(), got.size() + 1); got.put(u, Crawl.FORMS.get(got.size()));
            }
        }
        Map<String, String> end = new TreeMap<>(); got.forEach((u, f) -> end.put(u, f.result + " " + f.reason + " " + f.attempts.size()));
        for (var f : got.values()) eq(f.reason != null, f.result.matches("FAILED|NOT_SENT")); // 실패한 폼마다 이유
        eq(end.remove("/talk"), readOnly ? "HELD null 1" : "SENT null 1"); eq(got.get("/talk").attempts.get(0).values.get("body"), "apimapper 자동 입력 본문"); // 글자를 넣어 보낸다
        eq(end.remove("/again"), readOnly ? "HELD null 1" : "FAILED VALIDATION 3"); for (var a : got.get("/again").attempts) eq(a.url.endsWith("/api/again"), true); // 토큰 갱신을 폼의 응답으로 보지 않는다
        String chat = end.remove("/chat"); if (readOnly) { eq(chat, "HELD null 1"); eq(got.get("/chat").attempts.get(0).url.endsWith("/api/chat/sessions"), true); } // 막은 저장은 주소에 session 이 있어도 보류
        eq(Missing.find(List.of(), List.of(), List.of(), List.of(), List.of(), new ArrayList<>(got.values())).forms().stream().anyMatch(m -> readOnly || m.page().equals("/talk")), false); // 막은 폼은 막힌 폼 목록에 없다
        calls.removeIf(q -> q.matches("/api/(talk|chat|again|auth)\\b.*") && (!readOnly || q.startsWith("/api/auth/refresh")));
        if (readOnly) {
            eq(end, new TreeMap<>(Map.of("/drop", "HELD null 1", "/fix", "HELD null 1", "/dup", "HELD null 1", "/bad", "HELD null 1", "/off", "NOT_SENT DISABLED 1", "/none", "NOT_SENT NO_REQUEST 1", "/native", "NOT_SENT NO_REQUEST 1", "/find", "SENT null 1", "/pw", "HELD null 1"))); eq(calls, List.of());
        } else {
            eq(end, new TreeMap<>(Map.of("/drop", "SENT null 1", "/fix", "SENT null 2", "/dup", "FAILED DUPLICATED 3", "/bad", "FAILED SERVER_ERROR 1", "/off", "NOT_SENT DISABLED 3", "/none", "NOT_SENT NO_REQUEST 3", "/native", "SENT null 2", "/find", "SENT null 1", "/pw", "FAILED VALIDATION 1")));
            var fix = got.get("/fix").attempts; eq(fix.get(0).message, "연락처 형식이 아닙니다 (전화번호)"); eq(fix.get(0).status, 400); eq(fix.get(1).status, 201); eq(fix.get(1).message, ""); // 가리킨 칸만 바뀐다
            eq(fix.get(0).values.get("title"), fix.get(1).values.get("title")); eq(fix.get(1).values.get("contact"), "010-1234-5678");
            eq(got.get("/dup").attempts.stream().map(a -> a.values.get("nick")).distinct().count(), 3L); eq(got.get("/fix").form, "저장"); eq(calls.size(), 1 + 2 + 3 + 1 + 1 + 1);
        }
        Crawl z = new Crawl(c, r, new ArrayList<>()); // 메시지에 맞춘 값
        eq(z.fixed("text", "input", "contact", "이메일 형식이 아닙니다", "x", null, null, 0), "apimapper@example.com"); eq(z.fixed("text", "input", "age", "18 이상이어야 합니다", "1", null, null, 0), "18");
        eq(z.fixed("text", "input", "title", "20자 이상 입력하세요", "x", null, null, 0).length() >= 20, true); eq(z.fixed("text", "input", "code", "숫자만 입력하세요", "x", "\\d{4}", null, 0), "1234"); eq(z.fixed("text", "input", "phone", "하이픈 없이 입력하세요", "010-1234-5678", null, null, 0), "01012345678");
        eq(got.get("/pw").attempts.get(0).values.get("secret"), Mask.tag(13));
        Guard.active = null; Crawl.FORMS.clear(); s.stop(0);
        System.out.println("ok 폼 제출과 이유 기록 (" + (readOnly ? "안전 모드" : "전체 실행 모드") + ")");
    }

    /** 여러 방법으로 요청을 보내 보고 서버에 닿은 것과 막은 기록을 본다 (T40) */
    static void safe(boolean readOnly) throws Exception {
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        var s = srv(x -> {
            String p = x.getRequestURI().getPath(); calls.add(x.getRequestMethod() + " " + p); x.getRequestBody().readAllBytes();
            x.getResponseHeaders().add("content-type", p.startsWith("/api") ? "application/json" : "text/html");
            String hop = Map.of("/api/hop", "/api/ex/hop", "/api/hop2", "/api/hop", "/api/ok", "/api/ok2", "/api/bye", "/account/logout", "/api/keep", "/api/ex/keep").get(p);
            if (hop != null) { x.getResponseHeaders().add("location", hop); send(x, p.equals("/api/keep") ? 307 : 302, ""); return; }
            if (p.equals("/go")) { x.getResponseHeaders().add("location", "/ex/redirect"); send(x, 302, ""); return; }
            send(x, p.equals("/api/half") ? 401 : p.startsWith("/api/zz") || p.startsWith("/api/none") ? 404 : 200, p.startsWith("/api") ? "{}" : "<h1>x</h1><iframe name=f></iframe>");
        });
        Cfg c = new Cfg(); c.target = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; c.scope = List.of("127.0.0.1"); c.excluded = Guard.rules(List.of("/ex/*", "/api/ex/*")); c.crawl.readOnly = readOnly; c.replay.tamperHeaders = false; c.discover.dictionaryProbe = false; c.exemptRx = Util.rx("login"); Guard.active = c;
        c.out = java.nio.file.Files.createTempDirectory("safe"); var r = new Cfg.Role(); r.name = "admin"; r.username = "u1"; r.level = 1; c.roles.add(r); List<Model.Exchange> sink = new ArrayList<>();
        try (var b = new Util.Session(c)) {
            Crawl k = new Crawl(c, r, sink); k.context = b.browser.newContext(Util.ctxOpts()); var w = Util.scopeGuard(k.context, c); w.role = r; w.onBlocked = k::hold; w.onRedirect = k::holdRedirect;
            Page p = k.page = k.context.newPage(); p.navigate(c.target);
            // 원래 있던 것의 삭제, 결제, 비밀번호 변경은 두 모드 모두 막는다
            p.evaluate("""
                async () => { const f = (u, m, b) => fetch(u, { method: m, body: b }).catch(() => 0);
                  await f('/api/posts/5', 'DELETE'); await f('/api/payments', 'POST', 'pay=1'); await f('/api/users/me/password', 'PUT', 'pw=1'); await f('/api/posts/5/delete', 'GET');
                  await f('/api/ex/a', 'GET'); await f('/api/ex/b', 'POST', 'b=1'); await f('/ex/a.png', 'GET');
                  await f('/api/posts', 'POST', '{"a":1}'); await f('/api/posts/5', 'PUT', 'put=1'); await f('/api/posts/5', 'PATCH', 'patch=1');
                  const d = new FormData(); d.append('t', 'multi'); d.append('f', new Blob(['file']), 'a.txt'); await f('/api/upload', 'POST', d);
                  await new Promise(z => { const x = new XMLHttpRequest(); x.onloadend = z; x.open('POST', '/api/xhr'); x.send('xhr=1'); });
                  navigator.sendBeacon('/api/beacon', 'beacon=1');
                  const g = document.createElement('form'); g.method = 'post'; g.action = '/form'; g.target = 'f'; g.innerHTML = '<input name=t value=form>'; document.body.append(g); g.submit();
                  await f('/api/auth/refresh', 'POST', 'r=1');
                  // 그림 파일처럼 끝나는 주소로 나가는 저장과 삭제
                  await f('/api/files/photo.png', 'POST', 'png=1'); await f('/api/files/5.jpg', 'DELETE'); await f('/img/logo.png', 'GET');
                  // 서버가 막을 곳으로 옮기는 요청. 허용한 곳으로 옮기는 것은 그대로 된다
                  window.hop = []; for (const u of ['/api/hop', '/api/hop2', '/api/bye', '/api/ok']) { const z = await fetch(u); window.hop.push(z.status + ' ' + new URL(z.url).pathname); }
                  await f('/api/keep', 'POST', 'keep=1');
                }""");
            eq(p.evaluate("() => window.hop"), List.of("302 /api/hop", "302 /api/hop2", "302 /api/bye", "200 /api/ok2"));
            p.waitForTimeout(500); w.login = true; p.evaluate("() => fetch('/api/auth/login', { method: 'POST', body: 'u1' })"); w.login = false;
            for (String u : List.of("ex/page", "go", "account/withdraw")) { Util.open(p, c.target + u); p.waitForTimeout(200); }
        }
        List<String> writes = calls.stream().filter(x -> !x.startsWith("GET ")).sorted().toList(), always = List.of("POST /api/auth/login", "POST /api/auth/refresh");
        eq(writes, readOnly ? always : java.util.stream.Stream.concat(always.stream(), java.util.stream.Stream.of("PATCH /api/posts/5", "POST /api/beacon", "POST /api/files/photo.png", "POST /api/keep", "POST /api/posts", "POST /api/upload", "POST /api/xhr", "POST /form", "PUT /api/posts/5")).sorted().toList());
        eq(calls.stream().anyMatch(x -> x.contains("/ex/") || x.contains("/delete") || x.contains("withdraw") || x.contains("logout")), false); eq(calls.contains("GET /img/logo.png") && calls.contains("GET /api/ok2"), true);
        // 막은 요청마다 메서드, 주소, 이유가 있고, 본문을 보내려 했으면 본문도 있다
        Map<String, String> held = new TreeMap<>(); for (var x : sink) { eq(x.held, true); eq(x.status, 0); held.put(x.method + " " + U.of(x.url).pathname, x.blockReason + (x.postData == null ? "" : " 본문")); }
        Map<String, String> want = new TreeMap<>(Map.of("DELETE /api/posts/5", "DANGEROUS", "POST /api/payments", "DANGEROUS 본문", "PUT /api/users/me/password", "DANGEROUS 본문", "GET /api/posts/5/delete", "DANGEROUS", "GET /account/withdraw", "DANGEROUS",
                "GET /api/ex/a", "EXCLUDED", "POST /api/ex/b", "EXCLUDED 본문", "GET /ex/page", "EXCLUDED", "GET /ex/redirect", "EXCLUDED"));
        want.put("DELETE /api/files/5.jpg", "DANGEROUS"); want.put("GET /api/ex/hop", "EXCLUDED");
        if (readOnly) for (String u : List.of("POST /api/posts", "PUT /api/posts/5", "PATCH /api/posts/5", "POST /api/upload", "POST /api/xhr", "POST /api/beacon", "POST /form", "POST /api/files/photo.png", "POST /api/keep")) want.put(u, "SAFE_MODE 본문");
        eq(held, want);

        // API 목록: 막힌 화면 이동은 빼고, 막기만 한 것은 REQUEST_ONLY
        var got = new Model.Exchange(); got.role = "admin"; got.page = "/"; got.action = "load"; got.method = "GET"; got.url = c.target + "api/posts"; got.status = 200; got.resBody = "{}"; sink.add(got);
        var inv = Normalize.buildInventory(Main.used(sink)); Map<String, String> st = new TreeMap<>(); inv.forEach(e -> st.put(e.key, e.recordState));
        eq(st.get("GET /api/posts"), "FULL"); eq(st.get("DELETE /api/posts/{id}"), "REQUEST_ONLY"); eq(st.keySet().stream().anyMatch(x -> x.startsWith("GET /ex") || x.contains("withdraw")), false); eq(st.values().stream().filter("FULL"::equals).count(), 1L);
        // 다시 부르기와 탐침도 막은 곳으로 보내지 않고, 부르지 않은 후보는 주소와 이유를 남긴다
        List<Model.Candidate> cs = new ArrayList<>(); for (String u : List.of("/api/ex/deep", "/api/reports/purge", "/api/payments", "/api/half", "/api/none", "/api/open")) { var x = new Model.Candidate(); x.template = u; x.source = "js-bundle"; cs.add(x); }
        var dict = new Model.Candidate(); dict.template = "/api/ex/dict"; dict.source = "dictionary(child)"; dict.dictionary = true; cs.add(dict);
        int before = calls.size(); var rp = new Replay(c, c.roles, Map.of()).run(inv, cs); Map<String, String> ps = new TreeMap<>(); rp.probes.forEach(x -> ps.put(x.template, x.recordState + " " + x.blockReason + " " + x.exists));
        eq(ps, new TreeMap<>(Map.of("/api/ex/deep", "ADDRESS_ONLY EXCLUDED false", "/api/reports/purge", "ADDRESS_ONLY DANGEROUS false", "/api/half", "ADDRESS_ONLY null false", "/api/none", "null null false", "/api/open", "null null true", "/api/payments", "null null true")));
        eq(calls.subList(before, calls.size()).stream().anyMatch(x -> !x.startsWith("GET ") || x.contains("/ex/") || x.contains("purge")), false);
        Guard.active = null; s.stop(0);
        System.out.println("ok " + (readOnly ? "안전 모드" : "전체 실행 모드") + "에서 막은 요청과 기록 상태");
    }

    public static void main(String[] a) throws Exception {
        eq(sim(List.of("보낸 쪽지함", "사원2 8분 전 자동 입력 본문", "팀장1 8분 전 회의 안내"), "사원2 방금 자동 입력 본문", false), "사원2 8분 전 자동 입력 본문");
        eq(sim(List.of("개발팀 삭제", "apimapper-test (수정) 수정", "apimapper-test (수정) 삭제"), "apimapper-test 삭제", true), "apimapper-test (수정) 삭제");
        eq(sim(List.of("취소", "저장"), "삭제", true), null);
        eq(Crawl.classOf("BUTTON||사원2 방금 안녕|b#0"), Crawl.classOf("BUTTON||사원2 2분 전 안녕|b#1"));
        System.out.println("ok 바뀐 버튼 찾기");
        java.nio.file.Path d = java.nio.file.Path.of("x");
        eq(Crawl.fileFor(d, "/board/notice", "board_notice"), "board_notice"); eq(Crawl.fileFor(d, "/board/NOTICE", "board_NOTICE"), "board_NOTICE-2"); eq(Crawl.fileFor(d, "/board/notice", "board_notice"), "board_notice");
        System.out.println("ok 대소문자만 다른 화면의 캡처 이름");

        guard(); unreachable();
        mask();
        stack(); site(); missing();
        docs(); access(); shots();
        replay(); peers(); peerSkips(); disposable("lead2,staff2"); disposable(""); disposable("", "/signin"); disposable("", "/"); safe(true); safe(false); forms(true); forms(false); har(); screens("/login"); screens("/signin"); edges(); origin(); throttled();

        OwnersTest.run();

        AtomicInteger hits = new AtomicInteger();
        var out = srv(x -> { hits.incrementAndGet(); send(x, 200, "outside"); });
        String outside = "http://127.0.0.1:" + out.getAddress().getPort() + "/x";
        var app = srv(x -> {
            String u = x.getRequestURI().toString();
            if (u.equals("/out")) { x.getResponseHeaders().add("location", outside); send(x, 302, ""); return; }
            if (u.equals("/in")) { x.getResponseHeaders().add("location", "/home"); x.getResponseHeaders().add("set-cookie", "a=1"); send(x, 302, ""); return; }
            if (u.equals("/slow")) Util.nap(600);
            x.getResponseHeaders().add("content-type", "text/html");
            send(x, 200, "<h1>" + u + "</h1><p>" + x.getRequestHeaders().getFirst("cookie") + "</p><a href='/out'>go</a><button id=a onclick=\"fetch('/slow')\">a</button><button id=b onclick=\"fetch('/fast')\">b</button>");
        });
        Cfg cfg = new Cfg(); String base = "http://localhost:" + app.getAddress().getPort(); cfg.target = base; cfg.scope = List.of("localhost:" + app.getAddress().getPort());
        Cfg.Role role = new Cfg.Role(); role.name = "t";
        try (var s = new Util.Session(cfg)) {
            Crawl c = new Crawl(cfg, role, new ArrayList<>()); c.context = s.browser.newContext(); Util.scopeGuard(c.context, cfg);
            Auth.Store st = new Auth.Store(); Auth.sniff(c.context, st, cfg);
            Page p = c.page = c.context.newPage();
            eq(p.navigate(base + "/out").headers().get("x-apimapper-status"), "302");
            p.navigate(base + "/in");
            eq(p.url(), base + "/home"); eq(p.content().contains("a=1"), true);
            p.click("a"); p.waitForTimeout(500); eq(hits.get(), 0);
            System.out.println("ok 범위 밖 리다이렉트 차단, 안쪽 리다이렉트와 쿠키 유지");
            Map<String, String> got = new HashMap<>();
            c.stamp(); c.context.onRequestFinished(r -> got.put(U.of(r.url()).pathname, c.stamps.get(r)[1]));
            p.navigate(base + "/home");
            c.state.action = "click:a"; p.click("#a"); c.state.action = "click:b"; p.click("#b"); p.waitForTimeout(1000);
            eq(got.get("/slow"), "click:a"); eq(got.get("/fast"), "click:b");
            System.out.println("ok 늦은 응답도 누른 버튼으로 기록");
        }
        System.exit(0);
    }
}
