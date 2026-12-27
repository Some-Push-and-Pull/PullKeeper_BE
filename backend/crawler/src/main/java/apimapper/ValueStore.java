package apimapper;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.regex.*;

/** 시나리오 깊이: 앞 작업의 요청 주소와 응답 JSON 에서 ID, 토큰을 기억했다가 뒤 작업에 재사용한다. 모든 계정 스레드가 공유한다 */
final class ValueStore {
    private static final Pattern ID_KEY = Util.rx("(^id\\z|id\\z|uuid\\z|token\\z|code\\z|no\\z|key\\z|slug\\z|hash\\z)");
    private final Map<String, List<String>> m = new HashMap<>();

    private static String norm(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }
    private static String singular(String s) { return s.replaceFirst("ies\\z", "y").replaceFirst("s\\z", ""); }

    synchronized void add(String name, String v) {
        if (v == null || v.isEmpty() || v.length() > 120 || v.matches("(?s).*\\s.*") || v.equals("null")) return;
        String k = norm(name);
        if (k.isEmpty()) return;
        List<String> a = m.computeIfAbsent(k, x -> new ArrayList<>());
        a.remove(v); a.add(0, v); // 최근 값이 앞
        if (a.size() > 8) a.remove(a.size() - 1);
    }
    synchronized List<String> get(String name) { return new ArrayList<>(m.getOrDefault(norm(name), List.of())); }

    void learnJson(String text) { JsonNode j = Util.parse(text); if (j != null) walk(j, null, 0); }
    private void walk(JsonNode o, String parent, int depth) {
        if (depth > 6 || !o.isContainerNode()) return;
        if (o.isArray()) { for (int i = 0; i < Math.min(20, o.size()); i++) walk(o.get(i), parent, depth + 1); return; }
        o.fields().forEachRemaining(e -> {
            String k = e.getKey(); JsonNode v = e.getValue();
            if (v.isContainerNode()) { walk(v, k, depth + 1); return; }
            if (!Util.has(ID_KEY, k) || !v.isTextual() && !v.isNumber()) return;
            add(k, v.asText());
            if (k.equalsIgnoreCase("id") && parent != null) add(singular(parent) + "id", v.asText()); // {document:{id:3}} → documentid
        });
    }
    /** /api/documents/3/versions/2 → documentid=3, versionid=2 */
    void learnPath(String path) {
        List<String> s = Arrays.stream(path.split("/")).filter(x -> !x.isEmpty()).toList();
        for (int i = 1; i < s.size(); i++) {
            String v = U.decodeComponent(s.get(i)), prev = s.get(i - 1);
            if (Util.templSegment(v).equals(v) || !Util.templSegment(prev).equals(prev)) continue;
            add(singular(prev) + "id", v); add("seg:" + prev, v);
        }
    }
    List<String> valuesFor(String param, String prev) {
        Set<String> out = new LinkedHashSet<>();
        boolean generic = param.toLowerCase(Locale.ROOT).matches("id|param|uuid|hash|key");
        if (!generic) out.addAll(get(param));
        if (prev != null && !prev.isEmpty()) { out.addAll(get("seg:" + prev)); out.addAll(get(singular(prev) + "id")); out.addAll(get(singular(prev) + param)); }
        else if (generic) out.addAll(get(param));
        return new ArrayList<>(out);
    }

    private static final Pattern PARAM = Pattern.compile(":([A-Za-z_][A-Za-z0-9_]*)|\\{([A-Za-z_][A-Za-z0-9_]*)\\}");
    /** '/share/:token' 같은 라우트 → 저장된 값으로 채운 실제 주소들 */
    static List<String> fillRoute(String route, ValueStore st, int max) {
        String[] segs = route.split("/", -1);
        List<List<String>> ch = new ArrayList<>();
        for (int i = 0; i < segs.length; i++) {
            Matcher x = PARAM.matcher(segs[i]);
            if (!x.matches()) { ch.add(List.of(segs[i])); continue; }
            String p = x.group(1) != null ? x.group(1) : x.group(2);
            List<String> v = st.valuesFor(p, i > 0 ? segs[i - 1] : null);
            if (p.toLowerCase(Locale.ROOT).matches(".*(token|hash|code|key).*")) v.sort((a, b) -> b.length() - a.length()); // 토큰은 긴 값이 진짜일 가능성이 높다
            if (v.isEmpty()) return new ArrayList<>();
            ch.add(v.stream().limit(max).map(U::encodeComponent).toList());
        }
        Set<String> out = new LinkedHashSet<>();
        for (int k = 0; k < max; k++) { final int kk = k; out.add(String.join("/", ch.stream().map(c -> c.get(Math.min(kk, c.size() - 1))).toList())); }
        return new ArrayList<>(out);
    }
    static ValueStore from(List<Model.Exchange> xs) {
        ValueStore s = new ValueStore();
        for (var x : xs) {
            try { s.learnPath(U.of(x.url).pathname); } catch (Exception e) { /* */ }
            if (x.status < 400 && x.resBody != null) s.learnJson(x.resBody);
        }
        return s;
    }
}
