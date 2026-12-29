package apimapper;

import apimapper.Model.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;
import java.util.stream.Collectors;
import static apimapper.Util.*;

/** 1, 2단계: 사이트 유형 판별과 공개 경로 확인, JS 번들 속 경로 문자열과 katana 로 후보 수집 */
final class Discover {
    static final List<String> WELL_KNOWN = List.of("/robots.txt", "/sitemap.xml", "/openapi.json", "/swagger.json", "/swagger-ui.html", "/swagger-ui/index.html", "/api-docs",
            "/v3/api-docs", "/v2/api-docs", "/api/v3/api-docs", "/api/swagger-ui/index.html", "/api/openapi.json", "/graphql", "/api/graphql",
            "/actuator", "/api/actuator", "/actuator/mappings", "/api/actuator/mappings", "/.well-known/security.txt");

    static Fp fingerprint(Cfg cfg) {
        Fp f = new Fp(); long t0 = System.currentTimeMillis();
        Res root = send(HTTP, "GET", cfg.target, Map.of(), null, 8000); String at = cfg.target;
        for (int hop = 0; hop < 5 && root.status() >= 300 && root.status() < 400 && root.h("location") != null && System.currentTimeMillis() - t0 < 8000; hop++) { // 첫 주소가 로그인 화면 등으로 넘어가면 도착한 화면을 본다
            String to = U.of(root.h("location"), at).href(); Res r = isHttp(to) ? send(HTTP, "GET", to, Map.of(), null, 8000) : null;
            if (r == null || r.status() == 0) break; // 범위 밖이나 제외 범위
            root = r; at = to;
        }
        if (!at.equals(cfg.target)) f.landed = at;
        String html = root.body();
        Matcher m = rx("<script[^>]+src=[\"']([^\"']+)[\"']").matcher(html);
        while (m.find()) f.scripts.add(m.group(1));
        String text = rx("<script[\\s\\S]*?</script>").matcher(html).replaceAll("").replaceAll("<[^>]+>", "").trim();
        f.markers.put("reactRoot", has(Pattern.compile("id=[\"'](root|app)[\"']"), html));
        f.markers.put("nextData", html.contains("__NEXT_DATA__"));
        f.markers.put("nuxt", html.contains("__NUXT__"));
        f.markers.put("vite", has(Pattern.compile("type=[\"']module[\"']"), html));
        f.markers.put("angular", has(Pattern.compile("ng-version|<app-root"), html));
        // 오류 페이지는 한 번만 부른다. 첫 응답까지 합쳐 10초를 넘기지 않는다
        Res err = send(HTTP, "GET", U.of(TechStack.MISSING_PATH, cfg.target).href(), Map.of("Accept", "text/html,*/*;q=0.8"), null, (int) Math.max(1000, 10000 - (System.currentTimeMillis() - t0)));
        if (err.status() != 0) f.errorPage = seen(TechStack.MISSING_PATH, err);
        TechStack.identify(f, root, err);
        boolean spa = (f.markers.get("reactRoot") || f.markers.get("nextData") || f.markers.get("nuxt") || f.markers.get("angular")) && text.length() < 400;
        if (cfg.discover.probeWellKnown) for (String p : WELL_KNOWN) {
            Res r = send(HTTP, "GET", U.of(p, cfg.target).href(), Map.of(), null, 8000);
            // SPA 는 모르는 경로에도 첫 화면을 준다 → 루트와 같은 HTML 이면 '없음'
            if (r.status() == 0 || r.status() == 404 || r.ct().contains("text/html") && r.body().equals(html)) continue;
            f.wellKnown.add(seen(p, r));
        }
        f.target = cfg.target; f.status = root.status(); f.server = root.h("server"); f.poweredBy = root.h("x-powered-by");
        for (String k : List.of("content-security-policy", "x-frame-options", "strict-transport-security", "x-content-type-options")) if (root.h(k) != null) f.securityHeaders.put(k, root.h(k));
        f.type = spa ? "SPA (client-rendered)" : "server-rendered / hybrid";
        f.strategy = spa ? "브라우저 상호작용 크롤 위주 + JS 번들 문자열 추출 보강" : "링크 크롤(katana) 위주 + 브라우저 크롤 보강";
        choose(f, spa);
        log("[fingerprint] " + f.type + ", scripts=" + f.scripts.size() + ", well-known hits=" + f.wellKnown.size());
        log("[fingerprint] " + f.techStack.stream().map(t -> t.kind + "=" + t.name).collect(Collectors.joining(", ")) + ", 버전 노출 " + f.versionLeaks.size() + "건");
        return f;
    }
    /** 종류에 맞는 수집 설정(profiles/site-*.json)을 고른다. 서버 렌더링과 혼합형은 아직 가리지 못해 혼합형으로 둔다 (3.1.4) */
    private static void choose(Fp f, boolean spa) {
        String marks = f.markers.entrySet().stream().filter(e -> e.getValue()).map(Map.Entry::getKey).collect(Collectors.joining(", "));
        f.siteProfile = spa ? "spa" : "hybrid"; f.appliedProfile = "spa";
        f.siteProfileReason = spa ? "첫 HTML 에 글이 거의 없고 SPA 흔적이 있음: " + marks : f.status == 0 ? "첫 응답을 받지 못해 종류를 알 수 없음" : "SPA 로 볼 근거가 부족해 서버 렌더링인지 혼합형인지 알 수 없음";
        log("[fingerprint] 수집 설정 " + f.siteProfile + " (" + f.siteProfileReason + ")" + (spa ? "" : ". 이번에는 SPA 설정으로 실행"));
    }
    private static WellKnown seen(String path, Res r) {
        WellKnown w = new WellKnown(); w.path = path; w.status = r.status(); w.contentType = r.ct(); w.size = r.body().length(); w.sample = cut(r.body(), 300);
        return w;
    }

    private static final Pattern STR = Pattern.compile("([\"'`])(/[A-Za-z0-9_\\-./{}$:?=&]*?)\\1");
    private static String clean(String raw) {
        String p = raw.replaceAll("\\$\\{[^}]*\\}", "{param}").replaceFirst("(?s)\\?.*\\z", "");
        if (p.length() < 2 || p.length() > 120 || p.startsWith("//") || !p.matches("(?s).*[A-Za-z].*") || has(ASSET, p) || p.matches("(?s).*\\s.*")) return null;
        if (p.matches("/[A-Za-z]{1,2}") || p.contains("..")) return null; // 정규식, 날짜 형식 같은 잡음
        p = p.replaceFirst("/+\\z", "");
        return p.isEmpty() ? "/" : p;
    }
    static Discovered scanBundles(Cfg cfg, Fp fp) {
        Set<String> seen = new LinkedHashSet<>(), base = new LinkedHashSet<>();
        Deque<String> q = new ArrayDeque<>();
        for (String s : fp.scripts) { String u = U.of(s, fp.landed == null ? cfg.target : fp.landed).href(); if (inScope(u, cfg.scope)) q.add(u); }
        Map<String, Set<String>> paths = new LinkedHashMap<>();
        Pattern chunk = Pattern.compile("[\"'`]((?:\\.{0,2}/)?(?:assets|static|js|chunks)/[^\"'`]+?\\.js)[\"'`]"), bu = Pattern.compile("baseURL\\s*:\\s*[\"'`]([^\"'`]+)[\"'`]"),
                route = Pattern.compile("(?<![A-Za-z0-9_])path\\s*:\\s*([\"'`])([A-Za-z][A-Za-z0-9_\\-/:]*)\\1");
        while (!q.isEmpty() && seen.size() < 200) {
            String url = q.poll();
            if (!seen.add(url)) continue;
            Res r = send(HTTP_FOLLOW, "GET", url, Map.of(), null, 10000);
            if (r.status() < 200 || r.status() > 299 || r.body().isEmpty()) continue;
            String src = r.body(), from = url.substring(url.lastIndexOf('/') + 1);
            Matcher m = chunk.matcher(src);
            while (m.find()) { String n = U.of(m.group(1), url).href(); if (!seen.contains(n) && inScope(n, cfg.scope)) q.add(n); }
            m = bu.matcher(src);
            while (m.find()) base.add(m.group(1));
            String t = src.replaceAll("\\$\\{[^{}`]{0,80}\\}", "{param}");
            for (Matcher x : List.of(route.matcher(t), STR.matcher(t))) while (x.find()) {
                String p = clean(x.pattern() == route ? "/" + x.group(2) : x.group(2));
                if (p != null) paths.computeIfAbsent(p, k -> new LinkedHashSet<>()).add(from);
            }
        }
        Discovered d = new Discovered();
        d.bundles.addAll(seen); d.baseURLs.addAll(base);
        paths.forEach((p, b) -> { PathCand c = new PathCand(); c.path = p; c.kind = p.matches(".*/:[A-Za-z].*") ? "route" : "unknown"; c.from = b.stream().limit(3).toList(); d.candidates.add(c); });
        log("[discover] bundles=" + seen.size() + ", path strings=" + d.candidates.size() + ", baseURL=" + (base.isEmpty() ? "-" : String.join(",", base)));
        return d;
    }
    static Katana katana(Cfg cfg) {
        Katana k = new Katana();
        if (!cfg.excluded.isEmpty()) { log("[discover] katana 는 제외 범위를 지키지 못해 쓰지 않음"); return k; }
        try { new ProcessBuilder("katana", "-version").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor(); }
        catch (Exception e) { log("[discover] katana 없음 → 건너뜀 (설치하면 자동 사용)"); return k; }
        k.available = true;
        try {
            var tmp = java.nio.file.Files.createTempFile("katana", ".txt");
            Process p = new ProcessBuilder("katana", "-u", cfg.target, "-jc", "-kf", "all", "-d", "3", "-silent", "-nc", "-timeout", "10", "-ct", "120").redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(tmp.toFile()).start();
            if (!p.waitFor(180, TimeUnit.SECONDS)) p.destroyForcibly();
            k.urls = java.nio.file.Files.readAllLines(tmp).stream().map(String::trim).filter(u -> !u.isEmpty() && inScope(u, cfg.scope) && !isAsset(u)).distinct().toList();
            java.nio.file.Files.deleteIfExists(tmp);
            log("[discover] katana urls=" + k.urls.size());
        } catch (Exception e) { k.error = cut(e.toString(), 500); log("[discover] katana 실행 실패: " + cut(e.toString(), 200)); }
        return k;
    }
}
