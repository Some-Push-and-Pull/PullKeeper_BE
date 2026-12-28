package apimapper;

import com.sun.net.httpserver.HttpServer;
import com.microsoft.playwright.*;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** 자체 점검: 보내도 되는 요청인지, 비밀번호 가리기, 바뀐 버튼 찾기, 범위 밖 리다이렉트 차단, 늦은 응답의 동작 기록. 실행: java -cp ... apimapper.SelfTest */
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
        // 원래 있던 것(5)은 막고, 도구가 만든 것(9)은 삭제 단계에서만 보낸다
        c.owned.learn("GET", b + "/posts", 200, "[{\"id\":5}]", null); c.owned.learn("POST", b + "/posts", 201, "{\"id\":9}", null); c.owned.learn("POST", b + "/posts", 200, "{\"id\":5}", null);
        c.owned.learn("POST", b + "/carts/items", 200, "{\"id\":1,\"items\":[]}", null);
        eq(why(c, w, "DELETE", b + "/posts/9"), Guard.DANGEROUS); w.deletePhase = true;
        eq(why(c, w, "DELETE", b + "/posts/9"), null); eq(why(c, w, "DELETE", b + "/posts/5"), Guard.DANGEROUS); eq(why(c, w, "DELETE", b + "/posts/9/comments/5"), Guard.DANGEROUS); eq(why(c, w, "DELETE", b + "/carts/items/1"), Guard.DANGEROUS);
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

    public static void main(String[] a) throws Exception {
        eq(sim(List.of("보낸 쪽지함", "사원2 8분 전 자동 입력 본문", "팀장1 8분 전 회의 안내"), "사원2 방금 자동 입력 본문", false), "사원2 8분 전 자동 입력 본문");
        eq(sim(List.of("개발팀 삭제", "apimapper-test (수정) 수정", "apimapper-test (수정) 삭제"), "apimapper-test 삭제", true), "apimapper-test (수정) 삭제");
        eq(sim(List.of("취소", "저장"), "삭제", true), null);
        System.out.println("ok 바뀐 버튼 찾기");

        guard();
        mask();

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
