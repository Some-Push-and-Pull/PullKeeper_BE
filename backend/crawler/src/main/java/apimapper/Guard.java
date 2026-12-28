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

    /** 도구가 만든 데이터의 목록. 만드는 요청(POST)의 응답에 나온 번호만 넣고, 먼저 조회에 보였던 번호는 넣지 않는다 */
    static final class Owned {
        private static final Pattern VERB = rx("^(create|new|add|register|save|write|insert|upload|update|edit|delete|remove|destroy|purge|erase)\\z");
        private static final Pattern NOT_CREATE = rx("^(search|query|filter|list|find|log-?in|sign-?in|logout|refresh|check|verify|validate|preview|export|graphql)\\z");
        private final Set<String> made = new HashSet<>(), before = new HashSet<>();

        private static boolean idLike(String s) { return !templSegment(s).equals(s); }
        private static String norm(String s) { return s.toLowerCase(Locale.ROOT).replaceFirst("ies\\z", "y").replaceFirst("s\\z", "").replaceAll("[^a-z0-9가-힣]", ""); }
        private static List<String> segs(String url) {
            List<String> l = new ArrayList<>();
            for (String s : U.of(url).pathname.split("/")) if (!s.isEmpty()) l.add(or(() -> U.decodeComponent(s), s));
            return l;
        }
        /** 주소가 가리키는 대상 {종류, 번호}. /posts/5/comments/9 → comment, 9. 번호가 없으면 null */
        static String[] target(String url) {
            List<String> s = segs(url);
            for (int i = s.size() - 1; i > 0; i--) if (idLike(s.get(i))) {
                int c = i - 1; while (c > 0 && VERB.matcher(s.get(c)).find()) c--;
                return new String[]{norm(s.get(c)), s.get(i)};
            }
            return null;
        }
        private static String key(String kind, String id) { return kind + "|" + id; }
        synchronized boolean has(String url) { String[] t = target(url); return t != null && made.contains(key(t[0], t[1])); }

        synchronized void learn(String method, String url, int status, String body, String location) {
            if (status < 200 || status >= 400) return;
            List<String> s = segs(url); int e = s.size();
            while (e > 0 && VERB.matcher(s.get(e - 1)).find()) e--;
            if (method.equals("DELETE")) { String[] t = target(url); if (t != null) made.remove(key(t[0], t[1])); return; }
            if (e == 0) return;
            String last = s.get(e - 1);
            if (method.equals("GET")) {
                if (idLike(last)) { String[] t = target(url); if (t != null && !made.contains(key(t[0], t[1]))) before.add(key(t[0], t[1])); }
                else { JsonNode j = parse(body); if (j != null) seen(j, norm(last), 0); }
                return;
            }
            if (!method.equals("POST") || idLike(last) || NOT_CREATE.matcher(last).find()) return;
            String kind = norm(last);
            JsonNode j = parse(body);
            if (j != null) for (String w : List.of("", "data", "result", "item", kind)) {
                JsonNode n = w.isEmpty() ? j : j.path(w);
                for (JsonNode o : List.of(n, n.path(kind))) { // 부모를 돌려준 응답({id, comments: [...]})의 번호는 만든 것의 번호가 아니다
                    String id = holds(o, kind) ? null : ownId(o, kind); if (id != null && !s.contains(id)) add(kind, id);
                }
            }
            if (location != null && status != 200) or(() -> { String[] t = target(U.of(location, url).href()); if (t != null) add(t[0], t[1]); return null; }, null);
        }
        private void add(String kind, String id) { if (!before.contains(key(kind, id))) made.add(key(kind, id)); }
        private static boolean holds(JsonNode o, String kind) {
            for (var it = o.fields(); it.hasNext(); ) { var f = it.next(); if (f.getValue().isContainerNode() && norm(f.getKey()).equals(kind)) return true; }
            return false;
        }
        private static String ownId(JsonNode o, String kind) {
            if (!o.isObject()) return null;
            for (var it = o.fields(); it.hasNext(); ) {
                var f = it.next(); String k = f.getKey().toLowerCase(Locale.ROOT).replace("_", "");
                if (f.getValue().isValueNode() && !f.getValue().isNull() && (k.matches("id|uuid|no|seq") || k.equals(kind + "id") || k.equals(kind + "no"))) return f.getValue().asText();
            }
            return null;
        }
        private void seen(JsonNode n, String kind, int depth) {
            if (depth > 4 || !n.isContainerNode()) return;
            String id = ownId(n, kind);
            if (id != null && !made.contains(key(kind, id))) before.add(key(kind, id));
            n.forEach(c -> seen(c, kind, depth + 1));
        }
    }
}
