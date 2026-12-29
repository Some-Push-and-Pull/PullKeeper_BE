package apimapper;

import com.microsoft.playwright.*;
import java.util.*;
import java.util.regex.Pattern;
import static apimapper.Util.*;

/** 권한별 로그인 자동화: 로그인 폼 자동 탐지 → 입력 → 성공 판정, 오가는 인증 헤더 수집 */
final class Auth {
    static final List<String> LOGIN_PATHS = List.of("/login", "/signin", "/sign-in", "/auth/login", "/user/login", "/account/login", "/member/login");
    static final Pattern LOGIN_TEXT = rx("로그인|log ?in|sign ?in");
    static final class Store { volatile String authorization; final Map<String, String> extraHeaders = Collections.synchronizedMap(new LinkedHashMap<>()); }
    record Result(boolean ok, Page page, boolean anonymous, String loginUrl, String reason) {}

    static boolean hasPassword(Page p) { return cnt(p.locator("input[type=password]:visible")) > 0; }
    private static void go(Page p, String url) { open(p, url); settle(p, 5000); }

    private static boolean findLogin(Page page, Cfg cfg) {
        if (cfg.login.url != null && !cfg.login.url.isEmpty()) { go(page, U.of(cfg.login.url, cfg.target).href()); return hasPassword(page); }
        go(page, cfg.target);
        if (hasPassword(page)) return true;
        for (String p : LOGIN_PATHS) { go(page, U.of(p, cfg.target).href()); if (hasPassword(page)) return true; }
        go(page, cfg.target);
        Locator link = page.locator("a, button").filter(new Locator.FilterOptions().setHasText(LOGIN_TEXT)).first();
        if (cnt(link) == 0) return false;
        ok(() -> link.click(new Locator.ClickOptions().setTimeout(3000)));
        settle(page, 5000);
        return hasPassword(page);
    }
    private static Locator userField(Page page) {
        for (String s : List.of("input[type=email]:visible", "input[autocomplete=username]:visible", "input[name*=email i]:visible", "input[name*=user i]:visible", "input[name*=id i]:visible", "input[name*=login i]:visible", "input[type=text]:visible")) {
            Locator l = page.locator(s).first();
            if (cnt(l) > 0) return l;
        }
        return null;
    }
    static void sniff(BrowserContext c, Store st, Cfg cfg) {
        Pattern p = rx("^x-(?!requested-with)|csrf|xsrf");
        c.onRequest(req -> {
            if (!Guard.apiScope(req.url(), cfg)) return; // 다른 사이트의 헤더가 인증 정보로 섞이지 않게
            Map<String, String> h = req.headers();
            if (h.get("authorization") != null) st.authorization = h.get("authorization");
            h.forEach((k, v) -> { if (has(p, k)) st.extraHeaders.put(k, v); });
        });
    }
    static String marker(Cfg cfg) { return cfg.login.successNotUrlContains == null || cfg.login.successNotUrlContains.isEmpty() ? "login" : cfg.login.successNotUrlContains; }

    /** 안전 모드에서도 로그인 요청은 보낸다. 그동안만 문을 연다 */
    static Result login(BrowserContext ctx, Cfg cfg, Cfg.Role role) {
        Guard.Who who = Guard.who(ctx); who.role = role;
        try { return signIn(ctx, cfg, role, who); } finally { who.login = false; }
    }
    private static Result signIn(BrowserContext ctx, Cfg cfg, Cfg.Role role, Guard.Who who) {
        Page page = ctx.newPage();
        if (role.username == null || role.username.isEmpty()) return new Result(true, page, true, null, null);
        if (!findLogin(page, cfg)) { log("[auth:" + role.name + "] 로그인 폼을 찾지 못함"); return new Result(false, page, false, null, "login form not found"); }
        String loginUrl = page.url();
        cfg.loginPages.add(new Cfg.LoginPage(loginUrl, Crawl.words(page)));
        Locator user = userField(page);
        if (user == null) return new Result(false, page, false, null, "username field not found");
        user.fill(role.username);
        Locator pw = page.locator("input[type=password]:visible").first();
        pw.fill(role.password);
        who.login = true;
        Locator submit = page.locator("button[type=submit]:visible, input[type=submit]:visible").first();
        // 안내 창이 버튼을 가리면 2초만 시도하고 Enter 로 넘어간다
        if (cnt(submit) == 0 || !ok(() -> submit.click(new Locator.ClickOptions().setTimeout(2000)))) pw.press("Enter");
        settle(page, 5000);
        sleep(page, 800);
        if (page.url().toLowerCase(Locale.ROOT).contains(marker(cfg)) && hasPassword(page)) {
            log("[auth:" + role.name + "] 로그인 실패 (여전히 " + page.url() + ")");
            return new Result(false, page, false, null, "still on login page");
        }
        log("[auth:" + role.name + "] 로그인 성공 → " + page.url());
        return new Result(true, page, false, loginUrl, null);
    }
    static boolean looksLoggedOut(Page page, Cfg cfg, String loginUrl) {
        return page.url().toLowerCase(Locale.ROOT).contains(marker(cfg)) || loginUrl != null && page.url().equals(loginUrl);
    }
}
