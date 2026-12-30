package apimapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.microsoft.playwright.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import static apimapper.Util.*;

/**
 * 보내도 되는 요청인지 한 곳에서 정한다. 브라우저와 다시 부르기, 탐침이 모두 여기를 지난다.
 * 막는 이유는 ERD 의 block_reason 과 같다: EXCLUDED(제외 범위), DANGEROUS(위험 동작), SAFE_MODE(안전 모드)
 */
final class Guard {
    static final String EXCLUDED = "EXCLUDED", DANGEROUS = "DANGEROUS", SAFE_MODE = "SAFE_MODE";
    enum Zone { IN, SIBLING, OUT }

    /** 브라우저 하나가 지금 무엇을 하는 중인지 */
    static final class Who {
        Cfg.Role role; boolean login, deletePhase, purge, selfDestroy; final Set<String> selfIds = Collections.synchronizedSet(new HashSet<>());
        /** 화면이 부른 조회 가운데 429, 503 으로 막힌 것. 화면을 다시 열면 비운다 */ final Set<String> limited = Collections.synchronizedSet(new HashSet<>());
        BiConsumer<Request, String> onBlocked; java.util.function.Consumer<String> onRedirect = u -> { };
    }
    private static final Map<BrowserContext, Who> WHO = Collections.synchronizedMap(new WeakHashMap<>());
    static Who who(BrowserContext c) { return WHO.computeIfAbsent(c, k -> new Who()); }
    /** 브라우저 없이 보내는 요청에 적용할 설정. Main 이 넣는다 */
    static volatile Cfg active;
    private static final Who NOBODY = new Who();
    static boolean mayCall(String method, String url, String body) { Cfg c = active; return c == null || zone(url, c) != Zone.OUT && why(c, NOBODY, method, url, body) == null; }

    // ---------- 범위 (3.8.4) ----------
    /** 여러 사람이 나눠 쓰는 주소. 뒤가 같아도 남의 웹일 수 있다 */
    private static final Pattern SHARED = rx("(^|\\.)(github\\.io|gitlab\\.io|vercel\\.app|netlify\\.app|herokuapp\\.com|pages\\.dev|workers\\.dev|web\\.app|firebaseapp\\.com|onrender\\.com|fly\\.dev|amazonaws\\.com|cloudfront\\.net|azurewebsites\\.net|cloudapp\\.net|run\\.app|appspot\\.com|ngrok\\.io|ngrok-free\\.app|trycloudflare\\.com)\\z");
    /** www.example.com → example.com, www.example.co.kr → example.co.kr. 알 수 없으면 null */
    static String site(String hostname) {
        if (hostname.matches("[0-9.]+") || hostname.startsWith("[") || has(SHARED, hostname)) return null;
        String[] p = hostname.split("\\.");
        if (p.length < 2) return null;
        int n = p.length > 2 && p[p.length - 1].length() == 2 && p[p.length - 2].matches("com?|net|org|gov?|edu|ac|or|ne|re|pe|mil|nom|kg|es|hs|ms|sc|seoul|busan") ? 3 : 2;
        return p.length < n ? null : String.join(".", Arrays.copyOfRange(p, p.length - n, p.length));
    }
    static Zone zone(String url, Cfg cfg) {
        if (inScope(url, cfg.scope)) return Zone.IN;
        try {
            String s = site(U.of(url).hostname);
            return s != null && cfg.scope.stream().anyMatch(x -> s.equals(site(hostOnly(x)))) ? Zone.SIBLING : Zone.OUT;
        } catch (RuntimeException e) { return Zone.OUT; }
    }
    /** 대상 웹, 또는 대상 웹의 화면이 부르는 같은 도메인의 API */
    static boolean apiScope(String url, Cfg cfg) { return zone(url, cfg) != Zone.OUT; }

    // ---------- 진단 제외 범위 (2.1.1) ----------
    record Rule(String host, String path, String query, boolean below) {}
    /** /admin/system/* = 그 아래 전부, /admin = 그 주소 하나, https://... = 그 호스트의 주소 */
    static List<Rule> rules(List<String> lines) {
        List<Rule> out = new ArrayList<>();
        for (String line : lines) {
            String s = line.strip(); boolean below = s.endsWith("*"); s = s.replaceFirst("\\*+\\z", "");
            if (s.isEmpty() && !below) continue;
            boolean full = isHttp(s.toLowerCase(Locale.ROOT));
            if (s.replaceFirst("(?i)^https?://", "").contains("*")) throw new IllegalArgumentException("제외 범위의 *는 맨 끝에만 쓸 수 있습니다: " + line);
            U u = full ? U.of(s) : U.of(s.startsWith("/") ? s : "/" + s, "http://x");
            String path = u.hash.matches("(?s)#!?/.*") ? u.hash.replaceFirst("^#!?", "") : u.pathname;
            out.add(new Rule(full ? u.host : null, plain(path), u.search, below));
        }
        return out;
    }
    /** 같은 주소를 다르게 적어 빠져나가지 않게 대소문자, %인코딩, 겹친 /, ;값 을 맞춘다 */
    private static String plain(String path) {
        String p = path;
        for (int i = 0; i < 2; i++) try { p = U.decodeComponent(p); } catch (RuntimeException e) { break; }
        return U.of(p.replace('?', '_').replace('#', '_').replaceAll(";[^/]*", "").replaceAll("/+", "/"), "http://x").pathname.toLowerCase(Locale.ROOT);
    }
    static boolean excluded(String url, Cfg cfg) {
        if (cfg.excluded.isEmpty() || !isHttp(url)) return false;
        U u = U.of(url);
        List<String> paths = new ArrayList<>(List.of(plain(u.pathname)));
        if (u.hash.matches("(?s)#!?/.*")) paths.add(plain(u.hash.replaceFirst("^#!?", "").split("\\?", 2)[0]));
        for (Rule r : cfg.excluded) {
            if (r.host != null && !r.host.equals(u.host)) continue;
            for (String p : paths) {
                String bare = r.path.replaceFirst("/\\z", "");
                boolean same = p.replaceFirst("/\\z", "").equals(bare);
                if (r.below ? same || p.startsWith(r.path) : same && (r.query.isEmpty() || r.query.equals(u.search))) return true;
            }
        }
        return false;
    }

    // ---------- 요청의 종류 ----------
    private static final String EDGE = "(?:\\z|[/_.-])", HEAD = "(?:^|[/_.-])";
    static final Pattern PAY = rx(HEAD + "(payments?|pay|checkout|purchases?|refunds?|billing|charges?)" + EDGE);
    static final Pattern DELETE = rx(HEAD + "(delete|remove|destroy|purge|erase)" + EDGE + "|/(delete|remove)(?=[A-Z])");
    static final Pattern LEAVE = rx(HEAD + "(logout|log-out|signout|sign-out|withdraw|withdrawal|unregister|deactivate)" + EDGE);
    static final Pattern PASSWORD = rx("password|passwd" + "|" + HEAD + "pwd" + EDGE);
    private static final Pattern LOGIN = rx("log-?in|sign-?in|sign_in|auth|session|token|oauth|sso");
    private static final Pattern REFRESH = rx("(auth|token|session|login|account|user)[^?]*(refresh|reissue|renew)|(refresh|reissue|renew)[-_]?(token|session)|/(refresh|reissue)/?\\z");

    private static boolean loginCall(Who w, String path, String body) {
        String id = w.role == null ? null : w.role.username;
        return w.login && !has(DELETE, path) && !has(LEAVE, path) && (has(LOGIN, path) || id != null && body != null && (body.contains(id) || body.contains(U.encodeComponent(id))));
    }
    private static boolean refreshCall(String method, String path, String body) {
        return method.matches("POST|PUT") && (has(REFRESH, path) || has(rx("token"), path) && body != null && body.matches("(?s).*grant_type\\W+refresh_token.*"));
    }

    /** 보내면 안 되는 이유. 보내도 되면 null */
    static String why(Cfg cfg, Who w, String method, String url, String body) {
        if (excluded(url, cfg)) return EXCLUDED;
        String path = or(() -> U.of(url).pathname, ""), m = method.toUpperCase(Locale.ROOT);
        boolean read = READ.contains(m), delete = m.equals("DELETE") || has(DELETE, path), leave = has(LEAVE, path);
        if (isAsset(url) && read) return null;
        if (read) return !delete && !leave || w.selfDestroy && mine(cfg, w, url) || w.deletePhase && !leave && cfg.owned.has(url) ? null : DANGEROUS;
        if (loginCall(w, path, body) || refreshCall(m, path, body)) return null;
        boolean pay = has(PAY, path), pw = has(PASSWORD, path);
        if (cfg.crawl.readOnly) return delete || leave || pay || pw ? DANGEROUS : SAFE_MODE;
        if (pay) return DANGEROUS;
        if (w.selfDestroy) return mine(cfg, w, url) ? null : DANGEROUS; // 일회용 계정으로도 남의 계정은 지우지 않는다
        if (delete || w.purge) return w.deletePhase && cfg.owned.has(url) ? null : DANGEROUS;
        boolean account = leave || pw;
        if (account && w.role != null && w.role.username != null && !w.role.disposable) return DANGEROUS; // 등록한 계정의 비밀번호와 상태는 그대로 둔다
        if (account && w.role != null && w.role.registered && !mine(cfg, w, url)) return DANGEROUS;
        return null;
    }
    /** 주소에 번호가 없거나(내 계정), 내 번호이거나, 도구가 만든 것 */
    private static boolean mine(Cfg cfg, Who w, String url) {
        String[] t = Owned.target(url);
        return t == null || w.selfIds.contains(t[1]) || cfg.owned.has(url);
    }

    private static final Pattern ME = rx("/(me|my|profile|whoami|log-?in|sign-?in|sign-?up|register|join)/?\\z");
    /** 내 정보나 로그인 응답에 나온 내 번호를 기억한다 */
    static void learnSelf(Who w, String url, int status, String body) {
        if (status >= 300 || !has(ME, U.of(url).pathname)) return;
        JsonNode j = parse(body);
        if (j == null) return;
        for (String k : List.of("", "data", "result")) for (String k2 : List.of("", "user", "member", "account")) {
            JsonNode n = k.isEmpty() ? j : j.path(k); if (!k2.isEmpty()) n = n.path(k2);
            for (String id : List.of("id", "_id", "uuid", "userId", "user_id", "memberId")) { JsonNode v = n.path(id); if (v.isValueNode() && !v.isNull() && !v.asText().isEmpty()) w.selfIds.add(v.asText()); }
        }
    }

    /**
     * 도구가 만든 데이터의 목록. 만드는 요청(POST)의 응답에 나온 번호와, 조회에서 도구가 넣은 제목이 보인 것만 넣는다.
     * 번호가 같아도 종류나 자리(문서 댓글과 게시판 댓글)가 다르면 다른 것으로 보고, 만들기 전에 이미 보였던 것은 넣지 않는다.
     * 계정마다 스레드가 달라 응답을 읽는 순서가 바뀔 수 있으므로 앞뒤는 브라우저가 적은 시각으로 가린다
     */
    static final class Owned {
        private static final Pattern VERB = rx("^(create|new|add|register|save|write|insert|upload|update|edit|delete|remove|destroy|purge|erase|bulk|batch|import)\\z");
        private static final Pattern MANY = rx("^(bulk|batch|import)\\z");
        private static final Pattern NOT_CREATE = rx("^(search|query|filter|list|find|log-?in|sign-?in|logout|refresh|check|verify|validate|preview|export|graphql)\\z");
        private static final Pattern WRAP = rx("^(data|results?|contents?|items?|list|rows|records|page|payload|response|body|embedded|_embedded)\\z");
        /** 사람 계정은 이름에 도구가 넣은 글자가 있어도 도구가 만든 것이 아닐 수 있다 (내 이름 바꾸기) */
        private static final Pattern PERSON = rx("(user|member|account|profile|employee|customer|person|people|admin|me)\\z");
        private static final Pattern TITLE = rx("^(name|title|subject|label|body|text|content|message)\\z");

        /** 본 자리 하나. segs: 주소에서 번호를 뺀 낱말들, parent: 바로 위 대상(document|1). segs 가 null 이면 자리를 모른다 */
        record Spot(String kind, Set<String> segs, String parent, long at) {
            boolean near(Spot o) {
                if (segs == null || o.segs == null) return true;
                if (parent != null && o.parent != null && kindOf(parent).equals(kindOf(o.parent)) && !parent.equals(o.parent)) return false;
                return segs.containsAll(o.segs) || o.segs.containsAll(segs);
            }
            boolean like(Spot o) { return kind.endsWith(o.kind) || o.kind.endsWith(kind); }
            private static String kindOf(String p) { return p.substring(0, p.indexOf('|')); }
        }
        private final Map<String, List<Spot>> made = new HashMap<>(), seen = new HashMap<>(), touched = new HashMap<>();

        private static boolean idLike(String s) { return !templSegment(s).equals(s); }
        private static String norm(String s) { return s.toLowerCase(Locale.ROOT).replaceFirst("ies\\z", "y").replaceFirst("s\\z", "").replaceAll("[^a-z0-9가-힣]", ""); }
        private static List<String> segs(String url) {
            List<String> l = new ArrayList<>();
            for (String s : U.of(url).pathname.split("/")) if (!s.isEmpty()) l.add(or(() -> U.decodeComponent(s), s));
            return l;
        }
        /** 주소가 가리키는 대상 {종류, 번호}. /posts/5/comments/9 → comment, 9. 번호가 없으면 null */
        static String[] target(String url) { var l = chain(url); return l.isEmpty() ? null : new String[]{l.get(l.size() - 1).getValue().kind, l.get(l.size() - 1).getKey()}; }
        /** 주소에 있는 대상을 위에서부터: /posts/5/comments/9 → (5, post), (9, comment) */
        static List<Map.Entry<String, Spot>> chain(String url) {
            List<Map.Entry<String, Spot>> out = new ArrayList<>(); List<String> s = segs(url);
            Set<String> words = new HashSet<>(); String parent = null;
            for (int i = 0; i < s.size(); i++) {
                if (i == 0 || !idLike(s.get(i))) { if (!VERB.matcher(s.get(i)).find()) words.add(norm(s.get(i))); continue; }
                int c = i - 1; while (c > 0 && (VERB.matcher(s.get(c)).find() || idLike(s.get(c)))) c--;
                String kind = norm(s.get(c));
                out.add(Map.entry(s.get(i), new Spot(kind, Set.copyOf(words), parent, 0)));
                parent = kind + "|" + s.get(i);
            }
            return out;
        }
        private static void put(Map<String, List<Spot>> m, String id, Spot s) {
            List<Spot> l = m.computeIfAbsent(id, k -> new ArrayList<>());
            for (int i = 0; i < l.size(); i++) { Spot o = l.get(i); if (o.kind.equals(s.kind) && Objects.equals(o.segs, s.segs) && Objects.equals(o.parent, s.parent)) { if (s.at < o.at) l.set(i, s); return; } }
            l.add(s);
        }
        private boolean mine(String id, Spot at) {
            for (Spot m : made.getOrDefault(id, List.of())) {
                if (!m.kind.equals(at.kind) || !m.near(at)) continue;
                if (seen.getOrDefault(id, List.of()).stream().anyMatch(s -> s.at < m.at && s.like(m) && s.near(m))) continue;
                if (touched.getOrDefault(id, List.of()).stream().anyMatch(s -> s.at < m.at && s.like(m))) continue;
                return true;
            }
            return false;
        }
        /** 그 시각보다 먼저 조회에 보인 번호인지. 도구가 넣은 제목이 붙은 것도 센다. 데이터의 주인(Owners)이 쓴다 */
        synchronized boolean knew(String id, Spot at) {
            return java.util.stream.Stream.of(seen, made).flatMap(m -> m.getOrDefault(id, List.of()).stream()).anyMatch(s -> s.at < at.at && s.like(at) && s.near(at));
        }
        /** 도구가 만든 것이거나, 도구가 만든 것의 아래에 있는 것 (만든 문서의 버전, 만든 조직의 구성원) */
        synchronized boolean has(String url) { return chain(url).stream().anyMatch(e -> mine(e.getKey(), e.getValue())); }
        /** 주소의 마지막 번호를 도구가 만든 같은 종류의 번호로 바꾼 주소들 */
        synchronized List<String> others(String url, int max) {
            var l = chain(url); if (l.isEmpty()) return List.of();
            var last = l.get(l.size() - 1);
            return made.keySet().stream().filter(id -> !id.equals(last.getKey()) && mine(id, last.getValue())).sorted(Comparator.comparing((String id) -> id.length()).thenComparing(Comparator.naturalOrder()).reversed()).limit(max)
                    .map(id -> { int i = url.lastIndexOf("/" + last.getKey()); return i < 0 ? url : url.substring(0, i + 1) + id + url.substring(i + 1 + last.getKey().length()); }).filter(u -> !u.equals(url)).toList();
        }

        /** start, end: 요청이 나간 시각과 응답이 끝난 시각 */
        synchronized void learn(String method, String url, int status, String body, String location, long start, long end) {
            if (status < 200 || status >= 400) return;
            var chain = chain(url);
            if (method.equals("DELETE")) {
                if (!chain.isEmpty()) { var t = chain.get(chain.size() - 1); made.getOrDefault(t.getKey(), new ArrayList<>()).removeIf(m -> m.kind.equals(t.getValue().kind) && m.near(t.getValue())); }
                return;
            }
            if (method.equals("GET")) {
                List<String> s = segs(url); int e = s.size();
                while (e > 0 && VERB.matcher(s.get(e - 1)).find()) e--;
                if (e == 0) return;
                boolean one = idLike(s.get(e - 1)) && !chain.isEmpty();
                Spot at = one ? chain.get(chain.size() - 1).getValue() : spot(s, e, chain);
                JsonNode j = parse(body);
                if (j != null) sight(j, at.kind, at.segs, at.parent, end, 0);
                if (one && (j == null || !made.containsKey(chain.get(chain.size() - 1).getKey()))) put(seen, chain.get(chain.size() - 1).getKey(), new Spot(at.kind, at.segs, at.parent, end));
                return;
            }
            for (var t : chain) put(touched, t.getKey(), new Spot(t.getValue().kind, t.getValue().segs, t.getValue().parent, start)); // 고치거나 아래에 무언가를 더한 것은 그 전부터 있던 것이다
            if (method.equals("POST")) created(url, body, status == 200 ? null : location, start).forEach(t -> put(made, t.getKey(), t.getValue()));
        }
        /** 성공한 POST 가 만든 것의 번호. 로그인, 검색처럼 만들지 않는 요청이면 비어 있다. 데이터의 주인(Owners)도 같은 규칙을 쓴다 */
        static List<Map.Entry<String, Spot>> created(String url, String body, String location, long at) {
            List<Map.Entry<String, Spot>> out = new ArrayList<>(), chain = chain(url);
            List<String> s = segs(url); int e = s.size(); boolean many = false;
            while (e > 0 && VERB.matcher(s.get(e - 1)).find()) many |= MANY.matcher(s.get(--e)).find();
            if (e == 0 || idLike(s.get(e - 1)) || NOT_CREATE.matcher(s.get(e - 1)).find()) return out;
            Spot c = spot(s, e, chain), here = new Spot(c.kind, c.segs, c.parent, at);
            JsonNode j = parse(body);
            if (j != null) for (String w : List.of("", "data", "result", "item", c.kind)) {
                JsonNode n = w.isEmpty() ? j : j.path(w);
                for (JsonNode o : List.of(n, n.path(c.kind))) // 부모를 돌려준 응답({id, comments: [...]})의 번호는 만든 것의 번호가 아니다
                    if (o.isObject() && !holds(o, c.kind)) for (String id : ids(o, c.kind)) if (!s.contains(id)) out.add(Map.entry(id, here));
                if (many) for (JsonNode l : n.isArray() ? List.of(n) : lists(n)) for (JsonNode o : l) if (o.isObject()) for (String id : ids(o, c.kind)) out.add(Map.entry(id, here)); // 한꺼번에 만들기
            }
            if (location != null) ok(() -> { var l = chain(U.of(location, url).href()); if (!l.isEmpty()) { var t = l.get(l.size() - 1); out.add(Map.entry(t.getKey(), new Spot(t.getValue().kind, t.getValue().segs, t.getValue().parent, at))); } });
            return out;
        }
        /** 번호로 끝나지 않는 주소(목록, 만들기)의 자리 */
        private static Spot spot(List<String> s, int e, List<Map.Entry<String, Spot>> chain) {
            Set<String> words = new HashSet<>();
            for (int i = 0; i < e; i++) if (i == 0 || !idLike(s.get(i))) { if (!VERB.matcher(s.get(i)).find()) words.add(norm(s.get(i))); }
            return new Spot(norm(s.get(e - 1)), Set.copyOf(words), chain.isEmpty() ? null : chain.get(chain.size() - 1).getValue().kind + "|" + chain.get(chain.size() - 1).getKey(), 0);
        }
        private static List<JsonNode> lists(JsonNode n) { List<JsonNode> l = new ArrayList<>(); if (n.isObject()) n.forEach(c -> { if (c.isArray()) l.add(c); }); return l; }
        private static boolean holds(JsonNode o, String kind) {
            for (var it = o.fields(); it.hasNext(); ) { var f = it.next(); if (f.getValue().isContainerNode() && norm(f.getKey()).equals(kind)) return true; }
            return false;
        }
        /** 자기 번호로 보이는 칸의 값: id, uuid, commentId. 종류가 orgunit 이면 unitId 도 */
        private static boolean own(String key, String kind) {
            String k = key.toLowerCase(Locale.ROOT).replace("_", "");
            if (k.matches("id|uuid|no|seq")) return true;
            String p = k.replaceFirst("(uuid|id|no)\\z", "");
            return !p.equals(k) && (p.equals(kind) || p.length() >= 3 && kind.endsWith(p));
        }
        private static List<String> ids(JsonNode o, String kind) {
            List<String> l = new ArrayList<>();
            for (var it = o.fields(); it.hasNext(); ) { var f = it.next(); if (value(f.getValue()) && own(f.getKey(), kind)) l.add(f.getValue().asText()); }
            return l;
        }
        private static boolean value(JsonNode v) { return v.isValueNode() && !v.isNull() && !v.isBoolean() && !v.asText().isEmpty(); }
        /** 조회 응답에 보인 것을 적는다. 도구가 넣은 제목이 보이면 만든 것으로, 아니면 원래 있던 것으로 */
        private void sight(JsonNode n, String kind, Set<String> segs, String parent, long at, int depth) {
            if (depth > 6 || !n.isContainerNode()) return;
            if (n.isArray()) { n.forEach(c -> sight(c, kind, segs, parent, at, depth + 1)); return; }
            List<String> ids = ids(n, kind); boolean marked = false, person = PERSON.matcher(kind).find();
            for (var it = n.fields(); it.hasNext(); ) {
                var f = it.next(); String k = f.getKey(); JsonNode v = f.getValue();
                if (!value(v)) continue;
                if (k.matches("(?i)email|user_?name|login_?id")) person = true;
                if (v.isTextual() && TITLE.matcher(k).find() && v.asText().startsWith("apimapper")) marked = true;
                if (!own(k, kind) && k.matches("(?i).{3,}(id|uuid)")) put(seen, v.asText(), new Spot(norm(k.replaceFirst("(?i)_?(uuid|id)\\z", "")), null, null, at)); // 다른 것의 번호가 보였으면 그것도 이때 이미 있었다
            }
            for (String id : ids) put(marked && !person ? made : seen, id, new Spot(kind, segs, parent, at));
            String up = ids.isEmpty() ? parent : kind + "|" + ids.get(0);
            for (var it = n.fields(); it.hasNext(); ) {
                var f = it.next(); if (!f.getValue().isContainerNode()) continue;
                if (WRAP.matcher(f.getKey()).find()) { sight(f.getValue(), kind, segs, parent, at, depth + 1); continue; }
                String k = norm(f.getKey()); Set<String> more = new HashSet<>(segs); more.add(k);
                sight(f.getValue(), k, more, up, at, depth + 1);
            }
        }
    }
}
