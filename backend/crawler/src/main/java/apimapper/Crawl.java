package apimapper;

import apimapper.Model.*;
import com.google.gson.JsonObject;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import java.util.regex.*;
import java.util.stream.*;
import static apimapper.Util.*;

/**
 * 3단계: 권한 하나의 브라우저 크롤. 화면 방문, 클릭, 폼 입력으로 API 를 유발하고 요청과 응답을 기록한다.
 * 계정마다 스레드 하나, 브라우저 하나를 쓴다 (이 객체는 한 스레드 안에서만 쓴다).
 */
class Crawl {
    static final String CLICKABLE = "button, [role=button], [role=tab], [role=menuitem], [role=option], [role=switch], summary, [onclick], a[href=\"#\"], a:not([href]), li[tabindex], div[tabindex=\"0\"]";
    static final String ROWLIKE = "tr, li, [role=row], [role=listitem], article, [class*=card], [class*=item], [class*=row]";

    static final class State {
        String page, action = "load"; final List<Write> writes = new ArrayList<>();
        int retries, reqCount, pageWrites, held, heldDelete;
        boolean hold, holdDanger, dryRun, allowDanger, inDialog, sawDisabled, offButton, needReset, filesStaged;
        /** 제출한 뒤 화면이 넘어간 요청, 응답 없이 끊긴 요청 */ Request nav, lost;
        String pwCurrent = "", pwNext = ""; Runnable onPasswordChanged; final Set<String> pwPages = new LinkedHashSet<>();
    }

    final Cfg cfg; final Cfg.Role role; final List<Exchange> sink; final State state = new State();
    BrowserContext context; Page page;
    static final java.util.concurrent.atomic.AtomicInteger BLOCKED = new java.util.concurrent.atomic.AtomicInteger();
    /** 제출한 폼과 결과 (3.3.6). forms.json 으로 저장 */
    static final List<FormLog> FORMS = Collections.synchronizedList(new ArrayList<>());

    Crawl(Cfg cfg, Cfg.Role role, List<Exchange> sink) { this.cfg = cfg; this.role = role; this.sink = sink; }

    // ---------- 버튼 분류 ----------
    static boolean any(List<String> words, String t) { return words.stream().anyMatch(k -> t.contains(k.toLowerCase(Locale.ROOT))); }
    static String low(String t) { return t == null ? "" : t.toLowerCase(Locale.ROOT); }
    boolean denied(String t) { String l = low(t); return any(cfg.crawl.denyKeywords, l) || !l.isEmpty() && cfg.learnedDanger.contains(l); }
    boolean hardDenied(String t) { return any(cfg.crawl.hardDenyKeywords, low(t)); }
    boolean danger(String t) { return denied(t) || hardDenied(t); }
    boolean selfDestroy(String t) { return any(cfg.crawl.selfDestroyKeywords, low(t)); }
    /** 누르면 대상이 '소비'되는 상태 변경 버튼 (수락, 거절, 반려, 마감, 승인) */
    boolean consume(String t) { String l = low(t).trim(); return l.length() <= 20 && any(cfg.crawl.consumeKeywords, l); }
    /** 하위 메뉴를 여는 항목은 누르면 메뉴만 펼쳐지므로 문구에 위험 단어가 있어도 위험이 아니다 */
    boolean dangerItem(Item it) { return !it.popup && danger(it.text); }
    boolean deniedUrl(String u) { return Guard.excluded(u, cfg) || cfg.crawl.denyUrlPatterns.stream().anyMatch(u::contains); }

    /** 볼 때마다 바뀌는 시간 문구 (방금 → 2분 전) */
    static final Pattern AGO = rx("방금( ?전)?|(\\d+|몇) ?(초|분|시간|일|주|개월|달|년) ?전|just now|(\\d+|an?) (seconds?|secs?|minutes?|mins?|hours?|days?|weeks?|months?|years?) ago");
    static String classOf(String sig) {
        return AGO.matcher(sig.replaceFirst("#\\d+\\z", "")).replaceAll("⏱").replaceAll("\\s*\\(수정\\)", "").replaceAll("apimapper(-test| 테스트 항목 ?\\d*| 자동 입력 본문[^|]*)", "§").replaceAll("\\d+", "#");
    }
    static String kindOf(String sig, String ctx, boolean inHeader) { return classOf(sig) + (ctx != null && !ctx.isEmpty() && !inHeader ? "@" + classOf(ctx) : ""); }
    static String kindOf(Item it) { return kindOf(it.sig, it.ctx, it.inHeader); }
    static String apiKey(String method, String url) { return method + " " + templatePath(U.of(url).pathname); }

    static final Pattern HASH_ROUTE = Pattern.compile("^#!?/");
    static String pageKey(String url) {
        U u = U.of(url);
        List<String[]> ps = new ArrayList<>(u.params()); ps.sort((a, b) -> lc(a[0], b[0]));
        // ?tab=password 처럼 짧은 영문 단어 값은 다른 화면으로 본다
        String q = ps.stream().map(p -> p[1].matches("[A-Za-z_-]{2,16}") && !p[0].toLowerCase(Locale.ROOT).matches("q|query|keyword|search|sort|order") ? p[0] + "=" + p[1] : p[0]).collect(Collectors.joining("&"));
        String h = has(HASH_ROUTE, u.hash) ? "#" + templatePath(u.hash.replaceFirst("^#!?", "").split("\\?", 2)[0]) : "";
        return templatePath(u.pathname) + (q.isEmpty() ? "" : "?" + q) + h;
    }

    // ---------- 화면 읽기 ----------
    /** 화면을 새로 연다. 해시 라우팅 앱에서 # 뒤만 다르면 문서가 다시 로드되지 않으므로 새로고침까지 한다 */
    static Response openFresh(Page page, String url, int timeout) {
        boolean same = url.contains("#") && page.url().split("#", 2)[0].equals(url.split("#", 2)[0]);
        Response r = open(page, url, timeout);
        return same ? or(() -> page.reload(new Page.ReloadOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(timeout)), null) : r;
    }
    String domSig() { return or(() -> (String) page.evaluate(js("domSignature")), "x"); }
    int popupLayers() { return or(() -> ((Number) page.evaluate(js("popupLayers"))).intValue(), 0); }
    void expandDialog() { if (or(() -> ((Number) page.evaluate(js("expandDialog"))).intValue(), 0) > 0) settle(page, 800); }
    List<Item> marks() {
        return or(() -> {
            List<Item> out = new ArrayList<>();
            for (Object o : (List<?>) page.evaluate(js("markClickables"), CLICKABLE)) {
                Map<?, ?> m = (Map<?, ?>) o; Item i = new Item();
                i.sig = (String) m.get("sig"); i.text = (String) m.get("text"); i.ctx = (String) m.get("ctx"); i.type = (String) m.get("type"); i.tpl = (String) m.get("tpl");
                i.inHeader = truthy(m.get("inHeader")); i.hasInner = truthy(m.get("hasInner")); i.inForm = truthy(m.get("inForm")); i.popup = truthy(m.get("popup"));
                i.y = ((Number) m.get("y")).doubleValue(); i.tplN = ((Number) m.get("tplN")).intValue();
                out.add(i);
            }
            return out;
        }, new ArrayList<>());
    }
    Set<String> sigs() { return marks().stream().map(i -> i.sig).collect(Collectors.toCollection(LinkedHashSet::new)); }
    Locator el(String sig) { return page.locator(am(sig)).first(); }
    Locator topDialog() { return topDialog(page); }
    /** 맨 위 모달: aria-modal 을 먼저, 없을 때만 role=dialog. 겹치면 마지막 것 */
    static Locator topDialog(Page page) {
        Locator m = page.locator("[aria-modal=true]:visible, .modal:visible");
        return cnt(m) > 0 ? m.last() : page.locator("[role=dialog]:visible").last();
    }
    static Item find(List<Item> items, String sig) {
        for (Item i : items) if (i.sig.equals(sig)) return i;
        String c = classOf(sig);
        for (Item i : items) if (classOf(i.sig).equals(c)) return i;
        return null;
    }
    boolean isDialogOpen() { return cnt(topDialog()) > 0; }
    void press(String key) { ok(() -> page.keyboard().press(key)); }

    static Locator.ClickOptions co(double timeout) { return new Locator.ClickOptions().setTimeout(timeout); }
    /** 요소 클릭: 안에 다른 클릭 요소가 있으면 자기 자신이 맞는 점을 찾아 누르고, 겹친 배경이 막으면 닫고 한 번 더 누른다 */
    static boolean clickEl(Locator loc, boolean hasInner, double timeout) {
        double[] pt = hasInner ? new double[]{4, 4} : null;
        if (hasInner) {
            Map<?, ?> m = or(() -> (Map<?, ?>) loc.evaluate(js("ownPoint")), null);
            if (m != null) pt = new double[]{((Number) m.get("x")).doubleValue(), ((Number) m.get("y")).doubleValue()};
        }
        final double[] at = pt;
        java.util.function.DoubleFunction<Locator.ClickOptions> opt = t -> { var o = co(t); if (at != null) o.setPosition(at[0], at[1]); return o; };
        if (DEBUG) log("[debug]   pre-click " + or(() -> (String) loc.evaluate(js("hitDebug")), "eval-fail"));
        try { loc.click(opt.apply(timeout)); return true; } catch (RuntimeException e) {
            String msg = String.valueOf(e.getMessage());
            if (DEBUG) log("[debug]   click error: " + cut(msg.replaceAll("\\s+", " "), 200));
            if (!has(rx("intercepts pointer events|Timeout"), msg)) return false;
            Page page = loc.page();
            if (cnt(loc) == 0) return false;
            ok(() -> page.keyboard().press("Escape"));
            sleep(page, 350);
            if (!ok(() -> loc.click(opt.apply(800).setTrial(true)))) {
                Locator bd = page.locator("[class*=backdrop]:visible, [class*=Backdrop]:visible");
                for (int i = Math.min(cnt(bd), 3) - 1; i >= 0; i--) { int k = i; ok(() -> bd.nth(k).click(co(800).setPosition(2, 2).setForce(true))); }
                sleep(page, 350);
            }
            BLOCKED.incrementAndGet();
            return ok(() -> loc.click(opt.apply(1500)));
        }
    }
    boolean click(Item it, double timeout) { t0 += Throttle.hold(page.url(), page); return clickEl(el(it.sig), it.hasInner, timeout); }

    @SuppressWarnings("unchecked")
    List<String> links() {
        List<String> h = or(() -> (List<String>) page.evaluate(js("collectLinks")), List.of());
        return h.stream().filter(x -> x.startsWith("http") && inScope(x, cfg.scope) && !isAsset(x) && !deniedUrl(x)).toList();
    }
    /** 화면에 보이는 링크를 이동으로 적는다. 엔진은 링크를 누르지 않고 주소로 연다 (3.5.3) */
    private void noteLinks() {
        String at = page.url(); sum.linkScreens.add(ScreenAccess.of(at));
        for (Object o : or(() -> (List<?>) page.evaluate(js("screenLinks")), List.of())) {
            String to = String.valueOf(((Map<?, ?>) o).get("url"));
            if (to.startsWith("http") && inScope(to, cfg.scope) && !isAsset(to) && !deniedUrl(to)) sum.moves.add(Edges.move(at, to, String.valueOf(((Map<?, ?>) o).get("text")), true));
        }
    }
    /** 누르거나 제출해 화면이 바뀌었으면 이동으로 적는다 */
    private void moved(String from, String text) {
        String at = page.url();
        if (!at.equals(from) && isHttp(at) && inScope(at, cfg.scope) && !Guard.excluded(at, cfg)) sum.moves.add(Edges.move(from, at, text, false));
    }
    private String acted() { return state.action.replaceFirst("^[^:]*:?", ""); }
    static String formSig(Locator l) { return or(() -> (String) l.evaluate(js("formSig")), "x"); }

    /** 화면을 열자마자 떠 있는 안내 창은 뒤의 클릭을 막으므로 먼저 닫는다 */
    void dismissGreeting() {
        for (int i = 0; i < 3; i++) {
            Locator dlg = topDialog();
            if (cnt(dlg) == 0 || cnt(dlg.locator("input:visible, textarea:visible")) > 0) return;
            if (!or(() -> (Boolean) dlg.evaluate("(e) => e.getAttribute('aria-modal') === 'true' || !!document.querySelector('[class*=backdrop]')"), false)) return;
            Locator bs = dlg.locator("button:visible, [role=button]:visible"), hit = null;
            for (int k = 0; k < Math.min(cnt(bs), 6) && hit == null; k++) {
                Locator b = bs.nth(k);
                String t = or(() -> (String) b.evaluate("(e) => `${e.innerText || ''} ${e.getAttribute('aria-label') || ''}`"), "");
                if (has(cfg.CANCEL, t) || t.matches("(?i)\\s*[x×✕]\\s*")) hit = b;
            }
            final Locator h = hit;
            if (h != null) ok(() -> h.click(co(1500))); else press("Escape");
            sleep(page, 500);
        }
    }

    // ---------- 폼 채우기 ----------
    static final byte[] PNG = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj 2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj 3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
    static FilePayload sampleFile(String accept, String base) {
        String a = low(accept);
        if (has(Pattern.compile("image|\\.png|\\.jpe?g"), a)) return new FilePayload(base + ".png", "image/png", PNG);
        if (!a.isEmpty() && !has(Pattern.compile("\\.txt|text/plain|\\*"), a) && a.contains("pdf")) return new FilePayload(base + ".pdf", "application/pdf", PDF);
        // 내용을 매번 다르게 (같은 파일을 중복으로 거절하는 서버 대응)
        return new FilePayload(base + ".txt", "text/plain", ("apimapper poc test file " + System.currentTimeMillis() + " " + Long.toString(new Random().nextLong() >>> 12, 36) + "\n").getBytes(StandardCharsets.UTF_8));
    }
    /** variant: 0 = 기본값, 1 = 재시도용 값(더 길게, 칸마다 날짜와 시간을 늘려 시작 < 종료 검증 통과), 2 = 큰 수 */
    String dummy(String type, String tag, int variant, int idx) {
        boolean area = tag.equals("textarea");
        if (variant == 0) return switch (type) {
            case "email" -> cfg.crawl.dummyEmail; case "number" -> "1"; case "tel" -> "01000000000"; case "url" -> "https://example.com"; case "date" -> "2026-12-25";
            case "datetime-local" -> "2026-12-25T10:00"; case "time" -> "10:00"; case "month" -> "2026-12"; case "search" -> "test";
            default -> area ? "apimapper 자동 입력 본문" : "apimapper-test"; };
        String day = String.format("%02d", 15 + Math.min(idx, 10)), hour = String.format("%02d", 9 + Math.min(idx, 12));
        return switch (type) {
            case "email" -> cfg.crawl.dummyEmail; case "number" -> variant == 2 ? "100" : String.valueOf(3 + idx); case "tel" -> "010-1234-5678"; case "url" -> "https://example.com/apimapper";
            case "date" -> "2027-01-" + day; case "datetime-local" -> "2027-01-15T" + hour + ":00"; case "time" -> hour + ":00"; case "month" -> "2027-01"; case "search" -> "apimapper";
            default -> area ? "apimapper 자동 입력 본문입니다. 재시도 값으로 충분히 길게 작성합니다." + (variant == 2 ? " " + unique() : "") : variant == 2 ? unique() + idx : "apimapper 테스트 항목 " + (idx + 1); };
    }
    /** 전에 쓴 적 없는 값. 중복이라고 거절한 칸에 넣는다 */
    static String unique() { return "apimapper" + Long.toString(System.currentTimeMillis(), 36); }
    /** 입력칸이 스스로 밝힌 제약(min, max, maxlength)과 뜻(카드 번호, 자릿수 코드)에 맞춘다 */
    static String fit(Locator el, String type, String hint, String value) {
        Map<?, ?> c = or(() -> (Map<?, ?>) el.evaluate(js("fitValue")), Map.of());
        int ml = c.get("ml") instanceof Number n ? n.intValue() : -1;
        if (has(Pattern.compile("card ?(number|no)|카드 ?번호"), hint)) value = "4111111111111111"; // 결제사가 공개한 시험용 번호
        else if (ml >= 4 && ml <= 8 && has(Pattern.compile("digit|code|token|otp|pin|인증|코드|자리"), hint)) value = "12345678".substring(0, ml);
        if (type.equals("number")) {
            Double v = num(value), mn = num(c.get("min")), mx = num(c.get("max"));
            if (mn != null && v != null && v < mn) { value = (String) c.get("min"); v = mn; }
            if (mx != null && v != null && v > mx) value = (String) c.get("max");
        } else if (ml > 0 && value.length() > ml) value = value.substring(0, ml);
        return value;
    }
    private static Double num(Object o) { try { return o == null || o.toString().isBlank() ? null : Double.valueOf(o.toString().trim()); } catch (NumberFormatException e) { return null; } }

    /** 보이는 폼 + <form> 없이 만든 입력 묶음 */
    Locator forms() {
        ok(() -> page.evaluate(js("formLocator"), List.of(cfg.SUBMIT.pattern(), "i")));
        return page.locator("form:visible, [data-am-vform]:visible");
    }
    /** 태그나 역할로 알 수 없는 드롭다운: 이름이 select, dropdown 류이고, 누를 수 있고, 고르라는 말이나 펼침 표시가 있는 것 */
    private static final String DROPS = """
        (root) => { const vis = (e) => e.getClientRects().length > 0 && getComputedStyle(e).visibility !== 'hidden', out = [];
          for (const e of root.querySelectorAll('div, span, button')) {
            if (e.hasAttribute('data-am-dd')) { out.push(e); continue; }
            if (!vis(e) || e.closest('header, nav, aside, [role=listbox], [role=menu], [role=combobox], [data-am-dd]') || e.matches('[type=submit], [aria-haspopup=listbox]') || e.querySelector('input:not([type=hidden]), textarea, select, [role=combobox], [aria-haspopup=listbox]')) continue;
            const t = (e.innerText || '').trim(), up = [e, e.parentElement].filter((x) => x && root.contains(x)).map((x) => String(x.className?.baseVal ?? x.className ?? '')).join(' ');
            if (t.length > 40 || t.includes('\\n') || !/select|dropdown|combo|picker/i.test(up) || !(e.tagName === 'BUTTON' || e.tabIndex >= 0 || getComputedStyle(e).cursor === 'pointer')) continue;
            if (/선택|고르|골라|select|choose|pick/i.test(t) || e.hasAttribute('aria-expanded')) { e.setAttribute('data-am-dd', '1'); out.push(e); }
          }
          return out.length; }""";
    /** 누르기 전에 보이던 것을 기억해 두고, 누른 뒤 새로 나타난 선택지에 표시한다 */
    private static final String SEEN = "() => { window.__amSeen = new WeakSet([...document.querySelectorAll('body *')].filter((e) => e.getClientRects().length)); }";
    private static final String OPTIONS = """
        () => { document.querySelectorAll('[data-am-opt]').forEach((e) => e.removeAttribute('data-am-opt'));
          const fresh = (e) => e.getClientRects().length > 0 && getComputedStyle(e).visibility !== 'hidden' && !window.__amSeen?.has(e) && (e.innerText || '').trim() && e.getAttribute('aria-disabled') !== 'true' && !e.disabled;
          for (const q of ['[role=option]', 'li', '[class*=option i]', '[class*=item i]', '[role=menuitem], button, div, span']) {
            const l = [...document.querySelectorAll(q)].filter((e) => fresh(e) && !e.querySelector(q) && (q !== '[role=menuitem], button, div, span' || getComputedStyle(e).cursor === 'pointer') && !/^(-+|(항목을 |값을 )?선택(하세요|해 ?주세요)?\\.{0,3}|select( an option| one)?\\.{0,3})$/i.test(e.innerText.trim()));
            if (l.length) { l.forEach((e) => e.setAttribute('data-am-opt', '1')); return l.length; }
          }
          return 0; }""";
    /** 직접 만든 드롭다운: 눌러서 목록을 열고 선택지 하나를 고른다. 목록이 안 나오는 입력 겸용 칸에는 글자를 넣는다 */
    static int fillCombos(Locator scope, Page pg, int variant) {
        ok(() -> scope.first().evaluate(DROPS));
        Locator cs = scope.locator("[role=combobox]:visible:not(select, textarea), [aria-haspopup=listbox]:visible:not([role=combobox], select, textarea), [data-am-dd]:visible");
        int n = Math.min(cnt(cs), 6), used = 0;
        for (int i = 0; i < n; i++) {
            Locator cb = cs.nth(i);
            try {
                if ("true".equals(cb.getAttribute("aria-disabled")) || cb.isDisabled()) continue;
                boolean input = (Boolean) cb.evaluate("(e) => e.tagName === 'INPUT'");
                if (input && (has(EMAIL_HINT, or(() -> (String) cb.evaluate(js("hint")), "")) || variant == 0 && !cb.inputValue().isEmpty())) continue;
                used++;
                if (input) cb.fill("", fo(1500));
                pg.evaluate(SEEN); cb.click(co(1500)); sleep(pg, 400);
                Locator os = pg.locator("[role=listbox]:visible [role=option]:visible:not([aria-disabled=true])");
                if (cnt(os) == 0) { pg.evaluate(OPTIONS); os = pg.locator("[data-am-opt]:visible"); }
                int on = cnt(os);
                if (on > 0) os.nth(variant == 0 ? 0 : variant == 1 ? on - 1 : on / 2).click(co(1500));
                else if (input) cb.fill("apimapper-test", fo(1500));
                else ok(() -> pg.keyboard().press("Escape"));
                sleep(pg, 250);
            } catch (RuntimeException e) { ok(() -> pg.keyboard().press("Escape")); }
        }
        return used;
    }
    static Locator.FillOptions fo(double t) { return new Locator.FillOptions().setTimeout(t); }
    static final Pattern EMAIL_HINT = Pattern.compile("e-?mail|이메일|받는 ?사람|수신자|초대"), FIND_HINT = Pattern.compile("찾기|검색|search|filter|find"), EDIT_HINT = Pattern.compile("제목|title|이름|name|설명|desc|본문|내용|comment|댓글");

    int fillInputs(Locator scope, int variant) {
        Locator inputs = scope.locator("input:visible, textarea:visible, select:visible, [contenteditable=true]:visible");
        int n = Math.min(inputs.count(), 25), pwIdx = 0;
        Set<String> radios = new HashSet<>();
        // 선택지가 이미 보이는 모달의 '이름으로 찾기' 칸은 비워 둔다
        boolean choices = cnt(scope.locator("input[type=checkbox]:visible, [role=option]:visible, [role=checkbox]:visible")) > 0;
        var ck = new Locator.CheckOptions().setTimeout(1000);
        for (int i = 0; i < n; i++) {
            Locator el = inputs.nth(i);
            try {
                String tag = (String) el.evaluate("(e) => (e.isContentEditable && !/^(INPUT|TEXTAREA)$/.test(e.tagName) ? 'editable' : e.tagName.toLowerCase())");
                String t0 = el.getAttribute("type"), type = t0 == null || t0.isEmpty() ? "text" : t0.toLowerCase(Locale.ROOT);
                if (el.isDisabled() || el.getAttribute("readonly") != null) continue;
                if (tag.equals("select")) { int on = el.locator("option").count(); if (on > 1) el.selectOption(new SelectOption().setIndex(variant == 0 ? 1 : variant == 1 ? on - 1 : Math.max(1, on / 2))); continue; }
                if (Set.of("hidden", "submit", "button", "reset", "image", "file").contains(type)) continue;
                if (type.equals("checkbox")) { if (variant > 0 || el.getAttribute("required") != null) el.check(ck); continue; }
                if (type.equals("radio")) { // 그룹마다 한 번. 재시도에서는 지금 선택 안 된 값을 고른다
                    String g = el.getAttribute("name"); if (g == null || g.isEmpty()) g = "_r" + i;
                    if (radios.contains(g)) continue;
                    if (variant > 0) { if (!el.isChecked()) { el.check(ck); radios.add(g); } continue; }
                    if (el.getAttribute("required") != null) { el.check(ck); radios.add(g); }
                    continue;
                }
                if (type.equals("password")) { el.fill(pwIdx++ == 0 ? state.pwCurrent : state.pwNext, fo(1500)); continue; } // 일회용 계정만: 첫 칸 = 현재, 나머지 = 새 비밀번호
                if (tag.equals("editable")) { int k = i; ok(() -> el.fill(dummy("text", "textarea", variant, k), fo(1500))); continue; }
                String hint = or(() -> (String) el.evaluate(js("hint")), "");
                if (type.equals("email") || has(EMAIL_HINT, hint)) { // 이메일 칩 입력: Enter 로 추가. 제출할 때마다 다른 계정 이메일을 돌려 쓴다
                    List<String> em = cfg.crawl.dummyEmails;
                    String v = variant == 0 ? em.get(Math.floorMod(cfg.emailTurn.getAndIncrement(), em.size())) : em.get(Math.min(variant, em.size() - 1));
                    if (variant == 0 && !el.inputValue().isEmpty()) continue;
                    el.fill(v, fo(1500)); ok(() -> el.press("Enter")); sleep(page, 1200);
                    continue;
                }
                if ("combobox".equals(el.getAttribute("role")) && !tag.equals("textarea")) continue; // 목록에서 고르는 칸은 fillCombos 가 채운다. 여러 줄 칸은 @멘션 목록이 달린 글 칸이라 글자를 넣는다
                if (choices && (type.equals("search") || has(FIND_HINT, hint))) continue;
                String cur = el.inputValue();
                if (variant == 0 && !cur.isEmpty()) { // 수정 폼은 그대로 두면 '변경 없음'이 되므로 뒤에 표시를 붙여 실제로 바꾼다
                    if ((tag.equals("textarea") || has(EDIT_HINT, hint)) && cur.length() < 300 && !cur.endsWith(" (수정)")) el.fill(cur + " (수정)", fo(1500));
                    continue;
                }
                el.fill(fit(el, type, hint, dummy(type, tag, variant, i)), fo(1500));
            } catch (RuntimeException e) { /* 입력 불가 요소는 넘어간다 */ }
        }
        return n + fillCombos(scope, page, variant);
    }
    /** 오류가 가리킨 칸(data-am-err)만 메시지에 맞는 값으로 바꾼다 */
    private void fixInputs(Locator scope) {
        Locator bad = scope.locator("[data-am-err]"); int n = Math.min(cnt(bad), 25); boolean drop = false; Set<String> radios = new HashSet<>();
        var ck = new Locator.CheckOptions().setTimeout(1000);
        for (int i = 0; i < n; i++) {
            Locator el = bad.nth(i); int k = i;
            try {
                String tag = (String) el.evaluate("(e) => (e.isContentEditable && !/^(INPUT|TEXTAREA)$/.test(e.tagName) ? 'editable' : e.tagName.toLowerCase())"), msg = el.getAttribute("data-am-err");
                if (tag.equals("select")) { int on = el.locator("option").count(); if (on > 1) el.selectOption(new SelectOption().setIndex(on - 1)); continue; }
                if (tag.equals("editable")) { el.fill(dummy("text", "textarea", 1, k), fo(1500)); continue; }
                if ("combobox".equals(el.getAttribute("role")) && !tag.equals("textarea") || !tag.matches("input|textarea")) { drop = true; continue; }
                String t0 = el.getAttribute("type"), type = t0 == null || t0.isEmpty() ? "text" : t0.toLowerCase(Locale.ROOT);
                if (type.matches("file|password") || el.isDisabled() || el.getAttribute("readonly") != null) continue;
                if (type.equals("checkbox")) { el.check(ck); continue; }
                if (type.equals("radio")) { if (!el.isChecked() && radios.add(String.valueOf(el.getAttribute("name")))) el.check(ck); continue; }
                String hint = or(() -> (String) el.evaluate(js("hint")), ""), pattern = el.getAttribute("pattern"), min = el.getAttribute("minlength");
                el.fill(fit(el, type, hint, fixed(type, tag, hint, msg, el.inputValue(), pattern, min, k)), fo(1500));
            } catch (RuntimeException e) { /* 입력 불가 요소는 넘어간다 */ }
        }
        if (drop) fillCombos(scope, page, 1);
    }
    static final Pattern DUP = rx("중복|이미|사용 ?중|already|exists?\\b|duplicate|taken|in use");
    private static final Pattern LEAST = rx("(\\d+)\\s*(?:자|글자|자리|문자)?\\s*(?:이상|부터|~|-)|(?:at least|minimum(?: of)?|min\\.?|between|greater than or equal to)\\s*(\\d+)"), CHARS = rx("\\d\\s*(?:자|글자|문자)|char|length|길이");
    /** 오류 메시지와 칸의 뜻에 맞는 값 */
    String fixed(String type, String tag, String hint, String msg, String cur, String pattern, String minlength, int idx) {
        String all = hint + " " + low(msg), domain = cfg.crawl.dummyEmail.contains("@") ? cfg.crawl.dummyEmail.split("@")[1] : "example.com";
        boolean mail = type.equals("email") || has(rx("e-?mail|이메일"), all);
        if (has(DUP, msg)) return mail ? unique() + "@" + domain : type.equals("number") ? String.valueOf(System.currentTimeMillis() % 100000) : type.equals("text") ? unique() : dummy(type, tag, 2, idx);
        if (mail) return cur.equals(cfg.crawl.dummyEmail) ? unique() + "@" + domain : cfg.crawl.dummyEmail;
        if (pattern != null) for (String v : List.of("apimapper1", "APIMAPPER1", "apimapper", "APIMAPPER", "12345678", "123456", "1234", "123", "1", "010-1234-5678", "01012345678", "2027-01-15", "10:00", "A1234567", "가나다", "https://example.com", "홍길동", "12가3456", "123-45-67890"))
            if (!v.equals(cur) && or(() -> v.matches(pattern), false)) return v;
        var m = LEAST.matcher(low(msg)); int least = m.find() ? Integer.parseInt(cut(m.group(1) != null ? m.group(1) : m.group(2), 6)) : 0;
        if (minlength != null && minlength.matches("\\d{1,4}")) least = Math.max(least, Integer.parseInt(minlength));
        if (type.equals("number") || least > 0 && !has(CHARS, msg) && minlength == null && cur.matches("-?\\d+")) return least > 0 ? String.valueOf(least) : dummy("number", tag, 1, idx);
        if (type.equals("text")) {
            if (has(rx("전화|휴대|연락처|phone|mobile|\\btel\\b"), all)) return has(rx("숫자만|하이픈 ?없이|- ?없이|digits? only|10.?digit"), all) || cur.matches("[\\d-]*-[\\d-]*") ? "01012345678" : "010-1234-5678";
            if (has(rx("url|https?:|링크|사이트 ?주소"), all)) return "https://example.com/apimapper";
            if (has(rx("날짜|yyyy|\\bdate\\b"), all)) return "2027-01-15";
            if (has(rx("숫자|numeric|digits?\\b|integer|\\bnumber\\b"), all)) return least > 1 && least < 30 ? "1234567890".repeat(3).substring(0, least) : "12345678";
            if (has(rx("영문|영어|alphanumeric|특수 ?문자|공백"), low(msg))) return "apimapper1";
        }
        String v = dummy(type, tag, 1, idx);
        while (v.length() < Math.min(least, 2000)) v += " " + v;
        return v;
    }
    /** 숨은 파일 입력칸까지 찾아 샘플 파일을 넣는다 */
    int fillFiles(Locator scope) {
        Locator fs = scope.locator("input[type=file]");
        int n = Math.min(fs.count(), 5);
        for (int i = 0; i < n; i++) {
            Locator f = fs.nth(i);
            try {
                String a = f.getAttribute("accept"); if (a == null) a = "";
                if (a.isEmpty() && or(() -> (Boolean) f.evaluate(js("fileIsImage")), false)) a = "image/*";
                var o = new Locator.SetInputFilesOptions().setTimeout(2000);
                if (f.getAttribute("multiple") != null) f.setInputFiles(new FilePayload[]{sampleFile(a, "apimapper-test"), sampleFile(a, "apimapper-test-2")}, o); else f.setInputFiles(sampleFile(a, "apimapper-test"), o);
            } catch (RuntimeException e) { /* */ }
        }
        return n;
    }
    private boolean clickSubmit(Locator scope, int n, Locator inputs) {
        state.offButton = false;
        Locator bs = scope.locator("button:visible, input[type=submit]:visible");
        for (int i = bs.count() - 1; i >= 0; i--) {
            Locator b = bs.nth(i);
            String text = or(b::innerText, "");
            if (text.isEmpty()) text = or(() -> b.getAttribute("value"), "");
            text = text.trim();
            String type = or(() -> b.getAttribute("type"), "");
            if (!state.allowDanger && (denied(text) || hardDenied(text) && !cfg.crawl.allowPasswordForms)) continue;
            if (type.equals("submit") || has(cfg.SUBMIT, text) || !has(cfg.CANCEL, text) && !or(() -> b.getAttribute("data-am-off"), "").isEmpty() || state.allowDanger && (danger(text) || consume(text))) {
                if (or(b::isDisabled, false)) { state.sawDisabled = true; state.action = "submit:" + (text.isEmpty() ? type : text); continue; } // 꺼진 버튼은 표시만 하고 재시도에서 다른 값으로 채운다
                state.action = "submit:" + (text.isEmpty() ? type : text);
                ok(() -> b.click(co(2000)));
                settle(page);
                return true;
            }
        }
        if (n == 0) return state.offButton = state.sawDisabled;
        if (state.sawDisabled) { state.sawDisabled = false; return state.offButton = true; }
        state.action = "submit:enter";
        ok(() -> inputs.nth(n - 1).press("Enter"));
        settle(page);
        return true;
    }
    boolean fillDialog(Locator d) { state.inDialog = true; try { return fillAndSubmit(d); } finally { state.inDialog = false; } }
    boolean fillAndSubmit(Locator scope) {
        if (!cfg.crawl.submitForms) return false;
        boolean hasPw = cnt(scope.locator("input[type=password]")) > 0;
        if (hasPw && !cfg.crawl.allowPasswordForms) { state.pwPages.add(page.url()); return false; } // 비밀번호 폼은 일회용 계정에서만
        ok(() -> scope.evaluate(js("markOff"))); // 채우기 전에 꺼져 있던 버튼 표시 → 채운 뒤 켜지면 그 폼의 제출 버튼
        int files = fillFiles(scope), n = fillInputs(scope, 0);
        if (n == 0 && files == 0) { // 입력칸 없는 확인 모달은 취소나 닫기가 아닌 마지막 버튼을 누른다
            if (!state.inDialog) return false;
            Locator bs = scope.locator("button:visible");
            for (int i = bs.count() - 1; i >= 0; i--) {
                Locator b = bs.nth(i); String t = or(b::innerText, "").trim();
                if (t.isEmpty() || has(cfg.CANCEL, t) || !state.allowDanger && (denied(t) || hardDenied(t) && !cfg.crawl.allowPasswordForms)) continue;
                state.action = "confirm:" + t;
                ok(() -> b.click(co(2000)));
                settle(page);
                return true;
            }
            return false;
        }
        if (state.inDialog && n > 0) { // 검색어를 넣으면 결과 목록이 뜨는 모달: 첫 결과를 골라야 확인 버튼이 켜진다
            sleep(page, 700);
            Locator opt = scope.locator("[role=option]:visible, [role=listbox] li:visible, [class*=result] li:visible, [class*=suggest] li:visible, [class*=search] li:visible, [class*=dropdown] li:visible, ul li:visible:has-text(\"@\")").first();
            if (cnt(opt) > 0) { ok(() -> opt.click(co(1500))); settle(page, 1200); }
            Locator cb = scope.locator("input[type=checkbox]:visible:not(:checked)").first();
            if (cnt(scope.locator("input[type=checkbox]:checked")) == 0 && cnt(cb) > 0) ok(() -> cb.check(new Locator.CheckOptions().setTimeout(1000)));
        }
        Locator inputs = scope.locator("input:visible, textarea:visible, select:visible");
        FormLog log = new FormLog(); log.role = role.name; log.page = state.page;
        int mark = state.writes.size(), tries = hasPw || cfg.crawl.readOnly ? 1 : 3; String pwBefore = state.pwNext; boolean sent = false;
        Object base = read(scope, List.of(), "").getOrDefault("seen", List.of());
        // 처음 한 번에 더해 두 번까지. 두 번째는 오류가 가리킨 칸만, 세 번째는 모든 칸을 바꾼다
        for (int t = 0; t < tries; t++) {
            if (t > 0) {
                state.retries++;
                if (t == 1 && cnt(scope.locator("[data-am-err]")) > 0) fixInputs(scope); else fillInputs(scope, t);
            }
            FormTry one = new FormTry(); int from = sink.size();
            one.values = values(read(scope, base, ""));
            state.nav = state.lost = null; state.sawDisabled = false;
            boolean pressed = clickSubmit(scope, n, inputs);
            if (t == 0) sent = pressed;
            for (int k = 0; k < 50 && !NETS.get(page.context()).open.isEmpty(); k++) sleep(page, 100); // 느린 서버의 응답까지 본다
            if (log.form == null) log.form = state.action.replaceFirst("^submit:", "");
            Exchange x = answer(from); boolean gone = false;
            if (x != null) { one.method = x.method; one.url = x.url; one.status = x.status; }
            else if (state.nav != null) { Request r = state.nav; one.method = r.method(); one.url = r.url(); one.status = or(() -> r.response().status(), 0); gone = true; }
            else if (state.lost != null) { one.method = state.lost.method(); one.url = state.lost.url(); }
            log.attempts.add(one); log.reason = null;
            boolean held = x != null && x.isHeld(), none = one.method == null, bad = one.status >= 400 && one.status < 500 && one.status != 401 && one.status != 403;
            if (held) log.result = "HELD";
            else if (!none && !bad && one.status > 0 && one.status < 500) log.result = "SENT";
            String body = x == null || !bad && one.status < 500 ? "" : cut(x.resBody, 2000);
            if (log.result == null && !gone && cnt(scope) > 0 || "SENT".equals(log.result) && x != null && "document".equals(x.resourceType) && one.status == 200 && cnt(scope) > 0) one.message = String.valueOf(read(scope, base, body).getOrDefault("message", ""));
            if (one.message.isEmpty() && !body.isEmpty()) one.message = said(body);
            one.message = cut(Mask.content(one.message), 300);
            if (log.result != null) break;
            log.reason = none ? state.offButton ? "DISABLED" : "NO_REQUEST" : bad ? has(DUP, one.message) || one.status == 409 ? "DUPLICATED" : "VALIDATION" : "SERVER_ERROR";
            if (!none && !bad || cnt(scope) == 0) break;
        }
        if (log.result == null) log.result = log.reason.matches("DISABLED|NO_REQUEST") ? "NOT_SENT" : "FAILED";
        FORMS.add(log);
        if (hasPw && state.writes.stream().skip(mark).anyMatch(w -> w.status < 300) && Objects.equals(state.pwNext, pwBefore) && state.onPasswordChanged != null) state.onPasswordChanged.run();
        if (log.attempts.size() > 1) state.action = "submit:" + log.form + " (재시도)";
        return sent;
    }
    @SuppressWarnings("unchecked") private Map<String, Object> read(Locator scope, Object base, String server) { return or(() -> (Map<String, Object>) scope.first().evaluate(js("formErrors"), Map.of("base", base, "server", server)), Map.of()); }
    private static Map<String, String> values(Map<?, ?> got) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Object o : got.get("values") instanceof List<?> l ? l : List.of()) { List<?> v = (List<?>) o; String t = String.valueOf(v.get(2)); out.merge(cut(String.valueOf(v.get(0)), 60), "password".equals(v.get(1)) ? Mask.tag(t.length()) : Mask.content(t), (a, b) -> a + ", " + b); }
        return out;
    }
    /** 제출로 나간 요청: 저장 요청을 먼저, 그중 막은 것과 실패한 것을 먼저 본다. 로그인과 토큰 갱신은 뺀다 (막은 요청은 Guard 가 둘 다 아니라고 본 것이라 남긴다) */
    private Exchange answer(int from) {
        List<Exchange> l = sink.subList(Math.min(from, sink.size()), sink.size()).stream().filter(x -> x.did != null && x.did.startsWith("submit:") && !isPolling(x.url) && (READ.contains(x.method) || x.isHeld() || !has(cfg.exemptRx, or(() -> U.of(x.url).pathname, "")))).toList();
        List<Exchange> w = l.stream().filter(x -> !READ.contains(x.method)).toList(); if (!w.isEmpty()) l = w;
        for (Exchange x : l) if (x.isHeld()) return x;
        for (Exchange x : l) if (x.status >= 400) return x;
        return l.isEmpty() ? null : l.get(l.size() - 1);
    }
    /** 응답에 든 오류 메시지. 화면에 아무것도 안 뜰 때 쓴다 */
    private static String said(String body) {
        var m = Pattern.compile("\"(?:message|error|detail|title|msg|reason)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){1,300})\"").matcher(body);
        if (m.find()) try { return M.readValue("\"" + m.group(1) + "\"", String.class); } catch (java.io.IOException e) { return m.group(1); }
        return body.length() <= 300 && !body.contains("<") && !body.startsWith("{") ? body.trim() : "";
    }

    // ---------- 요청 기록 ----------
    static boolean apiLike(Request req, Response res, String prefix) {
        String rt = req.resourceType();
        if (rt.matches("xhr|fetch|eventsource|websocket")) return true;
        if (rt.equals("document") && !READ.contains(req.method())) return true; // <form> 전송
        try { if (prefix != null && !prefix.isEmpty() && U.of(req.url()).pathname.startsWith(prefix + "/")) return true; } catch (RuntimeException e) { /* */ }
        String ct = res == null ? "" : low(res.headers().get("content-type"));
        return !rt.equals("document") && (ct.contains("json") || ct.contains("xml")) && !isAsset(req.url());
    }
    /** 어느 화면의 어느 버튼에서 나온 요청인지는 '나가는 순간'의 동작으로 적는다 */
    final Map<Request, String[]> stamps = new WeakHashMap<>();
    void stamp() {
        context.onRequest(r -> { stamps.put(r, now(r)); if (r.resourceType().equals("document") && READ.contains(r.method()) && Guard.apiScope(r.url(), cfg) && or(() -> r.isNavigationRequest() && r.redirectedFrom() == null, false)) state.nav = r; });
        context.onRequestFailed(r -> { if (r.resourceType().matches("xhr|fetch|document") && Guard.apiScope(r.url(), cfg) && !isAsset(r.url()) && !isPolling(r.url())) state.lost = r; });
    }
    /** 진입 판정 중에는 열려던 화면이 아니라 지금 보이는 화면으로 적는다. 다른 화면으로 넘어가면 그 화면이 부른 요청이라서다 */
    private String[] now() { return new String[]{judging && isHttp(page.url()) ? pageKey(page.url()) : state.page, state.action, String.valueOf(System.currentTimeMillis()), state.action, state.page}; }
    /** 요청이 나갈 때 떠 있던 화면으로 적는다. 누른 뒤 다른 화면으로 넘어갔으면 그 화면의 진입이고, 로그인 단추를 눌러 나간 요청은 로그인 화면의 login 이다 (3.5.2) */
    private String[] now(Request r) {
        String[] n = now(); boolean login = Guard.who(context).login, open = or(r::isNavigationRequest, false); String from = or(() -> r.frame().page().url(), ""), at = open ? r.url() : from;
        if (isHttp(at) && inScope(at, cfg.scope) && (login || n[0] == null || !open && !ScreenAccess.same(ScreenAccess.of(at), ScreenAccess.template(n[0])))) { if (login || n[0] != null || n[1] == null) n[1] = "load"; n[0] = pageKey(at); }
        if (login && !READ.contains(r.method()) && isHttp(from) && cfg.loginPages.stream().anyMatch(p -> pageKey(p.url()).equals(pageKey(from)))) { n[0] = pageKey(from); n[1] = "login"; }
        return n;
    }
    Exchange exchange(Request req, Response res, String body) {
        Exchange x = new Exchange();
        String[] st = stamps.getOrDefault(req, now(req));
        x.role = role.name; x.page = st[0]; x.action = st[1]; x.did = st[3]; x.method = req.method(); x.url = req.url(); x.resourceType = req.resourceType();
        x.reqHeaders = new LinkedHashMap<>(or(req::allHeaders, req.headers())); x.postData = bodyOf(req); x.ts = System.currentTimeMillis();
        if (res != null) {
            x.status = res.status(); x.resHeaders = new LinkedHashMap<>(or(res::allHeaders, res.headers())); x.resBody = truncate(body, MAX_BODY);
            var t = or(req::timing, null); if (t != null && t.startTime > 0 && t.responseEnd > 0) { x.sent = (long) t.startTime; x.done = (long) (t.startTime + t.responseEnd); }
            x.timeMs = took(req, st[2]); x.resSizeBytes = size(req, res); x.resTruncated = body != null && body.length() > MAX_BODY;
            String os = res.headers().get("x-apimapper-status"); if (os != null && os.matches("[1-9]\\d*")) x.status = Integer.parseInt(os);
        }
        return x;
    }
    private static int took(Request req, String sent) {
        var t = or(req::timing, null);
        return (int) Math.max(0, t != null && t.startTime > 0 && t.responseEnd > 0 ? Math.round(t.responseEnd) : System.currentTimeMillis() - Long.parseLong(sent));
    }
    /** 자르기 전 응답 크기. 이동 응답처럼 본문을 읽을 수 없으면 서버가 적은 길이를 쓴다 */
    private static Integer size(Request req, Response res) {
        String own = res.headers().get("x-apimapper-size"), len = res.headers().get("content-length");
        if (own != null) return Integer.valueOf(own);
        return or(() -> res.body().length, len != null && len.matches("\\d{1,9}") ? Integer.valueOf(len) : or(() -> (int) req.sizes().responseBodySize, null));
    }
    static String bodyText(Response res) { return or(res::text, null); }

    // ---------- 권한 하나 크롤 ----------
    long t0; int count, depth, actions, relogins, hoverHits, shellSkips, fileHits, revisitTotal, dryRuns, learned;
    final Deque<String> queue = new ArrayDeque<>(), seedQueue = new ArrayDeque<>();
    final Set<String> visited = new LinkedHashSet<>(), clicked = new HashSet<>(), deferredSeen = new HashSet<>(), headerOwned = new HashSet<>(), dryDone = new HashSet<>(), hashSeeds = new HashSet<>();
    final Map<String, Integer> classCount = new HashMap<>(), dryFails = new HashMap<>(), revisits = new HashMap<>();
    final List<Deferred> deferred = new ArrayList<>();
    final Map<String, String> screens = new LinkedHashMap<>(), openerUrl = new HashMap<>();
    final Map<String, Set<String>> toggles = new HashMap<>(), headerReveals = new LinkedHashMap<>(), openers = new LinkedHashMap<>(), siblings = new HashMap<>();
    final Set<String> known = new HashSet<>(), forced = new HashSet<>(), notFound = new LinkedHashSet<>(); final Map<String, Integer> freshVisits = new HashMap<>();
    int lastStatus; boolean loadMiss, stuck, judging; Response lastNav; String leftTo; Blank blank = new Blank(); Summary sum = new Summary();
    final Map<String, int[]> headerReopen = new HashMap<>();
    record Shared(String reqs, Set<String> pages) {}
    final Map<String, Shared> sharedDlg = new HashMap<>();
    static final class Menu { final String t; final Set<String> set, inner; Menu(String t, Set<String> s, Set<String> i) { this.t = t; set = s; inner = i; } }
    Menu openHeader; List<String> trail = new ArrayList<>(); boolean deferConsume, hashRouting; String hashPrefix = "#", lastDoc, shellDoc; Set<String> hashBaseline, loginKeys; Auth.Result auth;

    boolean outOfBudget() { return limit() != null; }
    /** 걸린 한도. 없으면 null */
    private String limit() {
        if (actions >= cfg.crawl.maxActionsPerRole) return "actions";
        if (visited.size() - shellSkips >= cfg.crawl.maxPagesPerRole) return "pages";
        return System.currentTimeMillis() - t0 > cfg.crawl.maxMinutesPerRole * 60000 ? "minutes" : null;
    }
    static void addTo(Map<String, Set<String>> m, String k, String v) { m.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(v); }
    static String squash(String t) { return t == null ? null : cut(t.replaceAll("\\s+", " "), 200000); }

    static final Pattern AUTH_KEY = rx("token|session|sid|auth|jwt|bearer");
    @SuppressWarnings("unchecked")
    Set<String> authKeys() {
        List<String> web = or(() -> (List<String>) page.evaluate(js("authKeys")), null);
        if (web == null) return null;
        Set<String> k = new LinkedHashSet<>();
        or(context::cookies, List.<Cookie>of()).forEach(c -> k.add("C|" + c.name)); web.forEach(w -> k.add("W|" + w));
        k.removeIf(x -> !has(AUTH_KEY, x));
        return k;
    }
    boolean sessionLost() { // 로그인 때 있던 토큰류가 쿠키 쪽이든 저장소 쪽이든 하나도 안 남았으면 끊긴 것
        if (loginKeys == null || loginKeys.isEmpty()) return false;
        Set<String> now = authKeys();
        if (now == null) return false;
        for (String t : List.of("C|", "W|")) { List<String> h = loginKeys.stream().filter(k -> k.startsWith(t)).toList(); if (!h.isEmpty() && h.stream().noneMatch(now::contains)) return true; }
        return false;
    }

    private void onFinished(Request req) {
        try {
            String url = req.url(), m = req.method();
            if (!Guard.apiScope(url, cfg) || isAsset(url)) return;
            Response res = req.response();
            if (res == null || !apiLike(req, res, cfg.apiPrefix)) return;
            String body = bodyText(res);
            learn(req, res, body);
            count++;
            boolean noise = isPolling(url); int st = res.status();
            if ((st == 404 || st == 400) && m.equals("GET") && missing(req, st)) loadMiss = true;
            if (!noise) state.reqCount++;
            if (cfg.store != null) ok(() -> { cfg.store.learnPath(U.of(url).pathname); if (st < 400 && body != null) cfg.store.learnJson(body); });
            if (!m.equals("GET") && !noise) state.writes.add(new Write(m, url, st));
            // 새 비밀번호를 실어 보낸 요청이 성공하면 바로 바꿔 기억한다
            if (!state.pwNext.isEmpty() && !m.equals("GET") && st < 300 && or(req::postData, "").contains(state.pwNext) && !has(rx("login|signin"), url) && state.onPasswordChanged != null) state.onPasswordChanged.run();
            if (!READ.contains(m) && st < 400 && !noise && !has(cfg.exemptRx, U.of(url).pathname)) state.pageWrites++;
            sink.add(exchange(req, res, body));
        } catch (RuntimeException e) { /* 페이지가 닫힌 뒤 도착한 응답 */ }
    }
    /** 화면을 열 때 그 화면의 주인공을 못 찾았는가: 화면 주소의 번호로 끝나는 API 가 404 이거나, 화면 주소와 똑같은 API 가 실패한 경우 */
    private boolean missing(Request req, int st) {
        String[] at = stamps.get(req);
        if (at == null || !at[3].equals("load") || !Objects.equals(at[4], state.page)) return false;
        String api = U.of(req.url()).pathname, here = U.of(page.url()).pathname, last = api.substring(api.lastIndexOf('/') + 1);
        if (api.equals((cfg.apiPrefix == null ? "" : cfg.apiPrefix) + here) && !here.equals("/")) return true;
        return st == 404 && !templSegment(last).equals(last) && Arrays.asList(here.split("/")).contains(last);
    }
    /** 도구가 만든 데이터와 내 번호를 기억한다. 나중에 지워도 되는 것을 가릴 때 쓴다 */
    void learn(Request req, Response res, String body) {
        ok(() -> {
            var t = or(req::timing, null); long now = System.currentTimeMillis(), start = t != null && t.startTime > 0 ? (long) t.startTime : now, end = t != null && t.startTime > 0 && t.responseEnd > 0 ? (long) (t.startTime + t.responseEnd) : now;
            cfg.owned.learn(req.method(), req.url(), res.status(), body, res.headers().get("location"), start, end); Guard.learnSelf(Guard.who(context), req.url(), res.status(), body); });
    }
    /** 쓰기 요청 보류: 위험 버튼 모의 실행 중에는 GET 이 아닌 요청 전부, 크롤 중에는 DELETE 를 항상. 기록만 하고 서버로 보내지 않는다 */
    private void onRoute(Route route) {
        Request req = route.request(); String m = req.method(), url = req.url(), pn = or(() -> U.of(url).pathname, "");
        if (isAsset(url) && READ.contains(m)) { ok(route::fallback); return; } // 그림을 읽는 것은 기록하지 않는다. 저장과 삭제는 주소가 .png 로 끝나도 검사한다
        String why = Guard.why(cfg, Guard.who(context), m, url, READ.contains(m) ? null : bodyOf(req));
        if (why == null && !READ.contains(m) && !has(cfg.exemptRx, pn) && (state.hold || cfg.crawl.holdDeletes && m.equals("DELETE"))) why = Guard.DANGEROUS;
        if (why == null) { ok(route::fallback); return; }
        if (why.equals(Guard.SAFE_MODE) && state.holdDanger) why = Guard.DANGEROUS;
        hold(req, why);
        ok(() -> route.abort("aborted"));
    }
    void hold(Request req, String why) {
        state.held++; count++; state.reqCount++;
        if (req.method().equals("DELETE")) state.heldDelete++;
        if (cfg.store != null && !why.equals(Guard.EXCLUDED)) ok(() -> cfg.store.learnPath(U.of(req.url()).pathname));
        sink.add(exchangeHeld(req, why));
    }
    /** 서버가 제외 범위로 보내려 한 이동. 따라가지 않고 주소만 남긴다 */
    void holdRedirect(String dest) {
        Exchange x = new Exchange();
        x.role = role.name; x.page = state.page; x.action = state.action; x.method = "GET"; x.url = dest; x.resourceType = "document"; x.held = true; x.blockReason = Guard.EXCLUDED; x.ts = System.currentTimeMillis();
        sink.add(x);
    }
    Exchange exchangeHeld(Request req, String why) {
        Exchange x = new Exchange(); String[] st = stamps.getOrDefault(req, now(req));
        x.role = role.name; x.page = st[0]; x.action = st[1]; x.did = st[3]; x.method = req.method(); x.url = req.url(); x.resourceType = req.resourceType();
        x.reqHeaders = new LinkedHashMap<>(or(req::allHeaders, req.headers())); x.postData = bodyOf(req); x.held = true; x.blockReason = why; x.ts = System.currentTimeMillis();
        return x;
    }

    /** 브라우저를 준비하고 로그인한다. 실패하면 sum.reason 에 이유가 남는다 */
    private boolean begin(Browser browser) {
        t0 = sum.startedAt = System.currentTimeMillis();
        context = Har.open(browser, cfg, role);
        Guard.Who who = scopeGuard(context, cfg); who.role = role; who.onBlocked = this::hold; who.onRedirect = this::holdRedirect;
        context.setDefaultTimeout(5000);
        Auth.Store as = new Auth.Store(); Auth.sniff(context, as, cfg);
        if (role.disposable) {
            state.pwCurrent = role.password; state.pwNext = role.password.replaceFirst("!?\\z", "") + "N1!"; Mask.add(role.password); Mask.add(state.pwNext);
            state.onPasswordChanged = () -> {
                role.password = state.pwNext; state.pwCurrent = role.password; state.pwNext = role.password.replaceFirst("N1!\\z", "") + "M2!"; Mask.add(state.pwNext);
                log("[crawl:" + role.name + "] 비밀번호 변경 감지 → 이후 재로그인은 새 비밀번호 사용");
            };
        }
        if (DEBUG) context.onRequest(r -> { if (!r.method().equals("GET") && !r.url().contains("socket.io")) log("[debug]   req " + r.method() + " " + cut(r.url(), 100)); });
        stamp();
        context.onRequestFinished(inTurn(context, this::onFinished));
        context.route((String u) -> isHttp(u) && inScope(u, cfg.scope) && !isPolling(u), this::onRoute);
        context.route((String u) -> isHttp(u) && Guard.zone(u, cfg) == Guard.Zone.SIBLING && !isPolling(u), r -> { if (r.request().resourceType().equals("document")) ok(r::fallback); else onRoute(r); });

        auth = Auth.login(context, cfg, role);
        page = auth.page();
        ok(() -> { // 패스키(WebAuthn) 화면: 가상 인증기를 붙여 등록과 로그인 창이 멈추지 않게 한다
            CDPSession s = context.newCDPSession(page); s.send("WebAuthn.enable");
            JsonObject o = new JsonObject(), a = new JsonObject();
            o.addProperty("protocol", "ctap2"); o.addProperty("transport", "internal");
            for (String k : List.of("hasResidentKey", "hasUserVerification", "isUserVerified", "automaticPresenceSimulation")) o.addProperty(k, true);
            a.add("options", o); s.send("WebAuthn.addVirtualAuthenticator", a);
        });
        page.onDialog(d -> ok(state.dryRun ? d::accept : d::dismiss)); // confirm() 은 기본 취소, 요청이 보류되는 모의 실행 중에만 수락
        sum.role = role.name;
        if (!auth.ok()) { Har.close(context); sum.reason = auth.reason(); return false; }
        page.onResponse(r -> { if (or(() -> r.request().isNavigationRequest() && r.frame() == page.mainFrame(), false)) lastNav = r; });
        loginKeys = auth.anonymous() ? null : authKeys();
        return true;
    }
    Summary run(Browser browser, List<String> seeds) {
        if (!begin(browser)) return sum;

        for (String u : cfg.crawl.startUrls) queue.add(U.of(u, cfg.target).href());
        queue.add(page.url()); queue.add(cfg.target);
        seedQueue.addAll(seeds);
        deferConsume = !role.disposable && !cfg.crawl.consumeKeywords.isEmpty();
        blankScreen(); sum.blank = blank; readied.clear(); // 여기서 연 첫 화면은 찍은 것이 아니다
        shellDoc = or(() -> squash(context.request().get(cfg.target).text()), null);

        while ((!queue.isEmpty() || !seedQueue.isEmpty() || refill()) && !outOfBudget()) {
            String url = !queue.isEmpty() ? queue.poll() : seedQueue.poll();
            if (!inScope(url, cfg.scope) || deniedUrl(url)) continue;
            String key = pageKey(url);
            if (!visited.add(key) && !forced.contains(url)) continue;
            visit(url, key);
        }
        sum.limit = limit(); sum.endedAt = System.currentTimeMillis();
        if (sum.limit != null) { // 한도에 걸려 열지 못한 화면을 남긴다 (3.9.4)
            sum.limitPage = state.page; String why = Missing.reason(sum.limit);
            sum.unvisited = Stream.concat(queue.stream(), seedQueue.stream()).filter(u -> inScope(u, cfg.scope) && !deniedUrl(u)).map(Crawl::pageKey).filter(k -> !visited.contains(k)).distinct().map(k -> new Missing.Unvisited(role.name, k, why)).toList();
        }
        missingShots();

        sum.ok = true; sum.notFound = new ArrayList<>(notFound); sum.pagesVisited = new ArrayList<>(visited); sum.actions = actions; sum.apiCalls = count; sum.relogins = relogins; sum.deferred = deferred;
        sum.pwPages = state.pwPages.stream().filter(u -> auth.loginUrl() == null || !pageKey(u).equals(pageKey(auth.loginUrl()))).toList();
        sum.openers = new ArrayList<>();
        openers.forEach((pk, set) -> {
            Opener o = new Opener(); o.page = pk; o.url = openerUrl.get(pk); o.sigs = set.stream().filter(s -> s.startsWith("BUTTON|")).limit(3).toList();
            o.alts = siblings.getOrDefault(pk, Set.of()).stream().filter(u -> !u.equals(o.url)).limit(3).toList();
            if (o.url != null && !o.sigs.isEmpty()) sum.openers.add(o);
        });
        sum.retries = state.retries; sum.hoverHits = hoverHits; sum.shellSkips = shellSkips; sum.blockedFixes = BLOCKED.get(); sum.screens = screens; sum.fileHits = fileHits; sum.dryRuns = dryRuns; sum.learnedDanger = learned;
        sum.revisits = revisitTotal; sum.held = state.held; sum.writes = state.writes.size(); sum.writeFails = (int) state.writes.stream().filter(w -> w.status >= 400).count();
        sum.seconds = (int) Math.round((System.currentTimeMillis() - t0) / 1000.0);
        log("[crawl:" + role.name + "] 완료: pages=" + visited.size() + ", actions=" + actions + ", api calls=" + count + ", " + sum.seconds + "s");
        Har.close(context);
        return sum;
    }

    /** 갈 화면이 바닥나면 지금까지 기억한 값(ID, 토큰)으로 파라미터 화면을 채워 다시 돈다 */
    private boolean refill() {
        if (depth >= cfg.crawl.scenarioDepth || cfg.store == null) return false;
        depth++; int added = 0;
        for (String r : cfg.paramRoutes) for (String p : ValueStore.fillRoute(r, cfg.store, 2)) {
            String u = U.of(p, cfg.target).href();
            if (!visited.contains(pageKey(u)) && !queue.contains(u)) { queue.add(u); added++; }
        }
        log("[crawl:" + role.name + "] 시나리오 깊이 " + depth + ": 기억한 값으로 파라미터 화면 " + added + "개 추가");
        return added > 0;
    }
    /** 화면 상태 복원: 화면을 다시 불러오면 사라지는 편집 모드, 탭을 다시 누른다 */
    private void restoreTrail() {
        for (String sig : List.copyOf(trail)) {
            Item f = find(marks(), sig);
            Locator loc = el(f != null ? f.sig : sig);
            if (cnt(loc) > 0 && or(loc::isVisible, false)) { clickEl(loc, f != null && f.hasInner, 2000); settle(page, 1200); }
        }
    }
    private boolean baselineScreen(String url) { // 일부러 없는 경로를 연 화면과 누를 것이 거의 같으면 없는 화면
        Set<String> cur = sigs();
        if (hashBaseline == null) { goTo(U.of(U.of(cfg.target).pathname + hashPrefix + "/apimapper-no-such-route", cfg.target).href()); hashBaseline = sigs(); goTo(url); }
        Set<String> all = new HashSet<>(cur); all.addAll(hashBaseline);
        return cur.stream().filter(hashBaseline::contains).count() / (double) Math.max(1, all.size()) >= 0.9;
    }
    /** 화면을 열고 응답 코드와, 막아서 따라가지 않은 이동을 기억한다 */
    private Response load(String url, int timeout) {
        lastNav = null; t0 += Throttle.hold(url, page); // 막혀서 기다린 시간은 역할의 제한 시간에서 뺀다
        Response r = openFresh(page, url, timeout), n = r != null ? r : lastNav; // 제외 범위가 있으면 한 번씩 검사하며 옮겨 가서 r 이 비어 있다
        lastStatus = n == null ? 0 : n.status();
        leftTo = n != null && n.headers().containsKey("x-apimapper-status") ? n.headers().get("location") : null;
        stuck = n == null;
        return r;
    }
    /** 화면을 연 뒤 찍을 때까지 기다리는 시간의 상한 */
    static final int READY_MS = 10000;
    /** 찍기 직전에 아래쪽 그림을 기다리는 시간의 상한 */
    private static final int LAZY_MS = 3000;
    private final Set<String> readied = new HashSet<>();
    /** 화면이 뜨기를 기다린다. 아직 찍지 않은 화면이면 다 뜰 때까지 더 기다린다. 그 뒤에 도착 주소를 읽어야 늦게 넘어가는 화면도 맞게 적는다 */
    private void ready() {
        long t = System.currentTimeMillis();
        settle(page, 5000);
        if (!cfg.crawl.screenshots || !isHttp(page.url()) || !judging && (screens.containsKey(pageKey(page.url())) || !readied.add(page.url()))) return;
        if (!still(page, (int) (READY_MS - (System.currentTimeMillis() - t)))) log("[crawl:" + role.name + "] 화면이 " + READY_MS / 1000 + "초 안에 멈추지 않아 그대로 진행: " + cut(page.url(), 80));
    }
    private void goTo(String url) {
        stuck = false; leftTo = null; lastStatus = 0;
        loadMiss = false; openHeader = null; state.action = "load"; state.page = pageKey(url);
        if (Guard.excluded(url, cfg)) { ok(() -> page.navigate("about:blank")); return; }
        Set<String> limited = Guard.who(context).limited;
        for (int n = 0; ; n++) { // 화면이 부른 조회가 429, 503 으로 막혔으면 기다렸다가 다시 연다 (3.8.3)
            limited.clear(); loadMiss = false;
            Response resp = load(url, 15000);
            lastDoc = resp == null ? null : squash(bodyText(resp));
            ready();
            if (limited.isEmpty() || n >= Throttle.RETRIES) break;
            Throttle.retried(url);
        }
        limited.clear();
        dismissGreeting();
        if (isHttp(page.url()) && !inScope(page.url(), cfg.scope)) { // 안 → 안 → 밖 으로 이어진 이동은 도착 주소를 보고 빠진다
            log("[crawl:" + role.name + "] 범위 밖으로 이동됨 → 중단: " + cut(page.url(), 80));
            leftTo = page.url();
            ok(() -> page.navigate("about:blank"));
            return;
        }
        boolean askedLogin = auth.loginUrl() != null && pageKey(url).equals(pageKey(auth.loginUrl()));
        boolean loginShown = !askedLogin && Auth.looksLoggedOut(page, cfg, auth.loginUrl()) && Auth.hasPassword(page);
        if (!auth.anonymous() && relogins < 5 && (loginShown || sessionLost())) {
            relogins++;
            log("[crawl:" + role.name + "] 세션 만료/로그아웃 감지 → 재로그인");
            context.clearCookies();
            ok(() -> page.evaluate("() => { localStorage.clear(); sessionStorage.clear(); }"));
            Auth.Result again = Auth.login(context, cfg, role);
            if (again.ok()) {
                Object ss = or(() -> again.page().evaluate("() => ({ ...sessionStorage })"), Map.of()); // 탭마다 따로인 저장소는 옮겨 준다
                ok(() -> again.page().close());
                ok(() -> page.evaluate("(o) => { for (const [k, v] of Object.entries(o)) sessionStorage.setItem(k, v); }", ss));
                readied.clear(); load(url, 30000); ready(); dismissGreeting(); // 앞에서 기다린 것은 로그인 화면이다
            }
        }
    }
    private void back(String here) { if (!page.url().equals(here)) { goTo(here); restoreTrail(); } }

    /** 헤더 메뉴가 드러낸 버튼이면 바깥 메뉴부터 차례로 돌려준다 (메뉴 → 하위 메뉴 → 항목) */
    private List<String> revealerOf(String sig, Set<String> seen) {
        for (var e : headerReveals.entrySet()) if (e.getValue().contains(sig) && !seen.contains(e.getKey())) { seen.add(e.getKey()); List<String> o = revealerOf(e.getKey(), seen); o.add(e.getKey()); return o; }
        return new ArrayList<>();
    }
    private List<String> revealerOf(String sig) { return revealerOf(sig, new HashSet<>()); }
    private boolean isClicked(String s) { return dryDone.contains(s) || clicked.contains("HEADER|" + s) || clicked.contains(state.page + "|" + s); }
    private List<String> pendingIn(String t, Set<String> seen) {
        List<String> o = new ArrayList<>();
        if (!seen.add(t)) return o;
        for (String s : headerReveals.getOrDefault(t, Set.of())) { if (!isClicked(s)) o.add(s); o.addAll(pendingIn(s, seen)); }
        return o;
    }
    private List<String> pendingIn(String t) { return pendingIn(t, new HashSet<>()); }
    /** <form> 없는 입력 묶음이 여러 화면에 똑같이 있으면(상단 검색창 등) 사이트 전체에서 두 번까지만 */
    private boolean repeatedGroup(Locator loc, String sig) {
        if (or(() -> loc.getAttribute("data-am-vform"), null) == null) return false;
        return classCount.merge("VFORM|" + sig, 1, Integer::sum) > 2;
    }
    /** 방금 만든 것의 상세 화면: 같은 모양의 화면을 이미 봤어도 새로 생긴 버튼(첨부 받기 등)이 있을 수 있어 화면마다 두 번까지 더 본다 */
    private void offerNew(String url) {
        String k = pageKey(url);
        if (!isHttp(url) || !inScope(url, cfg.scope) || deniedUrl(url) || U.of(url).pathname.equals(templatePath(U.of(url).pathname)) || !known.add(url) || freshVisits.merge(k, 1, Integer::sum) > 2) return;
        if (visited.contains(k)) forced.add(url); // 처음 보는 모양이면 보통 순서대로 본다
        queue.add(url);
        log("[crawl:" + role.name + "] 방금 만든 것의 화면 예약: " + k);
    }
    /** 만들기를 보낸 뒤 다른 화면으로 넘어갔으면, 그 화면과 거기 새로 생긴 링크가 방금 만든 것이다 */
    private void landed(int writes0) {
        if (state.writes.stream().skip(writes0).noneMatch(w -> w.status < 400) || !isHttp(page.url())) return;
        offerNew(page.url()); for (String l : links()) { noteSib(l); offerNew(l); }
    }
    /** 일부러 없는 주소를 열어 그 모양을 기억한다 (3.1.5) */
    private void blankScreen() {
        String none = "/apimapper-no-such-page";
        Map<String, Integer> home = words();
        goTo(U.of(U.of(cfg.target).pathname.replaceFirst("/\\z", "") + none, cfg.target).href());
        blank.role = role.name;
        if (stuck || !isHttp(page.url())) { log("[crawl:" + role.name + "] 없는 주소가 뜨지 않아 404 모양 없이 진행"); return; }
        U at = U.of(page.url()); Map<String, Integer> w = words();
        blank.status = lastStatus; blank.arrivedUrl = page.url();
        blank.text = cut(or(() -> (String) page.evaluate("() => document.body ? document.body.innerText : ''"), "").strip(), 1000);
        blank.structureHash = Integer.toHexString(or(() -> (String) page.evaluate("() => [...document.querySelectorAll('body *')].slice(0, 3000).map((e) => { let d = 0; for (let p = e; p !== document.body; p = p.parentElement) d++; return d + e.tagName; }).join()"), "").hashCode());
        if (!at.pathname.endsWith(none) || has(HASH_ROUTE, at.hash) || w.isEmpty() || alike(w, home)) return;
        goTo(cfg.target);
        if (!alike(w, words())) blank.words = w;
    }
    private Map<String, Integer> words() { return words(page); }
    static Map<String, Integer> words(Page page) {
        String path = or(() -> U.decodeComponent(U.of(page.url()).pathname), "");
        String t = or(() -> (String) page.evaluate("() => document.body ? document.body.innerText : ''"), "");
        if (path.length() > 1) t = t.replace(path, " ");
        Map<String, Integer> m = new HashMap<>();
        for (String w : t.replaceAll("\\d+", "#").split("\\s+")) if (!w.isEmpty()) m.merge(w, 1, Integer::sum);
        return m;
    }
    static boolean alike(Map<String, Integer> a, Map<String, Integer> b) {
        Set<String> all = new HashSet<>(a.keySet()); all.addAll(b.keySet()); int same = 0, sum = 0;
        for (String w : all) { int x = a.getOrDefault(w, 0), y = b.getOrDefault(w, 0); same += Math.min(x, y); sum += Math.max(x, y); }
        return sum > 0 && same >= sum * 0.96;
    }
    /** 없는 화면이면 찍지 않는다. 접근 거부 화면은 권한의 결과라 찍는다 */
    private void capture(String key) {
        if (!cfg.crawl.screenshots || screens.containsKey(key)) return;
        if (missingScreen()) { if (notFound.add(key)) log("[crawl:" + role.name + "] 없는 화면이라 캡처하지 않음: " + key); return; }
        notFound.remove(key);
        shot(page, cfg, screens, role.name, key, shotName(key));
        if (screens.containsKey(key)) sum.shotAt.put(key, java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
    }
    private boolean missingScreen() { return lastStatus == 404 || loadMiss || says("404") || blank.words != null && alike(words(), blank.words); }
    /** 서버에 묻지 않고 화면이 스스로 404 나 403 이라고 크게 적은 경우. 본문 속 숫자와 헷갈리지 않게 글자가 그 숫자뿐인 큰 글씨만 본다 */
    private boolean says(String code) {
        return Boolean.TRUE.equals(or(() -> page.evaluate("() => [...document.querySelectorAll('h1,h2,h3,p,div,span,strong')].some((e) => !e.children.length && e.textContent.trim() === '" + code + "' && e.offsetParent && parseFloat(getComputedStyle(e).fontSize) >= 32)"), null));
    }
    /** 거부 문구. 글 내용이나 작은 알림과 헷갈리지 않게 제목에 있거나 본문이 짧은 화면에서만 본다 */
    private boolean saysDenied() {
        if (says("403") || says("401")) return true;
        String t = or(() -> (String) page.evaluate("() => { const m = document.querySelector('main, [role=main]') || document.body, b = (m ? m.innerText : '').trim(); return b.length <= 300 ? b : [...m.querySelectorAll('h1, h2, h3')].map((e) => e.innerText).join('\\n'); }"), "");
        return has(cfg.DENIED, t);
    }
    private boolean emptyScreen() { return Boolean.TRUE.equals(or(() -> page.evaluate("() => !document.body || !document.body.innerText.trim() && ![...document.querySelectorAll('img, svg, canvas, video, iframe, input, embed, object')].some((e) => e.getClientRects().length)"), null)); }

    // ---------- 화면 진입 판정 (3.7.4) ----------
    /** 열면 안 되는 주소인 이유. 열어도 되면 null */
    private String unsafe(String url) {
        if (Guard.excluded(url, cfg)) return "진단 제외 범위라 열지 않음";
        return deniedUrl(url) || Guard.why(cfg, Guard.who(context), "GET", url, null) != null ? "위험 동작 주소라 열지 않음" : null;
    }
    private boolean loginPage(String url) {
        U u = U.of(url);
        return low(u.pathname + u.hash).contains(low(Auth.marker(cfg))) || auth.loginUrl() != null && ScreenAccess.same(ScreenAccess.of(url), ScreenAccess.of(auth.loginUrl()));
    }
    /** 방금 연 화면의 결과. 도착한 주소, 응답 코드, 화면 글 순서로 본다 */
    private ScreenAccess.Look look(String url) {
        ScreenAccess.Look l = lookAt(url);
        // 비로그인은 로그인 화면을 모른 채 열므로, 비밀번호 칸이 보이면 글을 남겨 로그인 화면과 비교한다
        if (auth.anonymous() && leftTo == null && lastStatus < 400 && Auth.hasPassword(page)) l = l.withForm(words());
        return auth.anonymous() ? ScreenAccess.asLogin(l, cfg) : l;
    }
    private ScreenAccess.Look lookAt(String url) {
        String why = unsafe(url), at = page.url();
        if (why != null) return new ScreenAccess.Look(url, ScreenAccess.Kind.BLOCKED, why, null);
        if (leftTo != null) { String to = U.of(leftTo, url).href(); return new ScreenAccess.Look(url, ScreenAccess.Kind.MOVED, Guard.excluded(to, cfg) ? "진단 제외 범위로 넘어가 멈춤" : "대상 웹 밖으로 넘어가 멈춤", to); }
        if (stuck || !isHttp(at)) return new ScreenAccess.Look(url, ScreenAccess.Kind.FAILED, "화면이 뜨지 않음 (시간 초과나 연결 실패)", null);
        if (!auth.anonymous() && sessionLost()) return new ScreenAccess.Look(url, ScreenAccess.Kind.FAILED, "로그인 풀림", null);
        boolean moved = !ScreenAccess.same(ScreenAccess.of(url), ScreenAccess.of(at));
        String to = moved ? ScreenAccess.path(at) : null;
        if (moved && loginPage(at)) return new ScreenAccess.Look(url, ScreenAccess.Kind.LOGIN, null, to);
        // 없는 주소를 다른 화면으로 보내는 웹에서는, 같은 곳에 도착한 것이 없는 화면의 표시다. 로그인한 채 로그인 화면을 연 경우는 다르다
        boolean sentAway = moved && !loginPage(url) && blank.arrivedUrl != null && !U.of(blank.arrivedUrl).pathname.endsWith("/apimapper-no-such-page") && ScreenAccess.of(at).equals(ScreenAccess.of(blank.arrivedUrl));
        return new ScreenAccess.Look(url, sentAway ? ScreenAccess.Kind.MISSING : shown() != ScreenAccess.Kind.OPEN || !moved ? shown() : ScreenAccess.Kind.MOVED, why(moved), to);
    }
    /** 주소와 상관없이 지금 보이는 화면만 보고 정한다 */
    private ScreenAccess.Kind shown() {
        if (lastStatus == 401 || lastStatus == 403) return ScreenAccess.Kind.DENIED;
        if (missingScreen()) return ScreenAccess.Kind.MISSING;
        if (saysDenied()) return ScreenAccess.Kind.DENIED;
        return lastStatus >= 500 || emptyScreen() ? ScreenAccess.Kind.FAILED : ScreenAccess.Kind.OPEN;
    }
    private String why(boolean moved) { return lastStatus >= 500 ? "서버 오류 (" + lastStatus + ")" : moved && !emptyScreen() ? "다른 화면으로 넘어감" : "내용 없음"; }
    /** 결과를 적는다. 다른 화면으로 넘어갔으면 도착한 화면도 연 것이다 */
    private ScreenAccess.Look note(String url) {
        ScreenAccess.Look l = look(url);
        ScreenAccess.add(sum, ScreenAccess.of(url), l);
        if (l.to() != null && leftTo == null) { ScreenAccess.Kind k = shown(); ScreenAccess.add(sum, ScreenAccess.of(page.url()), new ScreenAccess.Look(page.url(), k, k == ScreenAccess.Kind.FAILED ? why(false) : null, null)); }
        return l;
    }
    private void noteMissing(String url, String key) { notFound.add(key); ScreenAccess.add(sum, ScreenAccess.of(url), new ScreenAccess.Look(url, ScreenAccess.Kind.MISSING, null, null)); }

    /** 크롤이 끝난 뒤, 이 역할로 아직 열지 않은 화면을 열어 판정하고 찍는다. 누르거나 입력하지 않는다. before 에 결과를 더한다 */
    void openRest(Browser browser, Summary before, Map<String, List<String>> rest) {
        sum = before; screens.putAll(before.screens); notFound.addAll(before.notFound); visited.addAll(before.pagesVisited);
        if (before.blank != null) blank = before.blank;
        String fail = begin(browser) ? null : "다시 로그인하지 못함"; int n = 0;
        if (fail != null) sum.reason = null; // 크롤 때의 로그인은 성공했다
        judging = true;
        for (var e : rest.entrySet()) for (String url : e.getValue()) {
            if (fail == null && System.currentTimeMillis() - t0 > REST_MINUTES * 60000L) fail = "시간이 모자라 열지 못함";
            if (fail != null) { ScreenAccess.add(sum, e.getKey(), new ScreenAccess.Look(url, ScreenAccess.Kind.FAILED, fail, null)); break; }
            String key = pageKey(url); visited.add(key);
            if (unsafe(url) == null) { goTo(url); n++; }
            ScreenAccess.Look l = note(url);
            if (l.to() == null && (l.kind() == ScreenAccess.Kind.OPEN || l.kind() == ScreenAccess.Kind.DENIED || l.kind() == ScreenAccess.Kind.LOGIN || l.kind() == ScreenAccess.Kind.MISSING)) {
                if (l.kind() == ScreenAccess.Kind.OPEN) screens.remove(key); // 막힌 주소에서 찍어 둔 것이 있으면 열린 화면으로 바꾼다
                capture(key);
                if (l.kind() == ScreenAccess.Kind.OPEN) noteLinks();
            }
            log("[crawl:" + role.name + "] 진입 판정: " + e.getKey() + " → " + l.kind());
            if (l.kind() == ScreenAccess.Kind.OPEN || l.kind() == ScreenAccess.Kind.LOGIN || l.kind() == ScreenAccess.Kind.BLOCKED) break;
        }
        sum.screens = screens; sum.notFound = new ArrayList<>(notFound); sum.pagesVisited = new ArrayList<>(visited);
        sink.forEach(x -> x.forced = true);
        log("[crawl:" + role.name + "] 안 열어 본 화면 " + rest.size() + "개 판정, 주소 " + n + "개를 엶");
        Har.close(context);
    }
    /** 역할마다 남은 화면을 여는 데 쓰는 시간 상한 */
    static final int REST_MINUTES = 5;
    /** 처음 연 글이 지워져 있던 화면은 같은 모양의 다른 주소로 다시 찍어 본다 */
    private void missingShots() {
        for (String k : List.copyOf(notFound)) for (String u : siblings.getOrDefault(k, Set.of()).stream().limit(4).toList()) {
            if (!k.contains("{") || deniedUrl(u) || screens.containsKey(k)) break;
            goTo(u); note(u); if (pageKey(page.url()).equals(k)) capture(k);
        }
    }
    private void noteSib(String l) { ok(() -> { Set<String> s = siblings.computeIfAbsent(pageKey(l), k -> new LinkedHashSet<>()); if (s.size() < 6) s.add(l); }); }
    private void enqueueLinks(boolean dedupe) { boolean again = revisits.getOrDefault(state.page, 0) > 0; for (String l : links()) { noteSib(l); if (again) offerNew(l); else known.add(l); if (!visited.contains(pageKey(l)) && !(dedupe && queue.contains(l))) queue.add(l); } }

    private Deferred defer(Item it, String here, String kind, List<String> prelude, boolean self) {
        Deferred d = new Deferred(); d.url = here; d.page = state.page; d.sig = it.sig; d.text = it.text; d.y = it.y; d.inHeader = it.inHeader; d.ctx = it.ctx; d.kind = kind; d.prelude = prelude; d.selfDestroy = self;
        deferred.add(d); return d;
    }
    @SafeVarargs private static List<String> cat(List<String>... ls) { List<String> o = new ArrayList<>(); for (var l : ls) o.addAll(l); return o; }

    /** 위험 버튼 모의 실행: 쓰기 요청을 보류한 상태로 눌러 본다. 서버 데이터는 그대로지만 삭제 API 의 METHOD, URL, 본문이 기록된다 */
    private boolean dryRun(String here, Item it, String openerSig, boolean fresh) {
        if (!cfg.crawl.dryRunDanger || outOfBudget()) return false;
        String k = (it.inHeader ? "HEADER" : state.page) + "|dry|" + kindOf(it);
        if (clicked.contains(k) || dryFails.getOrDefault(k, 0) >= 3) return false;
        actions++; dryRuns++;
        int held0 = state.held, sink0 = sink.size();
        List<Cookie> cookies = null; Object web = null; boolean saved = false;
        try {
            if (openerSig != null) {
                if (!fresh) { goTo(here); restoreTrail(); }
                Item op = locate(openerSig);
                if (op == null) return false;
                click(op, 2000); settle(page, 1200); expandDialog();
            }
            Item loc = locate(it.sig);
            if (loc == null) for (String t : revealerOf(it.sig)) { // 화면을 다시 불러오며 닫힌 메뉴를 바깥부터 다시 연다
                Item op = locate(t);
                if (op == null) break;
                click(op, 2000); settle(page, 1200);
                loc = locate(it.sig);
                if (loc != null) break;
            }
            if (loc == null) { dryFails.merge(k, 1, Integer::sum); return false; }
            clicked.add(k); dryDone.add(it.sig);
            cookies = or(context::cookies, null); web = or(() -> page.evaluate(js("saveWeb")), null); saved = true; // 브라우저 저장소만 지우는 로그아웃 대비
            state.hold = state.dryRun = state.allowDanger = true; state.holdDanger = danger(it.text);
            state.action = "dryrun:" + it.text;
            click(loc, 2500);
            settle(page, 1500);
            Locator dlg = topDialog();
            if (cnt(dlg) > 0 && cnt(dlg.locator("input[type=password]")) == 0) fillDialog(dlg);
            sleep(page, 300);
            // 다른 화면으로 이동했으면 위험 동작이 아니라 화면 링크다
            String now = page.url();
            if (!selfDestroy(it.text)) moved(here, it.text);
            if (!selfDestroy(it.text) && !now.equals(here) && inScope(now, cfg.scope) && !visited.contains(pageKey(now)) && !queue.contains(now)) queue.add(now);
        } finally {
            state.hold = state.holdDanger = state.dryRun = state.allowDanger = state.inDialog = false;
            if (saved) {
                final List<Cookie> cs = cookies; final Object w = web;
                if (cs != null) { ok(context::clearCookies); ok(() -> context.addCookies(cs)); }
                if (w != null) ok(() -> page.evaluate(js("restoreWeb"), w));
            }
            List<String> api = sink.subList(sink0, sink.size()).stream().filter(Exchange::isHeld).map(x -> apiKey(x.method, x.url)).distinct().toList();
            if (!api.isEmpty()) for (Deferred d : deferred) if (Objects.equals(d.page, state.page) && d.sig != null && kindOf(d.sig, d.ctx, d.inHeader).equals(kindOf(it))) { d.api = api; break; }
            if (state.held > held0) log("[crawl:" + role.name + "] 모의 실행 '" + it.text + "' → 보류한 쓰기 요청 " + (state.held - held0) + "건");
            goTo(here); restoreTrail();
        }
        return true;
    }
    private Item locate(String sig) { Item f = find(marks(), sig); return f != null && cnt(el(f.sig)) > 0 ? f : null; }

    private Item lastClick; private int lastHeldDel; private List<String> lastTrail;
    /** 방금 누른 버튼 때문에 DELETE 가 보류됐으면 그 버튼을 위험 버튼으로 학습한다 */
    private void learnFrom(String here) {
        Item it = lastClick; lastClick = null;
        if (it == null || state.heldDelete <= lastHeldDel || it.text.isEmpty()) return;
        cfg.learnedDanger.add(low(it.text)); learned++;
        if (deferredSeen.add(state.page + "|" + kindOf(it))) { Deferred d = defer(it, here, "delete", lastTrail, false); d.ctx = null; d.learned = true; }
        log("[crawl:" + role.name + "] '" + it.text + "' 를 누르니 DELETE 요청 → 위험 버튼으로 학습 (요청은 보류, 삭제 단계에서 실행)");
    }
    private String kindName(Item it) { return consume(it.text) && !danger(it.text) ? "consume" : "delete"; }

    private void visit(String url, String key) {
        goTo(url);
        final String here = page.url();
        if (!isHttp(here)) { note(url); return; }
        U hu = U.of(here);
        if (has(HASH_ROUTE, hu.hash)) { hashRouting = true; hashPrefix = hu.hash.startsWith("#!") ? "#!" : "#"; }
        String root = U.of(cfg.target).pathname;
        if (lastDoc != null && hu.pathname.equals(root) && shellDoc == null) shellDoc = lastDoc;
        if (hashRouting && shellDoc != null && shellDoc.equals(lastDoc) && !hu.pathname.equals(root) && !hu.pathname.equals(root.replaceFirst("/\\z", ""))) { // 없는 경로에 첫 화면을 대신 준 것
            shellSkips++; noteMissing(url, key);
            String h = U.of(root + hashPrefix + hu.pathname, cfg.target).href(), hk = pageKey(h);
            if (!visited.contains(hk) && hashSeeds.add(hk)) seedQueue.add(h);
            log("[crawl:" + role.name + "] SPA 껍데기 경로 → 해시 주소로 다시 시도: " + hu.pathname);
            return;
        }
        if (hashSeeds.contains(key) && baselineScreen(url)) { shellSkips++; noteMissing(url, key); log("[crawl:" + role.name + "] 없는 화면(기준선과 같음) 건너뜀: " + key); return; }
        ScreenAccess.Kind opened = note(url).kind();
        visited.add(pageKey(here));
        state.page = pageKey(here);
        log("[crawl:" + role.name + "] page " + visited.size() + ": " + state.page + " (actions=" + actions + ", api=" + count + (state.held > 0 ? ", 보류=" + state.held : "") + ")");
        Progress.role(role.name, Map.of("pages", visited.size(), "actions", actions, "api", count, "held", state.held, "page", state.page, "seconds", (System.currentTimeMillis() - t0) / 1000,
                "budget", Map.of("pages", cfg.crawl.maxPagesPerRole, "actions", cfg.crawl.maxActionsPerRole, "minutes", cfg.crawl.maxMinutesPerRole)));
        state.pageWrites = 0;
        known.add(here); capture(state.page);
        if (opened != ScreenAccess.Kind.MISSING && opened != ScreenAccess.Kind.FAILED) noteLinks();
        enqueueLinks(false);
        trail = new ArrayList<>();

        pageForms(here);
        pageFiles(here);
        ok(() -> page.evaluate(js("radios"))); // 폼 밖 라디오: 그룹마다 첫 선택지를 골라 '선택해야 켜지는 버튼'을 활성화
        pageSelects(here);
        pageDrop(here);
        // 검색 폼이나 필터를 건드렸으면 화면을 다시 불러 원래 목록으로 되돌린다
        if ((state.needReset || !Guard.who(context).limited.isEmpty()) && !state.filesStaged && page.url().equals(here)) goTo(here);
        state.needReset = state.filesStaged = false;

        clickLoop(here);
        learnFrom(here);
        // 생성 후 재방문: 무언가 만들어졌으면 한 번 더 돌면서 새로 생긴 버튼을 누른다
        if (cfg.crawl.revisitAfterWrite > 0 && state.pageWrites > 0 && revisits.getOrDefault(state.page, 0) < cfg.crawl.revisitAfterWrite && revisitTotal < cfg.crawl.maxRevisits && !outOfBudget()) {
            revisits.merge(state.page, 1, Integer::sum); revisitTotal++;
            for (var m : List.of(toggles, openers)) for (String s : m.getOrDefault(state.page, Set.of())) { clicked.remove(state.page + "|" + s); classCount.put(state.page + "|" + classOf(s), 0); }
            visited.remove(key); visited.remove(state.page);
            queue.addFirst(here);
            log("[crawl:" + role.name + "] 생성 후 재방문 예약: " + state.page + " (쓰기 성공 " + state.pageWrites + "건, " + revisits.get(state.page) + "번째)");
        }
    }
    private static final Map<String, String> FILES = new java.util.concurrent.ConcurrentHashMap<>();
    /** 윈도우는 대소문자를 가리지 않는다. 이미 다른 화면이 쓴 이름이면 번호를 붙인다 */
    static String fileFor(Path dir, String key, String name) {
        for (int i = 1; ; i++) {
            String n = i == 1 ? name : name + "-" + i, old = FILES.putIfAbsent(dir.resolve(n).toString().toLowerCase(Locale.ROOT), key);
            if (old == null || old.equals(key)) return n;
        }
    }
    /** 캡처 파일의 이름. 화면 주소에 든 비밀번호는 먼저 가린다. 이름에 남으면 결과 파일에 적은 경로와도 달라진다 */
    static String shotName(String key) { return Mask.text(key).replaceAll("[^A-Za-z0-9_{}-]+", "_").replaceAll("^_+|_+\\z", ""); }
    static void shot(Page page, Cfg cfg, Map<String, String> screens, String role, String key, String base) {
        ok(() -> {
            Path dir = cfg.out.resolve("screens").resolve(role);
            try { Files.createDirectories(dir); } catch (Exception e) { throw new RuntimeException(e); }
            String name = fileFor(dir, key, base.isEmpty() ? "root" : base);
            Path png = dir.resolve(name + ".png"), thumb = dir.resolve(thumbOf(name + ".png"));
            // 화면을 내려야 불러오는 그림을 바로 불러오게 한다. 직접 내리면 끝없이 늘어나는 목록이 있다
            if (or(() -> ((Number) page.evaluate("() => { const l = [...document.images].filter((i) => i.loading === 'lazy'); l.forEach((i) => { i.loading = 'eager'; }); return l.length; }")).intValue(), 0) > 0) still(page, LAZY_MS);
            int h = or(() -> ((Number) page.evaluate("() => Math.max(document.documentElement.scrollHeight, document.body ? document.body.scrollHeight : 0)")).intValue(), VIEW_H);
            page.screenshot(new Page.ScreenshotOptions().setPath(png).setType(ScreenshotType.PNG).setAnimations(ScreenshotAnimations.DISABLED).setFullPage(true).setClip(0, 0, VIEW_W, Math.max(VIEW_H, Math.min(h, MAX_SHOT))));
            screens.put(key, "screens/" + role + "/" + png.getFileName());
            try { Files.deleteIfExists(thumb); shrink(png, thumb); } // 다시 찍을 때 앞의 작은 사진이 남지 않게 먼저 지운다
            catch (Exception | LinkageError e) { log("[crawl:" + role + "] 작은 사진을 만들지 못해 원본만 남김: " + key + " (" + e + ")"); }
        });
    }
    /** 브라우저가 한 번에 그릴 수 있는 높이. 더 길면 같은 부분이 되풀이되어 찍힌다 */
    static final int MAX_SHOT = 16000, THUMB_W = 344, THUMB_H = 215;
    /** 작은 사진의 경로. 결과 파일에는 원본만 적고, 읽는 쪽이 같은 규칙으로 찾는다 (VIEW-005) */
    static String thumbOf(String file) { return file.replaceFirst("\\.[^./]+\\z", "") + "_thumb.jpg"; }
    /** 처음 보이는 창만큼(윗부분)만 읽어 줄인다 */
    private static void shrink(Path png, Path to) throws java.io.IOException {
        java.awt.image.BufferedImage top, out = new java.awt.image.BufferedImage(THUMB_W, THUMB_H, java.awt.image.BufferedImage.TYPE_INT_RGB);
        try (var in = new javax.imageio.stream.FileImageInputStream(png.toFile())) {
            var r = javax.imageio.ImageIO.getImageReadersByFormatName("png").next();
            try { r.setInput(in, true, true); var p = r.getDefaultReadParam(); p.setSourceRegion(new java.awt.Rectangle(VIEW_W, VIEW_H)); top = r.read(0, p); } finally { r.dispose(); }
        }
        var g = out.createGraphics();
        g.drawImage(top.getScaledInstance(THUMB_W, THUMB_H, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, java.awt.Color.WHITE, null); g.dispose();
        if (!javax.imageio.ImageIO.write(out, "jpg", to.toFile())) throw new java.io.IOException("JPG 로 쓸 수 없음");
    }

    private void pageForms(String here) {
        int n = Math.min(cnt(forms()), 5);
        for (int i = 0; i < n && !outOfBudget(); i++) {
            Locator f = forms().nth(i); // 화면을 다시 불렀으면 표시가 사라지므로 매번 다시 찾는다
            String sig = formSig(f), k = state.page + "|form|" + sig;
            if (clicked.contains(k) || repeatedGroup(f, sig)) continue;
            clicked.add(k); actions++;
            int w0 = state.writes.size();
            fillAndSubmit(f);
            if (state.writes.size() == w0) state.needReset = true; // 쓰기 없이 끝난 폼 = 검색, 필터
            if (!page.url().equals(here)) { moved(here, acted()); landed(w0); goTo(here); }
        }
    }
    /** 폼 밖에 숨어 있는 파일 입력칸 (프로필 사진처럼 고르면 바로 올라가는 것) */
    private void pageFiles(String here) {
        String k = state.page + "|files";
        if (clicked.contains(k) || outOfBudget()) return;
        clicked.add(k);
        if (state.needReset && page.url().equals(here)) { goTo(here); state.needReset = false; }
        state.action = "file-input";
        Set<String> before = sigs();
        int nf = fillFiles(page.locator("body"));
        if (nf == 0) return;
        actions++; fileHits += nf; state.filesStaged = true;
        settle(page);
        Item commit = marks().stream().filter(i -> !before.contains(i.sig) && has(cfg.SUBMIT, i.text) && !has(cfg.CANCEL, i.text) && !denied(i.text)).findFirst().orElse(null);
        if (commit != null) { // 파일을 고르면 새로 나타나는 '올리기' 버튼을 바로 누른다
            state.action = "file-commit:" + commit.text;
            click(commit, 2500); settle(page);
            Locator cd = topDialog();
            if (cnt(cd) > 0) { fillDialog(cd); press("Escape"); }
            state.filesStaged = false;
        }
        Locator d = topDialog();
        if (cnt(d) > 0) { fillAndSubmit(d); press("Escape"); }
        if (!page.url().equals(here)) goTo(here);
    }
    /** 폼 밖 select: 목록 행 안의 것은 바꾸면 바로 저장되므로 마지막 단계로 미루고, 행 밖의 것(필터, 정렬)은 지금 바꿔 본다 */
    private void pageSelects(String here) {
        List<?> sels = or(() -> (List<?>) page.evaluate(js("selects")), List.of());
        for (Object o : sels.subList(0, Math.min(4, sels.size()))) {
            int idx = ((Number) ((Map<?, ?>) o).get("i")).intValue();
            if (truthy(((Map<?, ?>) o).get("inRow"))) {
                if (deferredSeen.add(state.page + "|select-row")) { Deferred d = new Deferred(); d.url = here; d.page = state.page; d.sig = "SELECT|" + idx; d.text = "select"; d.kind = "select"; d.selIndex = idx; d.prelude = new ArrayList<>(trail); deferred.add(d); }
            } else if (!clicked.contains(state.page + "|sel|" + idx) && !outOfBudget()) {
                clicked.add(state.page + "|sel|" + idx); actions++;
                state.action = "select-filter"; state.needReset = true;
                Locator loc = page.locator("[data-am-sel=\"" + idx + "\"]").first();
                int n = cnt(loc.locator("option"));
                ok(() -> loc.selectOption(new SelectOption().setIndex(n - 1), new Locator.SelectOptionOptions().setTimeout(1500)));
                settle(page, 1500);
                if (!page.url().equals(here)) goTo(here);
            }
        }
    }
    private void pageDrop(String here) {
        String k = state.page + "|drop";
        if (clicked.contains(k) || outOfBudget()) return;
        clicked.add(k);
        if (!or(() -> (Boolean) page.evaluate(js("dropFind")), false)) return;
        actions++; state.action = "file-drop";
        ok(() -> page.locator("[data-am-drop]").first().evaluate(js("dropFile")));
        settle(page);
        if (!page.url().equals(here)) goTo(here);
    }

    private void clickLoop(String here) {
        int perPage = 0; boolean hoverDone = false;
        sum.unclicked.removeIf(u -> u.page().equals(state.page)); // 다시 온 화면은 새로 센다
        while (!outOfBudget() && perPage < cfg.crawl.maxClicksPerPage) {
            learnFrom(here);
            List<Item> items = marks();
            List<Item> pending = new ArrayList<>();
            for (Item it : items) if (headerOwned.contains(it.sig)) it.inHeader = true;
            for (Item it : items) // 위험 버튼은 누르지 않고 기록만 해 둔다
                if ((dangerItem(it) || !it.popup && deferConsume && consume(it.text)) && deferredSeen.add(state.page + "|" + kindOf(it))) { defer(it, here, kindName(it), cat(trail, revealerOf(it.sig)), selfDestroy(it.text)); pending.add(it); }
            if (!pending.isEmpty() && cfg.crawl.dryRunDanger) { for (Item it : pending) dryRun(here, it, null, false); continue; }

            Set<String> visible = items.stream().map(i -> i.sig).collect(Collectors.toSet());
            for (var e : headerReveals.entrySet()) { // 메뉴가 드러낸 항목이 남았는데 닫혀 있으면 그 메뉴 버튼을 다시 누를 수 있게 한다
                String t = e.getKey(); List<String> left = pendingIn(t);
                if (left.isEmpty() || !isClicked(t) || !visible.contains(t) || e.getValue().stream().anyMatch(s -> visible.contains(s) && (left.contains(s) || !pendingIn(s).isEmpty()))) continue;
                int[] ro = headerReopen.computeIfAbsent(t, x -> new int[]{0, Integer.MAX_VALUE});
                if (left.size() < ro[1]) { ro[0] = 0; ro[1] = left.size(); }
                if (ro[0] >= 8) continue;
                ro[0]++;
                for (String sc : List.of("HEADER", state.page)) { clicked.remove(sc + "|" + t); classCount.put(sc + "|" + classOf(t), 0); }
            }
            final Menu menu = openHeader;
            java.util.function.Predicate<Item> inMenu = it -> menu != null && menu.set.contains(it.sig);
            List<Item> ordered = new ArrayList<>(items); // 방금 펼친 하위 메뉴 → 열린 메뉴 → 본문 → 나가기 버튼
            ordered.sort(Comparator.comparingInt(it -> menu != null && menu.inner.contains(it.sig) ? -1 : inMenu.test(it) ? 0 : has(cfg.EXIT, it.text) ? 2 : 1));
            Item next = ordered.stream().filter(it -> toClick(it, inMenu.test(it))).findFirst().orElse(null);
            if (next == null && !hoverDone) { hoverDone = true; next = hover(items); }
            if (next == null) return;
            if (openHeader != null && !next.sig.equals(openHeader.t) && !openHeader.set.contains(next.sig)) { // 열린 메뉴 밖을 누르면 첫 클릭은 메뉴 닫기로만 먹힌다 → 먼저 닫는다
                press("Escape"); sleep(page, 200);
                Set<String> vis = sigs();
                if (openHeader.set.stream().anyMatch(vis::contains)) { clickEl(el(openHeader.t), false, 1500); sleep(page, 250); marks(); }
                openHeader = null;
            }
            String sc = next.inHeader ? "HEADER" : state.page;
            clicked.add(sc + "|" + next.sig);
            classCount.merge(sc + "|" + classOf(next.sig), 1, Integer::sum);
            if (next.tpl != null && !next.tpl.isEmpty()) classCount.merge(sc + "|tpl|" + next.tpl, 1, Integer::sum);
            perPage++; actions++;
            String before = domSig(); int pop0 = popupLayers(), writes0 = state.writes.size(), w0 = writes0 + state.held;
            lastClick = next; lastHeldDel = state.heldDelete; lastTrail = new ArrayList<>(trail);
            String label = labelOf(next);
            state.action = (next.inForm && next.type.equals("submit") ? "submit:" : "click:") + label; // 폼의 제출 버튼은 클릭이 아니라 제출이다
            if (DEBUG) log("[debug] click " + next.sig + " (trail=" + trail.size() + ")");
            click(next, 2500);
            settle(page);
            String after = page.url();
            if (!after.equals(here)) {
                moved(here, label);
                if (inScope(after, cfg.scope) && !visited.contains(pageKey(after))) queue.add(after);
                landed(writes0);
                goTo(here); state.page = pageKey(here); restoreTrail();
                continue;
            }
            noteLinks(); enqueueLinks(true);
            if (!next.popup && domSig().equals(before)) continue;
            Locator dialog = topDialog();
            if (cnt(dialog) > 0) dialogOpened(here, next, dialog); else inlineChanged(here, next, label, visible, pop0, w0);
        }
        // 한도에 걸려 누르지 못한 요소를 남긴다 (3.9.4). 메뉴는 화면마다 나오므로 한 번만 적는다
        String l = limit(), why = Missing.reason(l == null ? "actions" : l);
        for (Item it : marks()) if (toClick(it, false) && (!it.inHeader || leftMenus.add(it.sig))) sum.unclicked.add(new Missing.Unclicked(role.name, state.page, labelOf(it), why));
    }
    private final Set<String> leftMenus = new HashSet<>();
    private static String labelOf(Item it) { return it.text.isEmpty() ? it.sig.split("\\|")[0] : it.text; }
    /** 아직 누르지 않았고 눌러 볼 요소인지 */
    private boolean toClick(Item it, boolean inMenu) {
        String sc = it.inHeader ? "HEADER" : state.page; // 헤더와 사이드바는 사이트 전체에서 한 번만
        if (!inMenu && it.tplN >= 8 && classCount.getOrDefault(sc + "|tpl|" + it.tpl, 0) >= cfg.crawl.maxSameTemplate) return false; // 같은 틀이 많은 목록은 표본만
        return !clicked.contains(sc + "|" + it.sig) && classCount.getOrDefault(sc + "|" + classOf(it.sig), 0) < cfg.crawl.maxSameKind && !dangerItem(it) && !(!it.popup && deferConsume && consume(it.text));
    }
    /** 더 누를 게 없으면 목록 행에 마우스를 올려 숨은 메뉴를 드러낸다 */
    private Item hover(List<Item> items) {
        Set<String> before = items.stream().map(i -> i.sig).collect(Collectors.toSet()), cls = new HashSet<>();
        Locator rows = page.locator(ROWLIKE);
        int n = Math.min(cnt(rows), 40);
        for (int i = 0; i < n && cls.size() < 6; i++) {
            Locator r = rows.nth(i);
            if (!cls.add(or(() -> (String) r.evaluate("(e) => e.tagName + '.' + e.className"), ""))) continue;
            ok(() -> r.hover(new Locator.HoverOptions().setTimeout(800)));
            sleep(page, 150);
            for (Item it : marks()) if (!before.contains(it.sig) && !clicked.contains(state.page + "|" + it.sig) && !danger(it.text) && !(deferConsume && consume(it.text))) { hoverHits++; return it; }
        }
        return null;
    }
    private void dialogOpened(String here, Item next, Locator dialog) {
        String dlgKey = classOf(next.sig) + "|" + classOf(formSig(dialog));
        Shared shared = sharedDlg.get(dlgKey);
        if (shared != null && shared.pages.size() >= 2 && !shared.pages.contains(state.page)) { press("Escape"); settle(page, 800); back(here); return; } // 어느 화면에나 떠 있는 위젯
        int dw0 = state.writes.size();
        expandDialog();
        List<Item> dlgDanger = new ArrayList<>(), tabs = new ArrayList<>(), other = new ArrayList<>();
        String IN = "e.closest('[role=dialog], .modal, [aria-modal=true]')";
        for (Item it : marks()) {
            String r0 = it.sig.split("\\|", -1)[1];
            boolean cons = consume(it.text), dang = danger(it.text);
            if (r0.equals("tab") || r0.equals("switch")) { // 모달 안의 탭은 나중에 하나씩 눌러 본다
                if (or(() -> (Boolean) el(it.sig).evaluate("(e) => !!" + IN + " && !(e.getAttribute('aria-selected') === 'true' || e.getAttribute('aria-checked') === 'true')"), false)) tabs.add(it);
            } else if (!it.text.isEmpty() && !has(cfg.SUBMIT, it.text) && !has(cfg.CANCEL, it.text) && !it.type.equals("submit") && !dang && !cons && other.size() < 4 && other.stream().noneMatch(o -> kindOf(o).equals(kindOf(it))) && cfg.crawl.dryRunDanger) {
                // 제출, 취소, 탭이 아닌 버튼도 쓰기 보류 상태로 한 번씩 눌러 본다
                if (or(() -> (Boolean) el(it.sig).evaluate("(e) => !!" + IN + " && !e.hasAttribute('aria-expanded')"), false) && !clicked.contains(state.page + "|dry|" + kindOf(it))) other.add(it);
            }
            if (!dang && !(deferConsume && cons)) continue;
            if (!or(() -> (Boolean) el(it.sig).evaluate("(e) => !!" + IN), false)) continue;
            if (deferredSeen.add(state.page + "|" + kindOf(it))) defer(it, here, kindName(it), cat(trail, revealerOf(next.sig), List.of(next.sig)), selfDestroy(it.text));
            if (!clicked.contains((it.inHeader ? "HEADER" : state.page) + "|dry|" + kindOf(it))) dlgDanger.add(it);
        }
        enqueueLinks(true);
        int pw0 = state.pageWrites;
        if (clicked.add(state.page + "|dialog|" + next.sig)) { actions++; fillDialog(dialog); moved(here, acted()); }
        String reqs = state.writes.subList(dw0, state.writes.size()).stream().map(w -> apiKey(w.method, w.url)).distinct().sorted().collect(Collectors.joining(","));
        if (!reqs.isEmpty()) { if (shared != null && shared.reqs.equals(reqs)) shared.pages.add(state.page); else sharedDlg.put(dlgKey, new Shared(reqs, new HashSet<>(Set.of(state.page)))); }
        press("Escape"); settle(page, 800);
        if (state.pageWrites > pw0 && !next.inHeader) { addTo(openers, state.page, next.sig); openerUrl.put(state.page, here); }
        back(here);
        for (Item tab : tabs.subList(0, Math.min(3, tabs.size()))) { // 모달을 다시 열고 → 탭 → 그 폼을 채워 제출
            String tk = state.page + "|dlgtab|" + classOf(next.sig) + "|" + classOf(tab.sig);
            if (clicked.contains(tk) || outOfBudget()) continue;
            clicked.add(tk); actions++;
            Item op = locate(next.sig);
            if (op == null) break;
            click(op, 2000); settle(page, 1200);
            Item tl = locate(tab.sig);
            if (tl == null) { press("Escape"); continue; }
            state.action = "tab:" + tab.text;
            click(tl, 2000); settle(page, 1200);
            Locator d2 = topDialog();
            if (cnt(d2) > 0) fillDialog(d2);
            press("Escape"); settle(page, 800);
            back(here);
        }
        if ((!dlgDanger.isEmpty() || !other.isEmpty()) && cfg.crawl.dryRunDanger) {
            learnFrom(here);
            boolean fresh = false;
            dlgDanger.addAll(other);
            for (Item it : dlgDanger) fresh = dryRun(here, it, next.sig, fresh) || fresh;
        }
    }
    /** 모달이 아닌 변화: 그 자리에서 열린 편집 폼, 인라인 편집, 헤더 메뉴, 탭 전환 */
    private void inlineChanged(String here, Item next, String label, Set<String> visible, int pop0, int w0) {
        int n = Math.min(cnt(forms()), 5); boolean submitted = false;
        for (int i = 0; i < n; i++) {
            Locator f = forms().nth(i); String sig = formSig(f), k = state.page + "|form|" + sig;
            if (clicked.contains(k) || repeatedGroup(f, sig)) continue;
            clicked.add(k); actions++; submitted = true;
            fillAndSubmit(f);
            if (!page.url().equals(here)) { moved(here, acted()); goTo(here); restoreTrail(); break; }
        }
        if (!submitted && page.url().equals(here)) {
            Locator foc = page.locator("input:focus, textarea:focus, [contenteditable=true]:focus").first();
            if (cnt(foc) > 0) { // 폼 없이 입력칸이 생기고 포커스가 갔으면 값을 바꿔 Enter
                String cur = or(foc::inputValue, "");
                state.action = "inline:" + label;
                ok(() -> foc.fill(cur.isEmpty() ? "apimapper-test" : cur.endsWith(" (수정)") ? cur : cur + " (수정)", fo(1500)));
                ok(() -> foc.press("Enter"));
                settle(page);
                submitted = true;
                back(here);
            }
        }
        if (submitted || !page.url().equals(here)) return;
        if (next.inHeader || next.popup || popupLayers() > pop0 && !isDialogOpen()) { // 잠깐 뜨는 겹침 요소는 복원 경로에 넣지 않는다
            Set<String> fresh = sigs(); fresh.removeAll(visible);
            if (fresh.isEmpty()) return;
            headerReveals.computeIfAbsent(next.sig, k -> new LinkedHashSet<>()).addAll(fresh);
            Set<String> all = new LinkedHashSet<>(openHeader != null && openHeader.set.contains(next.sig) ? openHeader.set : Set.of()); all.addAll(fresh);
            openHeader = new Menu(next.sig, all, fresh);
            if (next.inHeader) headerOwned.addAll(fresh);
        } else if (state.writes.size() + state.held <= w0) { // 쓰기를 낸 클릭은 화면 상태 전환이 아니라 동작이다
            trail.add(next.sig); if (trail.size() > 6) trail.remove(0);
            addTo(toggles, state.page, next.sig);
        }
    }
}
