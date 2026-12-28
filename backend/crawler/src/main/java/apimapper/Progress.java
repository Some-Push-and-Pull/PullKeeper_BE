package apimapper;

import java.nio.file.*;
import java.util.*;

/** 진행 상황 기록: status.json(현재 단계, 권한별 진행), progress.log(전체 로그). 기존 npm run watch 가 그대로 읽는다 */
final class Progress {
    private static final Map<String, Object> st = new LinkedHashMap<>();
    private static final List<Map<String, Object>> stages = new ArrayList<>();
    private static final Map<String, Map<String, Object>> roles = new LinkedHashMap<>();
    private static Path file; private static long last;

    static synchronized void init(Path out, Map<String, Object> meta) {
        st.put("startedAt", Util.iso()); st.put("stage", "init"); st.put("blockedHosts", List.of()); st.put("stages", stages); st.put("roles", roles); st.put("outDir", out.toString()); st.put("done", false); st.put("engine", "java");
        st.putAll(meta);
        file = out.resolve("status.json"); Util.logFile = out.resolve("progress.log");
        flush(true);
    }
    static synchronized void stage(String name) { st.put("stage", name); stages.add(new LinkedHashMap<>(Map.of("name", name, "at", Util.iso()))); saveBlocked(); flush(true); }
    static synchronized void role(String name, Map<String, Object> d) { roles.computeIfAbsent(name, k -> new LinkedHashMap<>()).putAll(d); flush(false); }
    private static final Map<String, Integer> hosts = new LinkedHashMap<>();
    private static final Map<String, Map<String, Object>> blocked = new LinkedHashMap<>();
    /** 범위 밖이라 막은 요청 (3.8.4). 호스트와 횟수는 status.json 에, 요청별 기록은 blocked-requests.json 에 남긴다 */
    static synchronized void blocked(String method, String url) {
        U u = Util.or(() -> U.of(url), null);
        if (u == null || u.host.isEmpty()) return;
        hosts.merge(u.host, 1, Integer::sum);
        st.put("blockedHosts", hosts.entrySet().stream().map(e -> Map.of("host", e.getKey(), "count", e.getValue())).toList());
        String k = method + " " + u.origin() + Util.templatePath(u.pathname);
        if (blocked.containsKey(k) || blocked.size() < 1000) blocked.computeIfAbsent(k, x -> new LinkedHashMap<>(Map.of("method", method, "url", Util.cut(url, 2000), "count", 0))).merge("count", 1, (a, b) -> (Integer) a + (Integer) b);
        flush(false);
    }
    private static void saveBlocked() { if (file != null && !blocked.isEmpty()) Util.writeJson(file.resolveSibling("blocked-requests.json"), blocked.values()); }
    static synchronized void put(String k, Object v) { st.put(k, v); flush(true); }
    static synchronized void done(Map<String, Object> d) { st.putAll(d); st.put("done", true); st.put("stage", "done"); saveBlocked(); flush(true); }
    private static void flush(boolean force) {
        long now = System.currentTimeMillis();
        if (file == null || !force && now - last < 1000) return;
        last = now; st.put("updatedAt", Util.iso());
        try { Util.OUT.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), st); } catch (Exception e) { /* */ }
    }
}
