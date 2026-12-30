package apimapper;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/** 설정 파일(config.*.json)과 공통 사전(profiles/general.json), 대상 프로필을 합친 실행 설정 */
public class Cfg implements Cloneable {
    public static class Role { public String name, username, password; public int level; public boolean disposable;
        /** registered: 일회용으로 체크해 등록한 계정. spent: 이미 탈퇴에 써서 다시 부르기에 쓸 수 없는 계정 */
        transient boolean registered, spent;
    }
    public static class Login { public String url, successNotUrlContains; }
    public static class Limits { public Integer maxPages, maxActions; public Double maxMinutes; }
    public static class Crawl implements Cloneable {
        public int scenarioDepth = 2, maxPagesPerRole = 60, maxActionsPerRole = 600, revisitAfterWrite = 2, parallelRoles = 4, quietMs = 150,
                maxClicksPerPage = 80, maxSameTemplate = 3, maxSameKind = 2, maxRevisits = 40;
        public double maxMinutesPerRole = 12;
        public boolean destructivePhase, disposableAccount, screenshots = true, submitForms = true, headless = true, dryRunDanger = true, holdDeletes = true, allowPasswordForms;
        /** 안전 모드: 조회만 보내고 나머지는 막아 기록한다 */
        public boolean readOnly;
        /** 진단 제외 범위. 화면 이동뿐 아니라 모든 요청에 적용한다. 줄마다 경로나 URL 하나, 끝의 *는 그 아래 전부 */
        public List<String> excludedPaths = List.of();
        /** 일회용으로 체크한 계정의 역할 이름(roles[].name). 있으면 새로 가입하지 않는다 */
        public List<String> disposableRoles = List.of();
        public String crawlOrder = "high-first", dummyEmail;
        public List<String> denyUrlPatterns = List.of(), startUrls = List.of(), dummyEmails, denyKeywords = List.of(), hardDenyKeywords = List.of(), selfDestroyKeywords = List.of(), consumeKeywords = List.of();
        public Limits disposable = new Limits();
        public Crawl copy() { try { return (Crawl) clone(); } catch (CloneNotSupportedException e) { throw new RuntimeException(e); } }
    }
    public static class Discover { public boolean useKatana = true, jsBundles = true, probeWellKnown = true, dictionaryProbe = true; }
    public static class Replay { public List<String> methods = List.of("GET", "HEAD"); public boolean allowUnsafeMethods, tamperHeaders = true; /* tamperHeaders: 권한 헤더 값을 바꿔 보내 보기 */ public int delayMs = 50, concurrency = 6, simulate429; /* simulate429: 조회 요청 몇 번에 한 번 429 를 흉내 낼지. 0 이면 끔 (3.8.3) */ }
    public static class Probe { public List<String> childWords = List.of(), suffixWords = List.of(); public int maxProbes = 1500; }

    public String target, outDir, profile;
    public List<String> scope;
    public List<Role> roles = new ArrayList<>();
    public Login login = new Login();
    public Crawl crawl = new Crawl();
    public Discover discover = new Discover();
    public Replay replay = new Replay();
    public boolean engineOnly;

    // 실행 중 채우는 값
    transient JsonNode given = Util.M.createObjectNode(); // 설정 파일에 직접 적은 값
    transient Path out;
    transient List<Guard.Rule> excluded = List.of();
    transient Guard.Owned owned = new Guard.Owned(); // 도구가 만든 데이터. 여러 계정 스레드가 같이 쓴다
    transient Probe probe = new Probe();
    transient Pattern exemptRx, SUBMIT, CANCEL, EXIT, DENIED = Util.rx("(?!)");
    transient String apiPrefix = "";
    /** 로그인할 때 찾은 로그인 화면의 주소와 글. 비로그인의 화면 진입 판정에도 쓴다 */
    record LoginPage(String url, Map<String, Integer> words) {}
    transient List<LoginPage> loginPages = new java.util.concurrent.CopyOnWriteArrayList<>();
    transient ValueStore store;
    transient List<String> paramRoutes = List.of();
    transient Set<String> learnedDanger = ConcurrentHashMap.newKeySet(); // 여러 계정 스레드가 같이 쓴다
    transient AtomicInteger emailTurn = new AtomicInteger();
    transient Map<String, String> privHeaders = new LinkedHashMap<>();

    static Path root() {
        String r = System.getProperty("apimapper.root", System.getenv("APIMAPPER_ROOT"));
        return Paths.get(r == null ? "." : r).toAbsolutePath().normalize();
    }

    static Cfg load(Path file) throws Exception {
        Cfg c = Util.M.readValue(file.toFile(), Cfg.class); c.given = Util.M.readTree(file.toFile());
        if (c.login == null) c.login = new Login();
        if (c.scope == null) c.scope = List.of(U.of(c.target).hostname);
        c.excluded = Guard.rules(c.crawl.excludedPaths);
        c.roles.forEach(r -> Mask.add(r.password));
        if (c.crawl.readOnly) { c.crawl.destructivePhase = c.crawl.disposableAccount = c.replay.allowUnsafeMethods = false; c.replay.methods = List.of("GET", "HEAD"); }
        c.out = Paths.get(c.outDir == null ? "out" : c.outDir).toAbsolutePath().normalize();
        // 단어 목록 = 공통 사전 + 대상 프로필 + 설정 값
        JsonNode g = Util.M.readTree(root().resolve("profiles/general.json").toFile());
        c.engineOnly |= "1".equals(System.getenv("APIMAPPER_ENGINE_ONLY"));
        if (c.engineOnly) c.profile = null;
        Path pf = c.profile == null ? null : root().resolve("profiles/" + c.profile + ".json");
        JsonNode p = pf != null && Files.exists(pf) ? Util.M.readTree(pf.toFile()) : Util.M.createObjectNode();
        var x = c.crawl;
        x.denyKeywords = union(words(g, p, "denyKeywords"), x.denyKeywords);
        x.selfDestroyKeywords = union(words(g, p, "selfDestroyKeywords"), x.selfDestroyKeywords);
        x.consumeKeywords = union(words(g, p, "consumeKeywords"), x.consumeKeywords);
        x.hardDenyKeywords = union(union(words(g, p, "hardDenyKeywords"), x.hardDenyKeywords), words(g, p, "privilegeChangeKeywords")); // 다른 계정 권한을 바꾸는 버튼은 마지막 단계로
        c.SUBMIT = wordsRegex(words(g, p, "submitWords"));
        c.CANCEL = wordsRegex(words(g, p, "cancelWords"));
        c.EXIT = wordsRegex(words(g, p, "exitWords"));
        c.DENIED = wordsRegex(words(g, p, "deniedWords"));
        c.probe = Util.M.treeToValue(g.path("probe"), Probe.class);
        if (p.has("probe")) Util.M.readerForUpdating(c.probe).readValue(p.get("probe"));
        c.exemptRx = Util.rx(p.path("writeHoldExemptPath").asText(g.path("writeHoldExemptPath").asText("refresh|token|login")));
        if (x.dummyEmail == null) x.dummyEmail = c.roles.stream().map(r -> r.username).filter(u -> u != null && u.contains("@")).findFirst().orElse("test@example.com");
        if (x.dummyEmails == null) { // 재시도용 두 번째 이메일: 다른 권한 계정
            List<String> l = new ArrayList<>(List.of(x.dummyEmail));
            for (Role r : c.roles) if (r.username != null && r.username.contains("@") && !r.username.equals(x.dummyEmail)) l.add(r.username);
            x.dummyEmails = l;
        }
        Util.log("[dict] 공통 사전" + (c.profile != null ? " + 프로필 " + c.profile : " (엔진만)") + " · 위험 " + x.denyKeywords.size() + " · 탐침 단어 " + (c.probe.childWords.size() + c.probe.suffixWords.size()));
        return c;
    }
    /** 종류별 설정에서 바꿀 수 있는 값. 안전 모드 같은 값은 여기서 바뀌지 않는다 */
    private static final Map<String, List<String>> SITE = Map.of("crawl", List.of("maxPagesPerRole", "maxActionsPerRole", "maxMinutesPerRole", "maxClicksPerPage"), "discover", List.of("jsBundles", "useKatana"));
    /** 고른 종류의 수집 설정을 적용한다. 설정 파일에 직접 적은 값은 그대로 둔다. 읽지 못하면 엔진의 기본값으로 이어 가고 false */
    boolean site(String name) {
        Crawl c0 = crawl.copy(); boolean js = discover.jsBundles, kat = discover.useKatana;
        try { apply(name); return true; } catch (java.io.IOException e) {
            crawl = c0; discover.jsBundles = js; discover.useKatana = kat;
            Util.log("[profile] " + name + " 설정 파일을 읽지 못해 엔진의 기본값으로 진행: 화면 " + crawl.maxPagesPerRole + ", 동작 " + crawl.maxActionsPerRole + ", " + crawl.maxMinutesPerRole + "분 (" + Util.cut(String.valueOf(e.getMessage()).replaceAll("\\s+", " "), 200) + ")");
            return false;
        }
    }
    private void apply(String name) throws java.io.IOException {
        JsonNode s = Util.M.readTree(root().resolve("profiles/site-" + name + ".json").toFile());
        if (!s.isObject()) throw new java.io.IOException("설정 파일이 비어 있거나 형식이 다름");
        for (var e : SITE.entrySet()) {
            var o = Util.M.createObjectNode();
            for (String k : e.getValue()) if (s.path(e.getKey()).has(k) && !given.path(e.getKey()).has(k)) o.set(k, s.path(e.getKey()).get(k));
            Util.M.readerForUpdating(e.getKey().equals("crawl") ? crawl : discover).readValue(o);
        }
        Util.log("[profile] " + name + " 적용: 화면 " + crawl.maxPagesPerRole + ", 동작 " + crawl.maxActionsPerRole + ", " + crawl.maxMinutesPerRole + "분, 화면마다 클릭 " + crawl.maxClicksPerPage + ", JS 번들 " + discover.jsBundles + ", katana " + discover.useKatana);
    }
    Cfg copy() { try { Cfg c = (Cfg) clone(); c.crawl = crawl.copy(); return c; } catch (CloneNotSupportedException e) { throw new RuntimeException(e); } }

    private static List<String> words(JsonNode g, JsonNode p, String k) {
        List<String> o = new ArrayList<>();
        g.path(k).forEach(n -> o.add(n.asText())); p.path(k).forEach(n -> o.add(n.asText()));
        return o;
    }
    private static List<String> union(List<String> a, List<String> b) { Set<String> s = new LinkedHashSet<>(a); if (b != null) s.addAll(b); return new ArrayList<>(s); }

    /** 단어 목록 → 정규식 (영문은 단어 경계 확인, 한글은 포함 여부). 브라우저에도 넘기므로 자바와 JS 에서 뜻이 같은 문법만 쓴다 */
    static Pattern wordsRegex(List<String> words) {
        List<String> parts = new ArrayList<>();
        for (String w : words) {
            String e = w.replaceAll("[.*+?^${}()|\\[\\]\\\\]", "\\\\$0");
            parts.add(w.matches("[A-Za-z ]+") ? "(?<![A-Za-z0-9_])" + e + "(?![A-Za-z0-9_])" : e);
        }
        return Util.rx(parts.isEmpty() ? "(?!)" : String.join("|", parts));
    }
}
