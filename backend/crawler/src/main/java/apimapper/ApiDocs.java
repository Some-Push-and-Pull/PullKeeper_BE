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

    /** missing: 없는 API 주소의 응답 코드. 보내지 못했으면 0 */
    static void find(Cfg cfg, Fp f, int missing) {
        long end = System.currentTimeMillis() + TIME_LIMIT_MS; int sent = 0;
        for (String p : order(f.techStack)) {
            String url = U.of(p, cfg.target).href();
            if (!Guard.mayCall("GET", url, null)) continue;
            long left = end - System.currentTimeMillis();
            if (sent >= MAX_REQUESTS || left < 500) break;
            if (sent++ > 0) nap(100);
            Res r = send(HTTP, "GET", url, Map.of("Accept", "application/json, */*;q=0.5"), null, (int) Math.min(5000, left));
            ApiDoc d = new ApiDoc(); d.path = p; d.status = r.status(); d.result = judge(p, r, missing); f.apiDocs.add(d);
            if (d.result.equals(FOUND)) d.endpointCount = read(cfg, url, parse(r.body()), f.docPaths);
            if (!Set.of(NONE, UNKNOWN).contains(d.result)) f.wellKnown.add(Discover.seen(p, r));
        }
        log("[fingerprint] API 문서 주소 " + sent + "개 확인: " + f.apiDocs.stream().filter(d -> !d.result.equals(NONE)).map(d -> d.path + "=" + d.result).toList() + ", 문서 속 주소 " + f.docPaths.size() + "개");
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
        int n = 0;
        for (var it = doc.path("paths").fields(); it.hasNext(); ) {
            var e = it.next(); String p = e.getKey();
            for (var m = e.getValue().fieldNames(); m.hasNext(); ) if (METHODS.contains(m.next())) n++;
            if (mine && p.startsWith("/") && p.length() <= 200 && !p.matches("(?s).*[\\s?#].*") && paths.size() < MAX_PATHS) paths.add(base + p);
        }
        return n;
    }
}
