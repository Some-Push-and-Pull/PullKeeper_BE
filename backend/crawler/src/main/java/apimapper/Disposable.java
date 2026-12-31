package apimapper;

import apimapper.Model.*;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.SelectOption;
import java.util.*;
import java.util.regex.Pattern;
import static apimapper.Util.*;

/** 일회용 계정: 회원가입 화면을 찾아 크롤 전용 계정을 만들고, 비밀번호 변경, 로그아웃, 탈퇴처럼 계정을 망가뜨리는 동작을 이 계정에서만 실행한다 */
final class Disposable {
    static final Pattern SIGNUP = rx("회원\\s?가입|가입하기|계정\\s?만들기|계정이 없|회원이 아니|sign ?up|register|create (an )?account|join|not (yet )?a (customer|member)|new (customer|user|here)|don.?t have an account");
    static final List<String> PATHS = List.of("/signup", "/sign-up", "/register", "/join", "/auth/signup", "/account/register");
    static final Pattern LEAVE = rx("탈퇴|withdraw|delete account|계정 삭제");

    final Cfg cfg; final Browser browser; final List<Exchange> sink; Cfg.Role acct; final Set<String> selfIds = new HashSet<>(); final Map<String, String> screens = new LinkedHashMap<>();
    Disposable(Cfg cfg, Browser browser, List<Exchange> sink) { this.cfg = cfg; this.browser = browser; this.sink = sink; }

    private Crawl session() { // 기록만 하는 가벼운 브라우저 세션
        Crawl c = new Crawl(cfg, acct, sink);
        c.context = Har.open(browser, cfg, acct);
        Guard.Who who = scopeGuard(c.context, cfg); who.role = acct; who.onBlocked = c::hold; who.onRedirect = c::holdRedirect; who.selfIds.addAll(selfIds); c.stamp();
        c.context.onRequestFinished(inTurn(c.context, req -> {
            try {
                String rt = req.resourceType();
                if (!Guard.apiScope(req.url(), cfg) || isAsset(req.url()) || !(rt.matches("xhr|fetch") || rt.equals("document") && !req.method().equals("GET"))) return;
                Response res = req.response();
                if (res == null) return;
                String body = Crawl.bodyText(res);
                c.learn(req, res, body); selfIds.addAll(who.selfIds);
                if (!req.method().equals("GET")) c.state.writes.add(new Write(req.method(), req.url(), res.status()));
                sink.add(c.exchange(req, res, body));
            } catch (RuntimeException e) { /* */ }
        }));
        return c;
    }
    private void go(Page p, String u) { open(p, u); settle(p, 5000); }
    private boolean findSignup(Page page) {
        List<String> starts = new ArrayList<>();
        if (cfg.login.url != null && !cfg.login.url.isEmpty()) starts.add(U.of(cfg.login.url, cfg.target).href());
        starts.add(U.of("/login", cfg.target).href()); starts.add(cfg.target);
        for (String s : starts) {
            go(page, s);
            Locator l = page.locator("a:visible, button:visible").filter(new Locator.FilterOptions().setHasText(SIGNUP)).first();
            if (cnt(l) == 0) continue;
            Crawl.clickEl(l, false, 3000); settle(page, 5000);
            if (Auth.hasPassword(page)) return true;
        }
        Pattern hash = Pattern.compile("#!?/");
        List<String> ps = new ArrayList<>();
        if (has(hash, cfg.login.url) || has(hash, page.url())) PATHS.forEach(p -> ps.add("/#" + p)); // 해시 라우팅 앱
        ps.addAll(PATHS);
        for (String p : ps) { go(page, U.of(p, cfg.target).href()); if (Auth.hasPassword(page) && !has(rx("login|signin"), page.url())) return true; }
        return false;
    }
    private static String at(Locator l, String n) { String s = l.getAttribute(n); return s == null ? "" : s; }
    private void fill(Page page, int variant) {
        Locator in = page.locator("input:visible, select:visible, textarea:visible");
        int n = Math.min(in.count(), 20); Set<String> radios = new HashSet<>();
        var ck = new Locator.CheckOptions().setTimeout(1000);
        for (int i = 0; i < n; i++) {
            Locator el = in.nth(i);
            try {
                String tag = (String) el.evaluate("(e) => e.tagName.toLowerCase()"), type = at(el, "type").toLowerCase(Locale.ROOT);
                if (type.isEmpty()) type = "text";
                String name = (at(el, "name") + " " + at(el, "id") + " " + at(el, "placeholder")).toLowerCase(Locale.ROOT);
                if (tag.equals("select")) { if (el.locator("option").count() > 1) el.selectOption(new SelectOption().setIndex(1)); continue; }
                if (type.equals("checkbox")) { el.check(ck); continue; }
                if (type.equals("radio")) { String g = at(el, "name"); if (radios.add(g.isEmpty() ? "r" : g)) el.check(ck); continue; } // 그룹마다 첫 선택지
                if (type.equals("password")) { el.fill(acct.password); continue; }
                if (type.equals("email") || name.contains("mail")) { el.fill(acct.username); continue; }
                if (type.equals("tel") || has(Pattern.compile("phone|tel|휴대"), name)) { el.fill("01012345678"); continue; }
                if (type.equals("file")) { el.setInputFiles(Crawl.sampleFile(at(el, "accept"), "apimapper-test")); continue; }
                if (has(Pattern.compile("key|code|초대|인증"), name) || Set.of("hidden", "submit", "button").contains(type)) continue; // 가입 키, 인증 코드는 비워 둔다
                el.fill(variant > 0 ? "apimapper 일회용" : "apimapper");
            } catch (RuntimeException e) { /* */ }
        }
        Crawl.fillCombos(page.locator("body"), page, variant);
    }
    private boolean create() {
        String stamp = Long.toString(System.currentTimeMillis(), 36), dom = cfg.crawl.dummyEmail.contains("@") ? cfg.crawl.dummyEmail.split("@")[1] : "example.com";
        acct = new Cfg.Role(); acct.name = "disposable"; acct.disposable = true;
        acct.level = cfg.roles.stream().filter(r -> r.username != null).mapToInt(r -> r.level).min().orElse(1);
        acct.username = "apimapper-" + stamp + "@" + dom; acct.password = "Am-" + stamp + "-Lab9!"; Mask.add(acct.password);
        Crawl c = session(); c.state.page = "signup"; c.state.action = "load";
        Page page = c.context.newPage(); boolean ok = false;
        if (findSignup(page)) {
            c.state.page = Crawl.pageKey(page.url());
            if (cfg.crawl.screenshots) {
                still(page, Crawl.READY_MS);
                Crawl.shot(page, cfg, screens, acct.name, "signup", "signup");
                if (!c.state.page.equals("/") && screens.containsKey("signup")) screens.put(c.state.page, screens.get("signup"));
            }
            for (int v = 0; v < 2 && !ok; v++) {
                fill(page, v);
                int mark = c.state.writes.size(); c.state.action = "submit:signup";
                Locator b = page.locator("button[type=submit]:visible, input[type=submit]:visible").first();
                if (cnt(b) > 0) ok(() -> b.click(Crawl.co(5000))); else ok(() -> page.locator("input[type=password]:visible").last().press("Enter"));
                settle(page, 5000); sleep(page, 800);
                ok = c.state.writes.subList(mark, c.state.writes.size()).stream().anyMatch(w -> w.status < 300) || canLogin();
            }
        }
        Har.close(c.context);
        log("[disposable] 회원가입 " + (ok ? "성공" : "실패") + ": " + acct.username);
        return ok;
    }

    /** 가입한 뒤 다른 화면으로 보내는 웹은 응답만으로 성공인지 알 수 없어, 새 계정으로 로그인해 본다 */
    private boolean canLogin() {
        Crawl c = session(); c.state.page = "signup"; c.state.action = "login";
        try { // 로그인 화면에 그대로 있으면 실패다. 로그인해도 주소가 같은 웹이 있어 비밀번호 칸이 하나인지도 본다 (둘 이상이면 비밀번호 변경 화면)
            Auth.Result r = Auth.login(c.context, cfg, acct); return r.ok() && !(place(r.page().url()).equals(place(r.loginUrl())) && cnt(r.page().locator("input[type=password]:visible")) == 1);
        } finally { Har.close(c.context); }
    }

    /** 물음표 뒤를 뗀 주소. 실패하면 /signin?error 처럼 붙이는 웹이 있다 */
    private static String place(String url) { return url.replaceFirst("\\?[^#]*", ""); }

    /** 일회용으로 체크한 계정으로 실행한다. 새로 가입하지 않는다 (3.3.7) */
    Summary run(List<String> seeds, List<String> focus, Cfg.Role checked) {
        acct = new Cfg.Role(); acct.name = checked.name; acct.level = checked.level; acct.username = checked.username; acct.password = checked.password; acct.disposable = acct.registered = true;
        Summary s = destroy(seeds, focus);
        Progress.put("disposable", Map.of("role", checked.name, "loggedIn", s.ok, "passwordChanged", !acct.password.equals(checked.password), "selfDestroyClicked", s.selfDestroyClicked == null ? 0 : s.selfDestroyClicked));
        if (!acct.password.equals(checked.password)) log("[disposable] " + checked.name + " 의 비밀번호가 바뀌었습니다. 탈퇴되지 않았다면 계정을 다시 등록해야 합니다");
        return s;
    }
    Summary run(List<String> seeds, List<String> focus) {
        if (!create()) { Summary s = new Summary(); s.role = "disposable"; s.reason = "signup failed"; return s; }
        return destroy(seeds, focus);
    }
    private Summary destroy(List<String> seeds, List<String> focus) {
        Cfg d = cfg.copy();
        d.crawl.hardDenyKeywords = cfg.crawl.selfDestroyKeywords; // 비밀번호 변경, 초기화는 허용하고 로그아웃, 탈퇴만 미룬다
        Pattern acctWords = rx("비밀번호|password|reset|초기화|탈퇴|withdraw|로그아웃|logout");
        d.crawl.denyKeywords = cfg.crawl.denyKeywords.stream().filter(k -> !has(acctWords, k)).toList();
        d.crawl.allowPasswordForms = true;
        d.crawl.startUrls = new ArrayList<>(cfg.crawl.startUrls); d.crawl.startUrls.addAll(focus);
        d.crawl.revisitAfterWrite = 0;
        var lim = cfg.crawl.disposable;
        d.crawl.maxPagesPerRole = lim.maxPages == null ? 30 : lim.maxPages; d.crawl.maxActionsPerRole = lim.maxActions == null ? 250 : lim.maxActions; d.crawl.maxMinutesPerRole = lim.maxMinutes == null ? 6 : lim.maxMinutes;
        Summary sum = new Crawl(d, acct, sink).run(browser, seeds);
        List<Deferred> self = new ArrayList<>(sum.deferred.stream().filter(x -> x.selfDestroy).toList());
        self.sort(Comparator.comparingInt(x -> has(LEAVE, x.text) ? 1 : 0)); // 로그아웃 먼저, 탈퇴는 맨 마지막
        int n = 0; Set<String> seen = new HashSet<>();
        for (Deferred x : self) {
            if (!seen.add(Crawl.classOf(x.sig))) continue;
            Crawl c = session(); c.state.page = x.page; c.state.action = "load";
            Auth.Result a = Auth.login(c.context, cfg, acct);
            if (!a.ok()) { Har.close(c.context); break; }
            Guard.who(c.context).selfDestroy = true;
            Page page = a.page(); page.onDialog(dl -> ok(dl::accept));
            c.state.writes.clear();
            go(page, x.url);
            Locator t = page.locator("button:visible, a:visible, [role=button]:visible, [role=menuitem]:visible, [role=tab]:visible").filter(new Locator.FilterOptions().setHasText(x.text)).first();
            if (cnt(t) > 0) {
                c.state.action = "self-destroy:" + x.text;
                ok(() -> t.click(Crawl.co(2500))); settle(page, 5000); sleep(page, 500);
                // 여러 단계 흐름: 탭 → 폼(현재 비밀번호 + 동의) → 확인 모달. 쓰기 요청이 나갈 때까지 최대 4단계
                for (int step = 0; step < 4 && c.state.writes.stream().allMatch(w -> w.url.contains("refresh")); step++) {
                    Locator dlg = Crawl.topDialog(page); boolean hasDlg = cnt(dlg) > 0;
                    Locator s = hasDlg ? dlg : page.locator("main, [role=main], body").first();
                    each(s.locator("input[type=password]:visible"), 9, l -> l.fill(acct.password));
                    each(s.locator("input[type=checkbox]:visible"), 99, Locator::check);
                    if (hasDlg) each(dlg.locator("input[type=text]:visible, textarea:visible"), 3, l -> l.fill(x.text)); // "탈퇴"를 입력하라는 확인칸
                    Locator b = s.locator("button:visible:enabled").filter(new Locator.FilterOptions().setHasText(rx("탈퇴|확인|네|예|로그아웃|withdraw|confirm|yes|logout|ok"))).last();
                    if (cnt(b) == 0) break;
                    ok(() -> b.click(Crawl.co(2000))); settle(page, 5000); sleep(page, 500);
                }
                n++;
            }
            Har.close(c.context);
        }
        log("[disposable] 자기 계정 파괴 동작 " + n + "개 실행 (계정 " + acct.username + ")");
        Map<String, String> sc = new LinkedHashMap<>(screens); sc.putAll(sum.screens); sum.screens = sc;
        sum.disposable = acct.username; sum.selfDestroyClicked = n;
        return sum;
    }
    private static void each(Locator l, int max, java.util.function.Consumer<Locator> f) { for (int i = 0; i < Math.min(cnt(l), max); i++) { int k = i; ok(() -> f.accept(l.nth(k))); } }
}
