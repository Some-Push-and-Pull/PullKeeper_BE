package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.core.type.TypeReference;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.regex.Pattern;
import java.util.stream.*;
import static apimapper.Util.*;

/**
 * 파이프라인: 판별 → 후보 수집 → 권한별 브라우저 크롤(계정마다 스레드 하나) → 상태 변경 → 정규화 → 권한 재검증 → 삭제 → 리포트
 * 사용: java -jar apimapper.jar config.json [--only crawl|replay|destructive|report] [--roles staff,lead] [--no-destructive]
 */
public final class Main {
    static Cfg cfg; static String only; static List<String> roleFilter; static boolean noDestructive;
    static final TypeReference<List<Exchange>> XS = new TypeReference<>() {}; static final TypeReference<List<Summary>> CS = new TypeReference<>() {};
    static final Pattern PRIV = rx("rank|role|admin|level|grade|perm|authori|privilege|group");
    static final Pattern STD = rx("^(authorization|cookie|content-type|content-length|accept|accept-language|accept-encoding|user-agent|referer|origin|host|connection|cache-control|pragma|sec-|x-requested-with|x-xsrf-token|x-csrf-token|if-|priority|upgrade-insecure|dnt|traceparent|x-request-id|x-trace)");
    static Path f(String n) { return cfg.out.resolve(n); }

    public static void main(String[] args) {
        System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, java.nio.charset.StandardCharsets.UTF_8));
        try {
            List<String> a = List.of(args);
            String file = a.stream().filter(x -> x.endsWith(".json")).findFirst().orElse("config.json");
            only = opt(a, "--only"); String rf = opt(a, "--roles"); roleFilter = rf == null ? null : List.of(rf.split(",")); noDestructive = a.contains("--no-destructive");
            cfg = Cfg.load(Paths.get(file)); Guard.active = cfg; Throttle.begin(cfg); Files.createDirectories(cfg.out);
            Map<String, Object> meta = new LinkedHashMap<>(); meta.put("target", cfg.target); meta.put("profile", cfg.profile); meta.put("engineOnly", cfg.engineOnly); meta.put("only", only); meta.put("roleNames", cfg.roles.stream().map(r -> r.name).toList());
            Progress.init(cfg.out, meta);
            run();
            System.exit(0);
        } catch (Throwable e) { var w = new java.io.StringWriter(); e.printStackTrace(new java.io.PrintWriter(w)); System.err.println(Mask.text(w.toString())); System.exit(1); }
    }
    private static String opt(List<String> a, String n) { int i = a.indexOf(n); return i >= 0 && i + 1 < a.size() ? a.get(i + 1) : null; }

    static String preCrawlPrefix(Discovered d) {
        for (String u : d.baseURLs) if (u.startsWith("/")) return u.replaceFirst("/\\z", "");
        Map<String, Integer> c = new LinkedHashMap<>();
        for (PathCand p : d.candidates) { String[] s = p.path.split("/", -1); c.merge(s.length > 1 ? s[1] : "", 1, Integer::sum); }
        String top = null; for (var e : c.entrySet()) if (top == null || e.getValue() > c.get(top)) top = e.getKey();
        return "api".equals(top) ? "/api" : "";
    }

    /** 계정 스레드: 자기 브라우저를 띄우고 일을 마치면 닫는다. 화면 조작 안에서 이벤트 처리가 겹쳐 쌓일 수 있어 스택을 넉넉히 준다 */
    static CompletableFuture<Void> thread(String name, Runnable r) {
        CompletableFuture<Void> f = new CompletableFuture<>();
        Thread t = new Thread(null, () -> { try { r.run(); f.complete(null); } catch (Throwable e) { f.completeExceptionally(e); } }, name, 64L << 20);
        t.setDaemon(true); t.start();
        return f;
    }

    record Done(List<Exchange> sink, Summary sum) {}
    static List<Exchange> exchanges; static List<Summary> crawls;

    static void crawl(Discovered disc, Katana kat) {
        cfg.apiPrefix = preCrawlPrefix(disc);
        List<String> seeds = Normalize.routeSeeds(disc, kat, cfg, cfg.apiPrefix).stream().limit(150).toList();
        log("[crawl] 라우트 시드 " + seeds.size() + "개");
        exchanges = new ArrayList<>(readJson(f("03-exchanges.json"), XS, List.of()).stream().filter(x -> roleFilter != null && !roleFilter.contains(x.role)).toList());
        crawls = new ArrayList<>(readJson(f("03-crawls.json"), CS, List.of()).stream().filter(c -> roleFilter != null && !roleFilter.contains(c.role)).toList());
        oldForms = readJson(f("forms.json"), new TypeReference<List<FormLog>>() {}, List.of()).stream().filter(x -> roleFilter != null && !roleFilter.contains(x.role)).toList();
        Har.begin(cfg, r -> roleFilter == null || roleFilter.contains(r));
        cfg.store = ValueStore.from(exchanges); // 모든 권한이 공유하는 값 저장소
        cfg.paramRoutes = disc.candidates.stream().filter(c -> c.kind.equals("route") && c.path.matches(".*/:[A-Za-z].*")).map(c -> c.path).toList();
        log("[crawl] 파라미터 라우트 " + cfg.paramRoutes.size() + "개 (시나리오 깊이 " + cfg.crawl.scenarioDepth + ")");
        // 비로그인 먼저, 그다음 상위 권한부터
        List<Cfg.Role> order = new ArrayList<>(cfg.roles);
        if (cfg.crawl.crawlOrder.equals("high-first")) order.sort(Comparator.<Cfg.Role>comparingInt(r -> r.level == 0 ? 0 : 1).thenComparingInt(r -> -r.level));
        List<Cfg.Role> todo = order.stream().filter(r -> roleFilter == null || roleFilter.contains(r.name)).toList();
        Done[] done = new Done[todo.size()]; Object lock = new Object();
        AtomicReference<CompletableFuture<Void>> dispT = new AtomicReference<>(); Done[] disp = new Done[1];
        IntConsumerX one = i -> {
            List<Exchange> sink = new ArrayList<>(); Summary s;
            try (Session b = new Session(cfg)) { s = new Crawl(cfg, todo.get(i), sink).run(b.browser, seeds); }
            synchronized (lock) { // 권한 하나 끝날 때마다 저장. 순서는 끝난 순서가 아니라 원래 계정 순서
                done[i] = new Done(sink, s);
                List<Exchange> xs = new ArrayList<>(exchanges); List<Summary> cs = new ArrayList<>(crawls);
                for (Done d : done) if (d != null) { xs.addAll(d.sink); cs.add(d.sum); }
                writeJson(f("03-exchanges.json"), xs); writeJson(f("03-crawls.json"), cs); saveForms();
            }
        };
        Runnable startDisp = () -> { // 첫 로그인 계정이 끝나면 바로 시작해 남은 계정, 상태 변경 단계와 겹쳐 돈다
            synchronized (lock) {
                if (dispT.get() != null || !cfg.crawl.disposableAccount || checked() != null || roleFilter != null && !roleFilter.contains("disposable")) return;
                List<String> focus = focus(Arrays.stream(done).filter(Objects::nonNull).map(Done::sum).toList());
                log("[disposable] 시작 (먼저 들를 화면 " + focus.size() + "개)");
                dispT.set(thread("disposable", () -> { try (Session b = new Session(cfg)) { List<Exchange> sink = new ArrayList<>(); disp[0] = new Done(sink, new Disposable(cfg, b.browser, sink).run(seeds, focus)); } }));
            }
        };
        int at = 0;
        while (at < todo.size() && todo.get(at).username == null) { Progress.stage("crawl:" + todo.get(at).name); int i = at++; thread(todo.get(i).name, () -> one.accept(i)).join(); }
        if (at < todo.size()) Progress.stage("crawl:" + todo.subList(at, todo.size()).stream().map(r -> r.name).collect(Collectors.joining("+")));
        AtomicInteger next = new AtomicInteger(at);
        CompletableFuture.allOf(IntStream.range(0, Math.max(1, cfg.crawl.parallelRoles)).mapToObj(w -> thread("crawl-" + w, () -> { for (int i; (i = next.getAndIncrement()) < todo.size(); ) { one.accept(i); startDisp.run(); } })).toArray(CompletableFuture[]::new)).join();
        startDisp.run();
        for (Done d : done) { exchanges.addAll(d.sink); crawls.add(d.sum); }
        openRest(todo);

        if (!cfg.crawl.consumeKeywords.isEmpty() && !cfg.crawl.readOnly) { // 안전 모드에서는 크롤 중의 모의 실행이 이미 기록했다. 상태 변경 단계: 미뤄 둔 수락, 거절, 반려, 마감을 권한마다 실행 (재검증 전)
            Progress.stage("disposable");
            thread("consume", () -> { try (Session b = new Session(cfg)) {
                int rot = 0;
                for (Cfg.Role role : order) {
                    Summary c = crawls.stream().filter(x -> x.role.equals(role.name) && x.ok).findFirst().orElse(null);
                    if (c == null || c.deferred.stream().noneMatch(d -> d.kind.equals("consume"))) continue;
                    new Destructive(cfg, role, exchanges, true, null, null).run(b.browser, c, rot++);
                }
            } }).join();
            writeJson(f("03-exchanges.json"), exchanges);
        }
        if (dispT.get() != null) {
            dispT.get().join();
            exchanges.addAll(disp[0].sink); crawls.add(disp[0].sum);
            writeJson(f("03-exchanges.json"), exchanges); writeJson(f("03-crawls.json"), crawls);
        }
        Cfg.Role c = checked();
        if (c != null && !onlyOne(c)) { // 같은 역할에 다른 계정이 있으면 권한 확인 전에 실행한다
            c.spent = true;
            useChecked(c, disc, kat, exchanges);
            writeJson(f("03-exchanges.json"), exchanges);
        }
        saveForms();
    }
    static List<FormLog> oldForms = List.of();
    /** 역할과 화면마다 제출한 폼과 결과 (3.3.6). 다시 돌리지 않은 역할의 줄은 그대로 둔다 */
    static void saveForms() {
        List<FormLog> all = new ArrayList<>(oldForms); synchronized (Crawl.FORMS) { all.addAll(Crawl.FORMS); }
        List<String> order = cfg.roles.stream().map(r -> r.name).toList(); all.sort(Comparator.comparingInt(x -> { int i = order.indexOf(x.role); return i < 0 ? order.size() : i; }));
        writeJson(f("forms.json"), all);
    }
    /** 모든 역할이 찾은 화면을 모아, 역할마다 아직 열지 않은 화면만 연다 (3.7.4). 상태 변경과 삭제가 화면을 바꾸기 전에 한다 */
    static void openRest(List<Cfg.Role> todo) {
        List<Summary> known = crawls.stream().filter(c -> c.ok && cfg.roles.stream().anyMatch(r -> r.name.equals(c.role))).toList();
        known.stream().filter(c -> cfg.roles.stream().anyMatch(r -> r.name.equals(c.role) && (r.username == null || r.username.isEmpty()))).forEach(c -> ScreenAccess.asLogin(c, cfg));
        Map<Summary, Map<String, List<String>>> rest = new IdentityHashMap<>();
        known.forEach(c -> rest.put(c, ScreenAccess.rest(c, known)));
        List<List<Exchange>> sinks = todo.stream().map(r -> (List<Exchange>) new ArrayList<Exchange>()).toList(); AtomicInteger next = new AtomicInteger();
        CompletableFuture.allOf(IntStream.range(0, Math.max(1, cfg.crawl.parallelRoles)).mapToObj(w -> thread("open-" + w, () -> { for (int i; (i = next.getAndIncrement()) < todo.size(); ) {
            Cfg.Role r = todo.get(i); Summary c = known.stream().filter(x -> x.role.equals(r.name)).findFirst().orElse(null);
            if (c == null || rest.get(c).isEmpty()) continue;
            try (Session b = new Session(cfg)) { new Crawl(cfg, r, sinks.get(i)).openRest(b.browser, c, rest.get(c)); }
        } })).toArray(CompletableFuture[]::new)).join();
        sinks.forEach(exchanges::addAll);
        writeJson(f("03-exchanges.json"), exchanges); writeJson(f("03-crawls.json"), crawls);
        writeJson(f("status-404.json"), Stream.concat(readJson(f("status-404.json"), new TypeReference<List<Blank>>() {}, List.of()).stream().filter(b -> todo.stream().noneMatch(r -> r.name.equals(b.role))), known.stream().map(c -> c.blank).filter(b -> b != null && b.arrivedUrl != null)).toList());
        saveAccess();
    }
    static void saveAccess() {
        List<Access> rows = ScreenAccess.rows(cfg.roles.stream().map(r -> r.name).toList(), crawls, readJson(f("screen-access.json"), new TypeReference<List<Access>>() {}, List.of()));
        writeJson(f("screen-access.json"), rows);
        List<Edge> edges = Edges.rows(cfg, cfg.roles.stream().map(r -> r.name).toList(), crawls, rows, readJson(f("screen-edges.json"), new TypeReference<List<Edge>>() {}, List.of()));
        writeJson(f("screen-edges.json"), edges);
        log("[access] 역할별 화면 진입 " + rows.size() + "칸: " + rows.stream().collect(Collectors.groupingBy(a -> a.access, TreeMap::new, Collectors.counting())));
        log("[edges] 화면 이동 " + edges.size() + "개 (메뉴 " + edges.stream().filter(e -> e.viaGlobalMenu).count() + ", 리다이렉트 " + edges.stream().filter(e -> e.isRedirect).count() + ")");
    }
    /** API 로 세지 않는 것: 진입 판정을 하려고 연 화면의 요청(세면 권한 의심 표시가 사라진다), 열려다 막은 화면 이동 */
    static List<Exchange> used(List<Exchange> xs) { return xs.stream().filter(x -> !x.forced && !x.heldPage()).toList(); }
    /** 비밀번호 변경과 탈퇴가 있을 만한 화면 */
    static List<String> focus(List<Summary> known) {
        Pattern acct = rx("비밀번호|password|reset|초기화|탈퇴|withdraw|계정|account");
        List<String> focus = new ArrayList<>(known.stream().flatMap(c -> c.deferred.stream()).filter(d -> !d.inHeader && has(acct, d.text)).map(d -> d.url).distinct().limit(10).toList());
        String loginKey = cfg.login.url == null ? null : U.of(cfg.login.url, cfg.target).href();
        known.stream().flatMap(c -> c.pwPages.stream()).forEach(u -> { if (!u.equals(loginKey) && !focus.contains(u) && focus.size() < 16) focus.add(u); });
        return focus;
    }
    /** 일회용으로 체크한 계정 하나 (3.3.7). 같은 역할에 다른 계정이 남는 것을 먼저 고른다. 없으면 null */
    static Cfg.Role checked() {
        if (!cfg.crawl.disposableAccount || roleFilter != null) return null;
        List<Cfg.Role> l = cfg.roles.stream().filter(r -> r.username != null && cfg.crawl.disposableRoles.contains(r.name)).toList();
        return l.stream().filter(r -> !onlyOne(r)).findFirst().orElse(l.isEmpty() ? null : l.get(0));
    }
    static boolean onlyOne(Cfg.Role r) { return cfg.roles.stream().noneMatch(o -> o != r && o.username != null && o.level == r.level && !cfg.crawl.disposableRoles.contains(o.name)); }
    static void useChecked(Cfg.Role c, Discovered disc, Katana kat, List<Exchange> to) {
        List<String> seeds = Normalize.routeSeeds(disc, kat, cfg, cfg.apiPrefix).stream().limit(150).toList(), focus = focus(crawls);
        log("[disposable] 일회용으로 체크한 계정 사용: " + c.name);
        thread("disposable", () -> { try (Session b = new Session(cfg)) { new Disposable(cfg, b.browser, to).run(seeds, focus, c); } }).join();
    }
    interface IntConsumerX { void accept(int i); }

    static void run() throws Exception {
        long t0 = System.currentTimeMillis();
        Fp fp; DiscFile df;
        if (only == null || only.equals("crawl")) {
            Progress.stage("fingerprint");
            fp = Discover.fingerprint(cfg); if (!cfg.site(fp.appliedProfile)) fp.appliedProfile = null;
            Progress.stage("discover");
            df = new DiscFile();
            df.discovered = Discover.scanBundles(cfg, fp);
            if (cfg.discover.useKatana) df.katana = Discover.katana(cfg);
            writeJson(f("01-fingerprint.json"), fp); writeJson(f("02-discovered.json"), df);
            crawl(df.discovered, df.katana);
        } else {
            fp = M.readValue(f("01-fingerprint.json").toFile(), Fp.class); df = M.readValue(f("02-discovered.json").toFile(), DiscFile.class);
            exchanges = readJson(f("03-exchanges.json"), XS, List.of()); crawls = readJson(f("03-crawls.json"), CS, List.of()); oldForms = readJson(f("forms.json"), new TypeReference<List<FormLog>>() {}, List.of()); Har.begin(cfg, r -> false);
        }
        if ("crawl".equals(only)) { writeJson(f("throttle.json"), Throttle.rows()); Progress.done(Map.of("seconds", sec(t0))); return; }
        List<Cfg.Role> roles = new ArrayList<>(cfg.roles);
        if (crawls.stream().anyMatch(c -> c.role.equals("disposable") && c.ok) && roles.stream().noneMatch(r -> r.disposable)) {
            Cfg.Role d = new Cfg.Role(); d.name = "disposable"; d.disposable = true; d.level = roles.stream().filter(r -> r.username != null).mapToInt(r -> r.level).min().orElse(1); roles.add(d);
        }

        Progress.stage("normalize");
        List<Endpoint> all = Normalize.buildInventory(used(exchanges));
        Set<String> usedKeys = all.stream().map(e -> e.key).collect(Collectors.toSet());
        List<String> unused = exchanges.stream().filter(x -> x.forced).map(x -> endpointKey(x.method, x.url)).distinct().filter(k -> !usedKeys.contains(k)).toList();
        if (!unused.isEmpty()) log("[normalize] 진입 판정 중에만 나온 API " + unused.size() + "개는 inventory.json 에 넣지 않음: " + String.join(", ", unused.stream().limit(20).toList()));
        String prefix = Normalize.guessApiPrefix(all);
        List<Endpoint> noise = all.stream().filter(e -> isNoise(e, prefix)).toList();
        if (!noise.isEmpty()) log("[normalize] 가짜 화면에서 나온 잡음 엔드포인트 " + noise.size() + "개 제외: " + noise.stream().map(e -> e.key).collect(Collectors.joining(", ")));
        dropFakeScreens(noise, prefix);
        if (only == null) saveAccess();
        List<Endpoint> inv = all.stream().filter(e -> !isNoise(e, prefix)).toList();
        List<Candidate> cands = candidates(inv, df, prefix);
        log("[normalize] 엔드포인트 " + inv.size() + "개 (호출 " + exchanges.size() + "건), API 접두사=" + (prefix.isEmpty() ? "-" : prefix) + ", 미관찰 후보 " + cands.size() + "개");
        privHeaders(roles);

        ReplayResult rp = Files.exists(f("04-replay.json")) ? M.readValue(f("04-replay.json").toFile(), ReplayResult.class) : null;
        if (rp == null || !"report".equals(only) && !"destructive".equals(only)) {
            Progress.stage("replay");
            rp = new Replay(cfg, roles, Replay.freshAuth(cfg, roles)).run(inv, cands);
            writeJson(f("04-replay.json"), rp); writeJson(f("04-probe-exchanges.json"), rp.probeExchanges);
        }
        if (cfg.apiPrefix.isEmpty()) cfg.apiPrefix = prefix;
        List<Exchange> late = new ArrayList<>();
        if (cfg.crawl.destructivePhase && !noDestructive && !"report".equals(only)) {
            Progress.stage("destructive");
            thread("destructive", () -> destructive(roles, late)).join();
        }
        Cfg.Role last = checked();
        if (last != null && onlyOne(last) && !noDestructive && (only == null || only.equals("destructive"))) useChecked(last, df.discovered, df.katana, late); // 역할에 하나뿐인 계정은 권한 확인이 끝난 뒤에
        if (!late.isEmpty()) writeJson(f("05-destructive-exchanges.json"), late);
        if (!Crawl.FORMS.isEmpty()) saveForms();
        List<Exchange> extra = !late.isEmpty() ? late : readJson(f("05-destructive-exchanges.json"), XS, List.of());
        if (!extra.isEmpty()) {
            Set<String> before = Stream.concat(inv.stream().map(e -> e.key), rp.results.stream().map(r -> r.key)).collect(Collectors.toSet());
            List<Exchange> both = new ArrayList<>(used(exchanges)); both.addAll(used(extra));
            inv = Normalize.buildInventory(both).stream().filter(e -> !isNoise(e, prefix)).toList();
            for (Endpoint e : inv) {
                if (before.contains(e.key)) continue;
                Row r = new Row(); r.key = e.key; r.method = e.method; r.template = e.template; r.sampleUrl = e.samples.get(0).url; r.sampleRole = e.samples.get(0).role; r.destructive = true;
                for (var ro : roles) { Cell c = new Cell(); c.observed = e.byRole.containsKey(ro.name); c.result = "SKIPPED_UNSAFE"; r.roles.put(ro.name, c); }
                rp.results.add(r);
            }
            log("[destructive] 추가 호출 " + extra.size() + "건 → 엔드포인트 " + inv.size() + "개");
        }
        Set<String> keys = inv.stream().map(e -> e.key).collect(Collectors.toSet());
        rp.results.removeIf(r -> !keys.contains(r.key));
        // 주소를 짐작해 확인한 API 도 요청과 응답을 넣어 목록에 더한다. 화면이 부른 것이 아니므로 화면 연결은 비워 둔다
        List<Endpoint> found = Normalize.buildInventory(readJson(f("04-probe-exchanges.json"), XS, List.of())).stream().filter(e -> !keys.contains(e.key)).toList();
        found.forEach(e -> { e.probed = true; e.pages.clear(); });
        if (!found.isEmpty()) { inv = new ArrayList<>(inv); inv.addAll(found); inv.sort((a, b) -> { int c = lc(a.template, b.template); return c != 0 ? c : lc(a.method, b.method); }); }
        List<Exchange> kept = new ArrayList<>(exchanges); kept.addAll(extra); List<Row> replayed = rp.results;
        // 주인을 찾지 못해도 나머지 결과는 그대로 쓴다. 파일이 없으면 저장하는 쪽이 건너뛴다
        if (!ok(() -> { var owners = Owners.find(kept, replayed); writeJson(f("resource-owners.json"), owners); log("[owners] 데이터의 주인 확정 " + owners.stream().filter(o -> o.certainty.equals(Owners.CONFIRMED)).count() + "건, 추정 " + owners.stream().filter(o -> o.certainty.equals(Owners.ESTIMATED)).count() + "건"); })) log("[owners] 데이터의 주인을 찾지 못함");
        // 추정하지 못해도 실행은 성공으로 끝낸다 (3.9.4). 크롤을 하지 않은 실행은 한도를 몰라 만들지 않는다
        if (only == null) { List<Endpoint> listed = inv; List<ProbeRow> probes = rp.probes;
            if (!ok(() -> writeJson(f("missing-estimate.json"), Missing.find(crawls, used(exchanges), listed, cands, probes, readJson(f("forms.json"), new TypeReference<List<FormLog>>() {}, List.of()))))) log("[missing] 놓친 것을 추정하지 못함"); }
        Progress.stage("report");
        List<Issue> issues = Replay.findIssues(roles, inv, rp);
        Path report = Report.write(cfg, fp, df.discovered, df.katana, crawls, inv, rp, issues, roles, prefix);
        long hi = issues.stream().filter(i -> i.severity.equals("high")).count(), md = issues.stream().filter(i -> i.severity.equals("medium")).count();
        log("[done] " + sec(t0) + "s · 엔드포인트 " + inv.size() + " · 이상징후 high=" + hi + " medium=" + md);
        log("[done] 리포트: " + report);
        writeJson(f("throttle.json"), Throttle.rows());
        Progress.done(Map.of("seconds", sec(t0), "endpoints", inv.size(), "issues", Map.of("high", hi, "medium", md)));
    }
    private static long sec(long t0) { return Math.round((System.currentTimeMillis() - t0) / 1000.0); }

    /** API 주소를 화면처럼 연 가짜 화면은 캡처도 지운다 */
    static void dropFakeScreens(List<Endpoint> noise, String prefix) {
        int n = 0;
        for (Endpoint e : noise) for (Summary c : crawls) for (String p : List.copyOf(c.screens.keySet())) {
            if (!(prefix + p.split("\\?", 2)[0]).equals(e.template)) continue;
            String file = c.screens.remove(p); n++;
            if (!c.screens.containsValue(file)) ok(() -> { try { Files.deleteIfExists(f(file)); Files.deleteIfExists(f(Crawl.thumbOf(file))); } catch (java.io.IOException x) { throw new RuntimeException(x); } });
            c.notFound = new ArrayList<>(c.notFound); c.notFound.add(p);
        }
        if (n > 0) { log("[normalize] API 주소를 화면처럼 연 캡처 " + n + "장 삭제"); writeJson(f("03-crawls.json"), crawls); }
    }

    /** 가짜 화면 제거: JS 에서 뽑은 경로를 화면 주소로 열었을 때 SPA 가 경로 이름을 ID 로 착각해 부른 API */
    static boolean isNoise(Endpoint e, String prefix) {
        return e.byRole.values().stream().allMatch(r -> r.statuses.keySet().stream().mapToInt(Integer::parseInt).allMatch(s -> s >= 400 && s != 401 && s != 403))
                && e.pages.keySet().stream().map(p -> p.split("\\?", 2)[0]).anyMatch(p -> !p.equals("/") && (prefix + p).equals(e.template));
    }

    /** 숨은 API 후보: 번들과 katana 에서 본 경로 + 사전 단어. {id} 자리는 크롤에서 실제로 본 값으로 채운다 */
    static List<Candidate> candidates(List<Endpoint> inv, DiscFile df, String prefix) {
        List<Candidate> cs = Normalize.unobserved(inv, df.discovered, df.katana, prefix);
        ValueStore store = ValueStore.from(exchanges);
        List<String> routes = df.discovered.candidates.stream().filter(c -> c.kind.equals("route")).map(c -> c.path).toList();
        java.util.function.UnaryOperator<String> shape = s -> s.replaceAll(":[A-Za-z_]\\w*|\\{[^}]*\\}", "{}");
        Map<String, List<Exchange>> per = exchanges.stream().collect(Collectors.groupingBy(x -> x.role, LinkedHashMap::new, Collectors.toList()));
        Map<String, ValueStore> own = new LinkedHashMap<>(); per.forEach((r, xs) -> own.put(r, ValueStore.from(xs)));
        int filled = 0;
        for (Candidate c : cs) {
            String tail = !prefix.isEmpty() && c.template.startsWith(prefix) ? c.template.substring(prefix.length()) : c.template;
            routes.stream().filter(x -> shape.apply(x).equals(shape.apply(tail))).findFirst().ifPresent(r -> c.fillAs = prefix + r); // 모양이 같은 화면 라우트의 파라미터 이름을 빌린다
            String as = c.fillAs != null ? c.fillAs : c.template;
            List<String> us = ValueStore.fillRoute(as, store, 3).stream().filter(u -> !u.isEmpty() && !u.equals(c.template)).map(u -> U.of(u, cfg.target).href()).toList();
            if (!us.isEmpty()) { c.url = us.get(0); c.altUrls = us.subList(1, us.size()); filled++; }
            own.forEach((r, st) -> ValueStore.fillRoute(as, st, 1).stream().filter(u -> !u.isEmpty() && !u.equals(c.template)).findFirst().ifPresent(u -> c.roleUrls.put(r, U.of(u, cfg.target).href())));
        }
        log("[normalize] 후보 " + cs.size() + "개 중 " + filled + "개를 기억한 값으로 채움");
        if (cfg.discover.dictionaryProbe) {
            List<Candidate> dc = Normalize.dictionary(inv, prefix, cfg.probe, cs.stream().map(c -> c.template).collect(Collectors.toSet()), cfg.target);
            cs.addAll(dc);
            log("[normalize] 사전 기반 숨은 경로 후보 " + dc.size() + "개");
        }
        return cs;
    }

    /** 권한 정보를 실은 것으로 보이는 요청 헤더 찾기: 이름(rank, role 등)과, 등급이 다른 계정끼리 값이 다른지로 */
    static void privHeaders(List<Cfg.Role> roles) {
        Map<String, Integer> lv = new HashMap<>(); roles.forEach(r -> lv.put(r.name, r.level));
        Map<String, String> val = new LinkedHashMap<>(); Map<String, Integer> top = new HashMap<>();
        Map<String, Map<String, Set<String>>> per = new LinkedHashMap<>();
        for (Exchange x : exchanges) x.reqHeaders.forEach((k, v) -> {
            int l = lv.getOrDefault(x.role, 0);
            if (k.toLowerCase(Locale.ROOT).startsWith("x-") && has(PRIV, k) && (!top.containsKey(k) || l > top.get(k))) { top.put(k, l); val.put(k, v); }
            if (lv.containsKey(x.role) && !has(STD, k) && !k.startsWith(":") && v.length() <= 200) per.computeIfAbsent(k, z -> new LinkedHashMap<>()).computeIfAbsent(x.role, z -> new HashSet<>()).add(v);
        });
        per.forEach((k, m) -> {
            Map<Integer, String> byLv = new HashMap<>(); boolean okay = true; int n = 0;
            for (var e : m.entrySet()) if (e.getValue().size() == 1) { n++; String v = e.getValue().iterator().next(), old = byLv.putIfAbsent(lv.get(e.getKey()), v); if (old != null && !old.equals(v)) okay = false; }
            if (n < 2 || byLv.size() < 2 || !okay || new HashSet<>(byLv.values()).size() != byLv.size()) return;
            log("[replay] 계정별로 값이 갈리는 헤더(권한 정보 추정): " + k);
            val.putIfAbsent(k, byLv.get(Collections.max(byLv.keySet())));
        });
        cfg.privHeaders = val;
        if (!val.isEmpty()) log("[replay] 권한성 헤더: " + val);
    }

    /** 삭제 단계: 앞(높은 권한부터 하위 항목 삭제, 두 바퀴) → 뒤(낮은 권한부터 나머지) */
    static void destructive(List<Cfg.Role> roles, List<Exchange> extra) {
        Set<String> answered = exchanges.stream().filter(x -> !x.method.equals("GET") && x.status > 0 && x.status < 400).map(x -> Crawl.apiKey(x.method, x.url)).collect(Collectors.toSet());
        List<Cfg.Role> up = roles.stream().filter(r -> !r.disposable && !r.spent).sorted(Comparator.comparingInt(r -> r.level)).toList(), down = new ArrayList<>(up);
        Collections.reverse(down);
        java.util.function.Function<String, List<String>> dels = n -> crawls.stream().filter(c -> c.role.equals(n)).flatMap(c -> c.deferred.stream()).filter(d -> d.api != null).flatMap(d -> d.api.stream()).filter(k -> k.startsWith("DELETE ")).toList();
        try (Session b = new Session(cfg)) {
            for (int phase = 0; phase < 3; phase++) for (Cfg.Role role : phase < 2 ? down : up) {
                Summary c = crawls.stream().filter(x -> x.role.equals(role.name) && x.ok).findFirst().orElse(null);
                if (c == null) continue;
                List<String> mine = dels.apply(role.name);
                List<String> others = phase == 2 ? null : down.stream().filter(r -> r != role).flatMap(r -> dels.apply(r.name).stream()).filter(k -> !mine.contains(k)).toList();
                new Destructive(cfg, role, extra, false, answered, others).run(b.browser, c, 0);
            }
        }
    }
}
