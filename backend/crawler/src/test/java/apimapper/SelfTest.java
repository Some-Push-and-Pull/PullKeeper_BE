package apimapper;

import com.sun.net.httpserver.HttpServer;
import com.microsoft.playwright.*;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** 자체 점검: 보내도 되는 요청인지, 비밀번호 가리기, 바뀐 버튼 찾기, 범위 밖 리다이렉트 차단, 늦은 응답의 동작 기록, 공개 API 문서 찾기. 실행: java -cp ... apimapper.SelfTest */
public class SelfTest {
    static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }
    static String sim(List<String> items, String t, boolean last) {
        List<Model.Item> l = new ArrayList<>();
        for (String x : items) { var i = new Model.Item(); i.sig = "BUTTON||" + x + "|button#0"; i.text = x; l.add(i); }
        var r = Destructive.similar(l, "BUTTON||" + t + "|button#0", last); return r == null ? null : r.text;
    }
    static HttpServer srv(com.sun.net.httpserver.HttpHandler h) throws Exception { var s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/", h); s.setExecutor(Executors.newCachedThreadPool(r -> { var t = new Thread(r); t.setDaemon(true); return t; })); s.start(); return s; }
    static void send(com.sun.net.httpserver.HttpExchange x, int st, String b) throws java.io.IOException { byte[] d = b.getBytes(); x.sendResponseHeaders(st, d.length == 0 ? -1 : d.length); x.getResponseBody().write(d); x.close(); }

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
    static void mask() {
        Mask.add("Ab1!x/y z&\"q"); Mask.add("admin");
        for (String s : List.of("p=Ab1!x/y z&\"q", "p=Ab1%21x%2Fy+z%26%22q", "p=Ab1!x%2fy%20z%26%22q", "{\"k\":\"Ab1!x/y z&\\\"q\"}")) eq(Mask.text(s).contains("[가림:비밀번호:12]") && !Mask.text(s).contains("Ab1"), true);
        eq(Mask.text("{\"newPassword\":\"zz\",\"token\":\"t\"}"), "{\"newPassword\":\"[가림:비밀번호:2]\",\"token\":\"t\"}");
        eq(Mask.content("/api/admin?id=admin&pwd=1234"), "/api/admin?id=[가림:비밀번호:5]&pwd=[가림:비밀번호:4]"); eq(Mask.text("role admin"), "role admin");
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
        eq(f.apiDocs.stream().filter(d -> d.result.equals(ApiDocs.FOUND)).map(d -> d.path + " " + d.endpointCount).toList(), List.of("/api/v3/api-docs 3")); eq(f.apiDocs.size(), 20);
        eq(f.wellKnown.stream().map(w -> w.path).toList(), List.of("/api/v3/api-docs", "/swagger-ui/index.html", "/actuator")); // 로그인 없이 열린 주소는 문서가 아니어도 적고, 첫 화면은 적지 않는다
        eq(calls.size(), 2 + Discover.WELL_KNOWN.size() + 20); eq(calls.stream().allMatch(x -> x.startsWith("GET ")), true); eq(calls.stream().anyMatch(x -> x.contains("/api/actuator")), false);
        // 문서의 주소는 화면 후보가 아니라 API 후보로 넘어간다
        var disc = Discover.scanBundles(c, f); var none = new Model.Katana();
        eq(Normalize.unobserved(List.of(), disc, none, "").stream().map(x -> x.template + " " + x.source).toList(), List.of("/api/docs/{id} api-doc", "/api/hidden api-doc")); eq(Normalize.unobserved(List.of(), disc, none, "/api").size(), 2);
        eq(Normalize.routeSeeds(disc, none, c, ""), List.of());
        Guard.active = null; s.stop(0);
        System.out.println("ok 공개 API 문서 찾기");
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

        guard();
        mask();
        stack();
        docs();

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
