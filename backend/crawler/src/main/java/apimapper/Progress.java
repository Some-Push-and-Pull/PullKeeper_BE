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
        st.put("startedAt", Util.iso()); st.put("stage", "init"); st.put("stages", stages); st.put("roles", roles); st.put("outDir", out.toString()); st.put("done", false); st.put("engine", "java");
        st.putAll(meta);
        file = out.resolve("status.json"); Util.logFile = out.resolve("progress.log");
        flush(true);
    }
    static synchronized void stage(String name) { st.put("stage", name); stages.add(new LinkedHashMap<>(Map.of("name", name, "at", Util.iso()))); flush(true); }
    static synchronized void role(String name, Map<String, Object> d) { roles.computeIfAbsent(name, k -> new LinkedHashMap<>()).putAll(d); flush(false); }
    static synchronized void done(Map<String, Object> d) { st.putAll(d); st.put("done", true); st.put("stage", "done"); flush(true); }
    private static void flush(boolean force) {
        long now = System.currentTimeMillis();
        if (file == null || !force && now - last < 1000) return;
        last = now; st.put("updatedAt", Util.iso());
        try { Util.M.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), st); } catch (Exception e) { /* */ }
    }
}
