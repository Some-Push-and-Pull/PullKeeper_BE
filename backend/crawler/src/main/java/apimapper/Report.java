package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Collectors;
import static apimapper.Util.*;

/** 결과물: report.html(사람용), matrix.csv, openapi.json, inventory.json, issues.json */
final class Report {
    static String esc(Object o) { return o == null ? "" : o.toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;"); }
    static final Map<String, String[]> CELL = Map.ofEntries(e("ALLOW", "허용", "allow"), e("DENY_401", "401", "deny"), e("DENY_403", "403", "deny"), e("DENY_BODY", "거부", "deny"), e("DENY_REDIRECT", "→로그인", "deny"),
            e("NOT_FOUND", "404", "na"), e("METHOD_NA", "405", "na"), e("ERROR", "오류", "err"), e("ERROR_5XX", "5xx", "err"), e("SKIPPED_UNSAFE", "미검증", "skip"), e("SKIPPED_HELD", "미검증(보류)", "skip"), e("REDIRECT", "3xx", "na"));
    private static Map.Entry<String, String[]> e(String k, String l, String c) { return Map.entry(k, new String[]{l, c}); }
    static String[] label(String r) { return r == null ? new String[]{"-", "na"} : CELL.getOrDefault(r, new String[]{r.replace("CLIENT_", ""), "na"}); }

    static ObjectNode openApi(Cfg cfg, List<Endpoint> inv) {
        ObjectNode root = M.createObjectNode(); root.put("openapi", "3.0.3");
        root.putObject("info").put("title", "Discovered API: " + cfg.target).put("version", "poc");
        root.putArray("servers").addObject().put("url", cfg.target);
        ObjectNode paths = root.putObject("paths");
        for (Endpoint e : inv) {
            ObjectNode op = paths.withObject("/" + e.template.replace("~", "~0").replace("/", "~1")).putObject(e.method.toLowerCase(Locale.ROOT));
            op.put("summary", e.pages.keySet().stream().limit(3).collect(Collectors.joining(", ")));
            var ps = op.putArray("parameters");
            Matcher m = Pattern.compile("\\{(\\w+)\\}").matcher(e.template);
            while (m.find()) ps.addObject().put("name", m.group(1)).put("in", "path").put("required", true).putObject("schema").put("type", "string");
            e.query.forEach(q -> ps.addObject().put("name", q).put("in", "query").putObject("schema").put("type", "string"));
            var ro = op.putArray("x-roles-observed"); e.byRole.keySet().forEach(ro::add);
            ObjectNode rs = op.putObject("responses"); e.byRole.values().forEach(r -> r.statuses.keySet().forEach(s -> rs.putObject(s).put("description", "")));
            if (!e.body.isEmpty()) {
                ObjectNode sc = op.putObject("requestBody").putObject("content").putObject("multipart".equals(e.bodyKind) ? "multipart/form-data" : "application/json").putObject("schema").put("type", "object");
                ObjectNode pr = sc.putObject("properties"); e.body.stream().filter(k -> !k.contains(".")).forEach(k -> pr.putObject(k).put("type", "string"));
            }
        }
        return root;
    }

    static Path write(Cfg cfg, Fp fp, Discovered disc, Katana kat, List<Summary> crawls, List<Endpoint> inv, ReplayResult rp, List<Issue> issues, List<Cfg.Role> roles, String prefix) throws Exception {
        Path out = cfg.out;
        for (Endpoint e : inv) for (Sample s : e.samples) { s.url = Mask.content(s.url); s.postData = Mask.content(s.postData); s.resBody = Mask.content(s.resBody); }
        writeJson(out.resolve("inventory.json"), inv); writeJson(out.resolve("openapi.json"), openApi(cfg, inv)); writeJson(out.resolve("issues.json"), issues);
        List<ObjectNode> stats = new ArrayList<>();
        for (Summary c : crawls) { ObjectNode o = M.valueToTree(c); o.put("pages", c.pagesVisited.size()).put("deferred", c.deferred.size()).put("screens", c.screens.size()); o.remove("pagesVisited"); stats.add(o); }
        writeJson(out.resolve("crawl-stats.json"), stats);
        List<String> rn = roles.stream().map(r -> r.name).toList();
        StringBuilder csv = new StringBuilder("\ufeffmethod,path"); rn.forEach(r -> csv.append(",").append(r).append("_seen,").append(r).append("_replay"));
        for (Row w : rp.results) { if (truthy(w.peer)) continue; csv.append("\n").append(w.method).append(",").append(w.template); for (String r : rn) { Cell c = w.roles.get(r); csv.append(",").append(c != null && truthy(c.observed) ? "Y" : "").append(",").append(c == null || c.result == null ? "" : c.result); } }
        Files.writeString(out.resolve("matrix.csv"), Mask.text(csv.toString()));

        Map<String, Endpoint> by = new HashMap<>(); inv.forEach(e -> by.put(e.key, e));
        long pages = inv.stream().flatMap(e -> e.pages.keySet().stream()).distinct().count();
        Set<String> common = inv.stream().filter(e -> e.pages.size() >= Math.max(5, pages * 0.5)).map(e -> e.key).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, String> shots = new HashMap<>(); crawls.forEach(c -> c.screens.forEach(shots::putIfAbsent));
        Map<String, List<String>> tree = new TreeMap<>();
        for (Endpoint e : inv) if (!common.contains(e.key)) e.pages.keySet().forEach(p -> tree.computeIfAbsent(p, k -> new ArrayList<>()).add(e.key));
        Set<String> flagged = issues.stream().filter(i -> !i.severity.equals("info")).map(i -> i.endpoint).collect(Collectors.toSet());
        String th = rn.stream().map(r -> "<th>" + esc(r) + "</th>").collect(Collectors.joining());

        StringBuilder mx = new StringBuilder();
        for (Row w : rp.results) {
            if (truthy(w.peer)) continue; // 같은 API 가 두 줄로 나오지 않게 한다
            Endpoint e = by.get(w.key); Sample s = e.samples.get(0);
            mx.append("<tr><td class=\"m ").append(w.method).append("\">").append(w.method).append("</td><td class=\"p\">").append(flagged.contains(w.key) ? "<span class=\"flag\">!</span>" : "")
                    .append("<details><summary>").append(esc(w.template)).append("</summary><div class=\"det\"><b>query</b> ").append(esc(dash(e.query))).append("<br><b>body(").append(esc(e.bodyKind == null ? "-" : e.bodyKind)).append(")</b> ").append(esc(dash(e.body)))
                    .append("<br><b>custom headers</b> ").append(esc(dash(e.headers))).append("<br><b>호출 화면</b> ").append(esc(String.join(" | ", e.pages.keySet()))).append("<br><b>응답 키</b> ").append(esc(e.responseKeys.stream().limit(25).collect(Collectors.joining(", "))))
                    .append("<br><b>샘플 (").append(esc(s.role)).append(")</b><pre>").append(esc(s.method + " " + s.url)).append("\n").append(esc(M.writerWithDefaultPrettyPrinter().writeValueAsString(s.reqHeaders))).append("\n\n").append(esc(s.postData)).append("\n\n→ ").append(s.status).append("\n").append(esc(cut(s.resBody, 1500))).append("</pre></div></details></td>");
            for (String r : rn) { Cell c = w.roles.getOrDefault(r, new Cell()); String[] l = label(c.result); boolean o = truthy(c.observed); mx.append("<td class=\"c ").append(l[1]).append(o ? " seen" : "").append("\" title=\"").append(esc(c.status)).append("\">").append(o ? "●" : "").append(" ").append(esc(l[0])).append("</td>"); }
            mx.append("</tr>\n");
        }
        String crawlRows = crawls.stream().map(c -> "<tr><td>" + esc(c.role) + "</td><td>" + (c.ok ? "ok" : "FAIL " + esc(c.reason)) + "</td><td>" + c.pagesVisited.size() + "</td><td>" + c.actions + "</td><td>" + c.apiCalls + "</td><td>" + c.seconds + "s</td></tr>").collect(Collectors.joining());
        String issueRows = issues.stream().map(i -> "<tr class=\"sev-" + i.severity + "\"><td>" + i.severity + "</td><td>" + esc(i.type) + "</td><td><code>" + esc(i.endpoint) + "</code></td><td>" + esc(i.role) + "</td><td>" + esc(i.detail) + "</td></tr>").collect(Collectors.joining());
        String pageRows = tree.entrySet().stream().map(t -> "<li><code>" + esc(t.getKey()) + "</code>" + (shots.containsKey(t.getKey()) ? " <a href=\"" + esc(shots.get(t.getKey())) + "\" target=\"_blank\">[스크린샷]</a>" : "") + "<ul>" + t.getValue().stream().map(k -> "<li><code>" + esc(k) + "</code></li>").collect(Collectors.joining()) + "</ul></li>").collect(Collectors.joining());
        String probeRows = rp.probes.stream().map(p -> "<tr><td class=\"p\">" + esc(p.template) + "</td><td>" + esc(p.source) + "</td>" + rn.stream().map(r -> { Cell c = p.roles.get(r); String[] l = label(c == null ? null : c.result); return "<td class=\"c " + l[1] + "\">" + esc(l[0]) + "</td>"; }).collect(Collectors.joining()) + "</tr>").collect(Collectors.joining());
        java.util.function.Function<String, Long> sev = v -> issues.stream().filter(i -> i.severity.equals(v)).count();

        String css;
        try (var in = Report.class.getResourceAsStream("/report.css")) { css = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); }
        String html = "<!DOCTYPE html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>API 수집·권한 매트릭스: " + esc(cfg.target) + "</title><style>" + css + "</style></head><body><h1>API 자동 수집 · 권한 매트릭스</h1><div class=\"muted\">" + esc(cfg.target) + " · " + iso() + " · Java 엔진</div>"
                + "<div class=\"kpi\"><div><b>" + inv.size() + "</b>관찰된 엔드포인트</div><div><b>" + tree.size() + "</b>화면(URL 템플릿)</div><div><b>" + rp.probes.stream().filter(p -> p.exists).count() + "</b>숨은 API 후보</div><div><b>" + sev.apply("high") + "</b>high</div><div><b>" + sev.apply("medium") + "</b>medium</div><div><b>" + sev.apply("info") + "</b>info</div></div>"
                + "<h2>1. 사이트 판별</h2><div>유형: <b>" + esc(fp.type) + "</b> · 서버: " + esc(fp.server == null ? "-" : fp.server) + " · API 접두사 추정: <code>" + esc(prefix.isEmpty() ? "-" : prefix) + "</code> · 전략: " + esc(fp.strategy) + "</div><ul>" + techRows(fp) + "</ul><div class=\"muted\">공개 경로: " + fp.wellKnown.stream().map(w -> esc(w.path) + "(" + w.status + ")").collect(Collectors.joining(", ")) + " · JS 번들 " + disc.bundles.size() + "개에서 경로 문자열 " + disc.candidates.size() + "개 · katana " + (kat.available ? kat.urls.size() + "개 URL" : "미설치") + "</div>"
                + "<h2>2. 권한별 크롤 결과</h2><table><tr><th>권한</th><th>로그인</th><th>방문 화면</th><th>클릭/입력</th><th>캡처 API 호출</th><th>시간</th></tr>" + crawlRows + "</table>"
                + "<h2>3. 권한 이상 징후 (" + issues.size() + ")</h2><table><tr><th>심각도</th><th>유형</th><th>엔드포인트</th><th>권한</th><th>근거</th></tr>" + issueRows + "</table>"
                + "<h2>4. 권한 매트릭스</h2><div class=\"muted\">● = 그 권한의 화면 크롤에서 실제 호출됨 · 칸 값 = 그 권한의 토큰으로 재호출한 결과 · 경로를 누르면 파라미터와 req/res 샘플</div><table><tr><th>메서드</th><th>경로</th>" + th + "</tr>" + mx + "</table>"
                + "<h2>5. 화면 → API 트리</h2><div class=\"muted\">공통 API (화면 절반 이상에서 호출): " + common.stream().map(k -> "<code>" + esc(k) + "</code>").collect(Collectors.joining(", ")) + "</div><ul>" + pageRows + "</ul>"
                + "<h2>6. 화면에서 호출되지 않은 후보</h2><table><tr><th>경로</th><th>출처</th>" + th + "</tr>" + probeRows + "</table></body></html>";
        Files.writeString(out.resolve("report.html"), Mask.text(html));
        return out.resolve("report.html");
    }
    private static String techRows(Fp fp) {
        Map<String, String> kinds = Map.of(TechStack.FRONTEND, "프론트엔드", TechStack.BACKEND, "백엔드", TechStack.WEB_SERVER, "웹 서버", TechStack.BUILD_TOOL, "빌드 도구");
        return fp.techStack.stream().map(t -> "<li>" + esc(kinds.getOrDefault(t.kind, t.kind)) + ": <b>" + esc(t.name) + "</b>" + (t.evidence.isEmpty() ? "" : " <span class=\"muted\">" + esc(String.join(" · ", t.evidence)) + "</span>") + "</li>").collect(Collectors.joining())
                + fp.versionLeaks.stream().map(l -> "<li>버전 노출(취약 후보): <code>" + esc(l.header + ": " + l.value) + "</code> <span class=\"muted\">" + esc(l.where) + "</span></li>").collect(Collectors.joining());
    }
    private static String dash(Collection<String> c) { return c.isEmpty() ? "-" : String.join(", ", c); }
}
