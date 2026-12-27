package apimapper;

import com.sun.net.httpserver.HttpServer;
import com.microsoft.playwright.*;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** 자체 점검: 바뀐 버튼 찾기, 범위 밖 리다이렉트 차단, 늦은 응답의 동작 기록. 실행: java -cp ... apimapper.SelfTest */
public class SelfTest {
    static void eq(Object a, Object b) { if (!Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }
    static String sim(List<String> items, String t, boolean last) {
        List<Model.Item> l = new ArrayList<>();
        for (String x : items) { var i = new Model.Item(); i.sig = "BUTTON||" + x + "|button#0"; i.text = x; l.add(i); }
        var r = Destructive.similar(l, "BUTTON||" + t + "|button#0", last); return r == null ? null : r.text;
    }
    static HttpServer srv(com.sun.net.httpserver.HttpHandler h) throws Exception { var s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/", h); s.setExecutor(Executors.newCachedThreadPool(r -> { var t = new Thread(r); t.setDaemon(true); return t; })); s.start(); return s; }
    static void send(com.sun.net.httpserver.HttpExchange x, int st, String b) throws java.io.IOException { byte[] d = b.getBytes(); x.sendResponseHeaders(st, d.length == 0 ? -1 : d.length); x.getResponseBody().write(d); x.close(); }

    public static void main(String[] a) throws Exception {
        eq(sim(List.of("보낸 쪽지함", "사원2 8분 전 자동 입력 본문", "팀장1 8분 전 회의 안내"), "사원2 방금 자동 입력 본문", false), "사원2 8분 전 자동 입력 본문");
        eq(sim(List.of("개발팀 삭제", "apimapper-test (수정) 수정", "apimapper-test (수정) 삭제"), "apimapper-test 삭제", true), "apimapper-test (수정) 삭제");
        eq(sim(List.of("취소", "저장"), "삭제", true), null);
        System.out.println("ok 바뀐 버튼 찾기");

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
