package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.regex.*;
import static apimapper.Util.*;

/**
 * 기술 스택 식별 (3.1.2). 첫 응답과 없는 API 주소의 응답을 보고 이름과 근거를 적는다.
 * 여기서는 요청을 보내지 않는다. 틀릴 수 있으므로 근거 없는 이름은 적지 않는다
 */
final class TechStack {
    static final String FRONTEND = "frontend", BACKEND = "backend", WEB_SERVER = "webServer", BUILD_TOOL = "buildTool";
    static final String UNKNOWN_BACKEND = "백엔드 미식별";
    /** 오류 페이지를 보려고 부르는, 있을 리 없는 주소 */
    static final String MISSING_PATH = "/api/pullkeeper-not-found";
    private static final String JAVA = "Java/Spring", SPRING_BOOT = "Spring Boot", EXPRESS = "Express", NEXT = "Next.js", NUXT = "Nuxt";

    private record Sign(Pattern rx, String kind, String name) {}
    private static Sign sign(String rx, String kind, String name) { return new Sign(rx(rx), kind, name); }

    private static final List<Sign> POWERED_BY = List.of(sign("spring ?boot", BACKEND, SPRING_BOOT), sign("servlet|jsp", BACKEND, JAVA), sign("^express", BACKEND, EXPRESS),
            sign("^php", BACKEND, "PHP"), sign("^asp\\.net", BACKEND, "ASP.NET"), sign("^next\\.js", FRONTEND, NEXT), sign("^nuxt", FRONTEND, NUXT));
    private static final List<Sign> COOKIE = List.of(sign("^JSESSIONID\\z", BACKEND, JAVA), sign("^PHPSESSID\\z", BACKEND, "PHP"), sign("^(csrftoken|sessionid)\\z", BACKEND, "Django"),
            sign("^connect\\.sid\\z", BACKEND, EXPRESS), sign("^ASP\\.NET_SessionId\\z", BACKEND, "ASP.NET"));
    private static final List<Sign> HTML = List.of(sign("\\bng-version=[\"'][^\"']*[\"']", FRONTEND, "Angular"), sign("<app-root", FRONTEND, "Angular"),
            sign("__NEXT_DATA__", FRONTEND, NEXT), sign("self\\.__next_f", FRONTEND, NEXT), sign("__NUXT__", FRONTEND, NUXT));
    private static final List<Sign> FILE = List.of(sign("/_next/", FRONTEND, NEXT), sign("/_nuxt/", FRONTEND, NUXT), sign("(^|/)assets/index-[\\w-]{8,}\\.(js|css)", BUILD_TOOL, "Vite"));
    private static final List<Sign> ERROR_BODY = List.of(sign("Whitelabel Error Page", BACKEND, SPRING_BOOT), sign("Cannot GET /", BACKEND, EXPRESS),
            sign("\\(Express \\^?\\d[\\d.]*\\)", BACKEND, EXPRESS), sign("node_modules[/\\\\]express[/\\\\]", BACKEND, EXPRESS)); // 뒤의 둘은 errorhandler 가 보여 주는 제목과 호출 경로
    private static final Pattern LINK = rx("<link[^>]+href=[\"']([^\"']+)[\"']"), META = rx("<meta[^>]*>"), VERSION = Pattern.compile("\\d+\\.\\d+|/\\d");
    private static final List<String> VERSION_HEADERS = List.of("Server", "X-Powered-By", "X-AspNet-Version", "X-AspNetMvc-Version");

    private final List<Tech> found = new ArrayList<>();
    private final List<VersionLeak> leaks = new ArrayList<>();

    /** root: 첫 응답, error: 없는 API 주소의 응답 (보내지 못했으면 status 0) */
    static void identify(Fp f, Res root, Res error) {
        TechStack t = new TechStack();
        t.headers(root, "첫 응답");
        t.headers(error, "오류 페이지");
        t.html(root.body(), f.scripts);
        if (!error.body().equals(root.body())) t.errorBody(error.body()); // SPA 는 모르는 주소에도 첫 화면을 준다
        t.finish();
        f.techStack = t.found; f.versionLeaks = t.leaks;
    }

    private void add(String kind, String name, String evidence) {
        Tech t = found.stream().filter(x -> x.kind.equals(kind) && x.name.equals(name)).findFirst().orElse(null);
        if (t == null) { t = new Tech(); t.kind = kind; t.name = name; found.add(t); }
        if (!t.evidence.contains(evidence)) t.evidence.add(evidence);
    }
    private boolean has(String kind) { return found.stream().anyMatch(t -> t.kind.equals(kind)); }

    private void headers(Res r, String where) {
        String server = r.h("server"), powered = r.h("x-powered-by"), vary = r.h("vary");
        if (server != null) {
            String name = server.split("[/( ]", 2)[0], ev = where + " 헤더 Server: " + server;
            if (!name.isEmpty()) add(WEB_SERVER, name, ev);
            if (name.matches("(?i)apache-(tomcat|coyote)")) add(BACKEND, JAVA, ev);
        }
        if (powered != null) for (Sign s : POWERED_BY) if (Util.has(s.rx, powered)) add(s.kind, s.name, where + " 헤더 X-Powered-By: " + powered);
        for (var h : r.headers().entrySet()) if (h.getKey().equalsIgnoreCase("set-cookie")) for (String c : h.getValue()) {
            String name = c.split("=", 2)[0].trim(); // 값은 토큰일 수 있어 이름만 적는다
            for (Sign s : COOKIE) if (Util.has(s.rx, name)) add(s.kind, s.name, where + " 쿠키 이름 " + name);
        }
        // Spring 의 CORS 처리는 이 셋을 늘 함께 넣고, Spring Security 는 X-XSS-Protection 을 0 으로 준다
        if (vary != null && "0".equals(r.h("x-xss-protection")) && List.of("Origin", "Access-Control-Request-Method", "Access-Control-Request-Headers").stream().allMatch(v -> Arrays.asList(vary.split(",\\s*")).contains(v)))
            add(BACKEND, JAVA, where + " 헤더 Vary 와 X-XSS-Protection 이 Spring Security 기본값과 같음");
        for (String k : VERSION_HEADERS) {
            String v = r.h(k);
            if (!Util.has(VERSION, v) || leaks.stream().anyMatch(l -> l.header.equals(k) && l.value.equals(v))) continue;
            VersionLeak l = new VersionLeak(); l.header = k; l.value = v; l.where = where; leaks.add(l);
        }
    }

    private void html(String html, List<String> scripts) {
        for (Sign s : HTML) { Matcher m = s.rx.matcher(html); if (m.find()) add(s.kind, s.name, "HTML 의 " + m.group()); }
        Matcher m = META.matcher(html);
        while (m.find()) {
            String content = attr(m.group(), "content");
            if (!"generator".equalsIgnoreCase(attr(m.group(), "name")) || content == null || content.isBlank()) continue;
            String ev = "HTML 의 generator: " + cut(content, 100), name = cut(content.strip().replaceFirst("[\\s/]+v?\\d.*\\z", ""), 60);
            if (name.matches("(?i)(wordpress|drupal|joomla).*")) add(BACKEND, "PHP", ev);
            else if (name.matches("(?i)next\\.?js")) add(FRONTEND, NEXT, ev);
            else if (name.matches("(?i)nuxt.*")) add(FRONTEND, NUXT, ev);
            else add(BUILD_TOOL, name, ev);
        }
        List<String> files = new ArrayList<>(scripts);
        m = LINK.matcher(html);
        while (m.find()) files.add(m.group(1));
        for (Sign s : FILE) files.stream().filter(x -> Util.has(s.rx, x)).findFirst().ifPresent(x -> add(s.kind, s.name, "파일 경로 " + cut(x, 200)));
        // id="root" 는 React 만의 표시가 아니다. 더 분명한 것이 없을 때만 쓴다
        if (!has(FRONTEND) && Util.has(rx("id=[\"']root[\"']"), html)) add(FRONTEND, "React", "HTML 의 id=\"root\" (React 계열로 추정)");
    }
    private static String attr(String tag, String name) {
        Matcher m = rx("\\s" + name + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)')").matcher(tag);
        return !m.find() ? null : m.group(2) != null ? m.group(2) : m.group(3);
    }

    private void errorBody(String body) {
        for (Sign s : ERROR_BODY) { Matcher m = s.rx.matcher(body); if (m.find()) add(s.kind, s.name, "오류 페이지 본문의 " + m.group()); }
        JsonNode j = parse(body);
        if (j == null || !j.isObject()) return;
        if (j.size() == 1 && j.path("detail").asText().equals("Not Found")) add(BACKEND, "FastAPI", "오류 페이지 본문 {\"detail\":\"Not Found\"}");
        if (j.has("timestamp") && j.has("status") && j.has("error") && j.has("path")) add(BACKEND, SPRING_BOOT, "오류 페이지 본문이 Spring Boot 기본 모양(timestamp, status, error, path)");
    }

    /** Spring Boot 가 확인되면 넓은 이름(Java/Spring)의 근거를 합치고, 백엔드가 없으면 미식별로 적는다 */
    private void finish() {
        Tech java = found.stream().filter(t -> t.name.equals(JAVA)).findFirst().orElse(null);
        if (java != null && found.stream().anyMatch(t -> t.name.equals(SPRING_BOOT))) { found.remove(java); java.evidence.forEach(e -> add(BACKEND, SPRING_BOOT, e)); }
        if (!has(BACKEND)) { Tech t = new Tech(); t.kind = BACKEND; t.name = UNKNOWN_BACKEND; found.add(t); }
        List<String> order = List.of(FRONTEND, BACKEND, WEB_SERVER, BUILD_TOOL);
        found.sort(Comparator.comparingInt(t -> order.indexOf(t.kind)));
    }
}
