package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import static apimapper.Util.*;

/**
 * 공개 API 문서 찾기 (3.1.3). 식별한 백엔드의 문서 주소부터 GET 으로 불러 결과를 나누고, 문서에 적힌 API 주소를 후보로 넘긴다.
 * 없는 주소에도 첫 화면(200)이나 401 을 주는 웹이 있어 상태 코드만으로 있다고 하지 않는다
 */
final class ApiDocs {
    static final String FOUND = "FOUND", RESTRICTED = "RESTRICTED", UNKNOWN = "UNKNOWN", GRAPHQL = "GRAPHQL", NONE = "NONE";
    static final int MAX_REQUESTS = 20, MAX_PATHS = 500;
    private static final long TIME_LIMIT_MS = 30000;
    /** /actuator 아래는 민감한 값과 큰 파일이 나올 수 있어 mappings 말고는 넣지 않는다 */
    private static final Map<String, List<String>> PATHS = new LinkedHashMap<>();
    static {
        PATHS.put("Spring", List.of("/v3/api-docs", "/v2/api-docs", "/swagger-ui/index.html", "/actuator", "/actuator/mappings"));
        PATHS.put("FastAPI", List.of("/openapi.json", "/docs", "/redoc"));
        PATHS.put("Django", List.of("/api/schema/", "/swagger/"));
        PATHS.put("Express", List.of("/api-docs", "/swagger", "/api"));
        PATHS.put("", List.of("/graphql"));
    }
    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete", "head", "options", "trace");

    /** 식별한 백엔드, 공통, 나머지 순서. 원래 주소와 /api 를 붙인 주소를 함께 본다 */
    static List<String> order(List<Tech> stack) {
        List<String> kinds = new ArrayList<>(PATHS.keySet()), names = stack.stream().filter(t -> t.kind.equals(TechStack.BACKEND)).map(t -> t.name).toList();
        java.util.function.Predicate<String> known = k -> !k.isEmpty() && names.stream().anyMatch(n -> n.contains(k));
        if (kinds.stream().anyMatch(known)) kinds.sort(Comparator.comparingInt(k -> known.test(k) ? 0 : k.isEmpty() ? 1 : 2));
        Set<String> out = new LinkedHashSet<>();
        for (String k : kinds) for (String p : PATHS.get(k)) { out.add(p); if (!p.startsWith("/api/") && !p.equals("/api")) out.add("/api" + p); }
        return new ArrayList<>(out);
    }

    /** /actuator 아래에서 부르지 않는 주소. 문서나 자바스크립트에 적혀 있어도 부르지 않는다 */
    static boolean forbidden(String path) { return has(FORBIDDEN, path); }
    private static final java.util.regex.Pattern FORBIDDEN = rx("/actuator/(?!mappings/?(?:[?#]|\\z))[^/?#]");

    /** /api 밖의 없는 주소. 화면을 지키는 로그인 검사가 /api 와 다를 수 있어 따로 본다 */
    static final String MISSING_PAGE = "/pullkeeper-not-found";

    /** root: 첫 화면, err: 없는 API 주소의 응답. 보내지 못했으면 코드가 0 */
    static void find(Cfg cfg, Fp f, Res root, Res err) {
        long end = System.currentTimeMillis() + TIME_LIMIT_MS; int sent = 0; Res page = null;
        for (String p : order(f.techStack)) {
            String url = U.of(p, cfg.target).href();
            if (!Guard.mayCall("GET", url, null)) continue;
            long left = end - System.currentTimeMillis();
            if (sent >= MAX_REQUESTS || left < 500) break;
            if (sent++ > 0) nap(100);
            Res r = send(HTTP, "GET", url, Map.of("Accept", "application/json, */*;q=0.5"), null, (int) Math.min(5000, left));
            boolean api = p.equals("/api") || p.startsWith("/api/");
            if (!api && page == null && (r.status() == 401 || r.status() == 403 || r.status() == 200 && !r.body().equals(root.body()))) { // 필요할 때 한 번만 부르고, 20번 안에 넣어 센다
                left = end - System.currentTimeMillis(); String miss = U.of(MISSING_PAGE, cfg.target).href(); page = new Res(0, Map.of(), "");
                if (sent < MAX_REQUESTS && left >= 500 && Guard.mayCall("GET", miss, null)) { sent++; nap(100); page = send(HTTP, "GET", miss, Map.of("Accept", "application/json, */*;q=0.5"), null, (int) Math.min(5000, left)); }
            }
            Res none = api ? err : page == null ? new Res(0, Map.of(), "") : page;
            ApiDoc d = new ApiDoc(); d.path = p; d.status = r.status(); d.result = judge(p, r, none.status()); f.apiDocs.add(d);
            if (d.result.equals(FOUND)) d.endpointCount = read(cfg, url, parse(r.body()), f.docPaths);
            // 문서가 아니어도 로그인 없이 열린 주소는 적는다. 첫 화면이나 없는 주소의 응답과 같으면 열린 것이 아니다
            boolean open = r.status() == 200 && !r.body().equals(root.body()) && !(r.status() == none.status() && r.body().equals(none.body()));
            if (open || !Set.of(NONE, UNKNOWN).contains(d.result)) f.wellKnown.add(Discover.seen(p, r));
        }
        log("[fingerprint] API 문서 주소 " + f.apiDocs.size() + "개 확인: " + f.apiDocs.stream().filter(d -> !d.result.equals(NONE)).map(d -> d.path + "=" + d.result).toList() + ", 문서 속 주소 " + f.docPaths.size() + "개");
    }

    static String judge(String path, Res r, int missing) {
        int s = r.status(); JsonNode j = r.ct().toLowerCase(Locale.ROOT).contains("json") ? parse(r.body()) : null;
        if (s == 404) return NONE;
        if (s == 401 || s == 403) return missing != 0 && s != missing ? RESTRICTED : UNKNOWN;
        if (s == 200 && j != null && (j.path("openapi").isTextual() || j.path("swagger").isTextual() || j.path("paths").isObject())) return FOUND;
        if (path.endsWith("/graphql") && j != null && j.path("errors").path(0).has("message")) return GRAPHQL;
        return s == 200 && r.ct().toLowerCase(Locale.ROOT).contains("html") ? NONE : UNKNOWN;
    }

    /** 문서 속 API 수를 돌려주고, 대상 웹 안의 주소만 paths 에 더한다 */
    static int read(Cfg cfg, String docUrl, JsonNode doc, Set<String> paths) {
        String server = doc.path("servers").path(0).path("url").asText(""), base = doc.path("basePath").asText("");
        boolean mine = true;
        if (!server.isEmpty() && !server.contains("{")) try { U u = U.of(server, docUrl); base = u.pathname; mine = inScope(u.href(), cfg.scope); } catch (RuntimeException e) { /* 읽을 수 없는 주소는 없는 것으로 본다 */ }
        base = base.replaceFirst("/+\\z", "");
        int n = 0, left = 0;
        for (var it = doc.path("paths").fields(); it.hasNext(); ) {
            var e = it.next(); String p = e.getKey();
            for (var m = e.getValue().fieldNames(); m.hasNext(); ) if (METHODS.contains(m.next())) n++;
            if (!mine || forbidden(base + p)) { left++; continue; }
            if (p.startsWith("/") && p.length() <= 200 && !p.matches("(?s).*[\\s?#].*") && paths.size() < MAX_PATHS) paths.add(base + p);
        }
        if (left > 0) log("[fingerprint] 문서 " + U.of(docUrl).pathname + " 의 주소 " + left + "개는 부르지 않음: " + (mine ? "/actuator 아래의 막은 주소" : "문서에 적힌 서버(" + cut(server, 80) + ")가 진단 범위 밖"));
        return n;
    }
}
