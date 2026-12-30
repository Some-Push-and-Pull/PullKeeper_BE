package apimapper;

import apimapper.Model.*;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.SelectOption;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.*;
import static apimapper.Util.*;

/**
 * 크롤 중 미뤄 둔 버튼을 실제로 누르는 단계.
 * consume = 상태 변경(수락, 거절, 반려, 마감): 모든 권한 크롤 직후, 재검증 전
 * delete  = 삭제(삭제, 정지, 초기화 + 목록 행 안 select 변경): 재검증 후 맨 마지막
 */
final class Destructive extends Crawl {
    final boolean consume; final Set<String> answered; final List<String> childFirst; final String tag;
    /** answered: 실제 응답을 이미 받은 API(계정끼리 공유). childFirst: 하위 항목 삭제부터 누르는 앞 단계 (다른 계정만 누를 수 있는 삭제 목록) */
    Destructive(Cfg cfg, Cfg.Role role, List<Exchange> sink, boolean consume, Set<String> answered, List<String> childFirst) {
        super(cfg, role, sink); this.consume = consume; this.answered = answered; this.childFirst = childFirst; tag = consume ? "consume" : "destructive";
    }
    private boolean known(Deferred d) { return answered != null && d.api != null && !d.api.isEmpty() && answered.containsAll(d.api); }
    private boolean blocked(Deferred d) { return d.api.stream().anyMatch(k -> childFirst.stream().anyMatch(o -> !answered.contains(o) && o.startsWith(k + "/"))); }
    private static int depthOf(Deferred d) { return d.api.stream().mapToInt(k -> k.split("/", -1).length).max().orElse(0); }
    private boolean want(Deferred d) {
        if (childFirst != null) return d.kind.equals("delete") && d.api != null && !d.api.isEmpty() && d.api.stream().allMatch(k -> k.startsWith("DELETE ") && !has(rx("user|account|member"), k)) && !known(d) && !blocked(d);
        return consume == d.kind.equals("consume") && !has(PAY_TEXT, d.text); // 결제는 실행하지 않는다. 내용은 모의 실행에서 이미 기록했다
    }
    private boolean fits(Item it) { boolean dg = danger(it.text); return consume ? consume(it.text) && !dg : dg && !has(PAY_TEXT, it.text); }
    /** 누르면 데이터가 없어지는 버튼. DELETE 가 아니어도 도구가 만든 데이터에만 보낸다 */
    static final Pattern PURGE_TEXT = rx("삭제|제거|초기화|delete|remove|reset|destroy|purge|erase"), PAY_TEXT = rx("결제|환불|payment|purchase|refund|checkout|(?<![a-z])pay(?![a-z])");

    /** 글자가 조금 바뀐 같은 버튼 찾기 ('방금' → '8분 전'): 같은 태그이고 낱말이 60% 이상 겹치는 것 중 가장 비슷한 것 */
    static Item similar(List<Item> items, String sig, boolean lastWord) {
        String[] a = classOf(sig).split("\\|", -1); List<String> aw = words(a);
        Item best = null; double top = 0.6;
        for (Item it : items) {
            String[] b = classOf(it.sig).split("\\|", -1); List<String> bw = words(b);
            if (!a[0].equals(b[0]) || aw.isEmpty() || bw.isEmpty() || lastWord && !aw.get(aw.size() - 1).equals(bw.get(bw.size() - 1))) continue;
            double s = aw.stream().filter(bw::contains).count() / (double) Math.max(aw.size(), bw.size());
            if (s >= top && (best == null || s > top)) { best = it; top = s; }
        }
        return best;
    }
    private static List<String> words(String[] p) { return p.length < 3 ? List.of() : Arrays.stream(p[2].split("\\s+")).filter(w -> !w.isEmpty()).toList(); }

    private void record(Request req) {
        try {
            if (!Guard.apiScope(req.url(), cfg) || isAsset(req.url())) return;
            Response res = req.response();
            if (res == null || !apiLike(req, res, cfg.apiPrefix)) return;
            String body = bodyText(res);
            learn(req, res, body);
            state.reqCount++;
            if (!req.method().equals("GET")) {
                state.writes.add(new Write(req.method(), req.url(), res.status()));
                if (res.status() < 400 && answered != null) answered.add(apiKey(req.method(), req.url()));
            }
            sink.add(exchange(req, res, body));
        } catch (RuntimeException e) { /* */ }
    }

    private Item pick(List<Item> all, String cls, String ctx, Boolean inHeader, int skip) {
        // 구역 제목까지 같은 버튼을 먼저, 없으면 문구만 같은 버튼. 본문 버튼이면 글자가 같은 사이드바 버튼을 대신 누르지 않는다
        List<Item> same = all.stream().filter(it -> !(Boolean.FALSE.equals(inHeader) && it.inHeader) && classOf(it.sig).equals(cls)).toList();
        List<Item> near = ctx == null ? List.of() : same.stream().filter(it -> classOf(it.ctx == null ? "" : it.ctx).equals(classOf(ctx))).toList();
        List<Item> o = new ArrayList<>(near); same.stream().filter(it -> !near.contains(it)).forEach(o::add);
        if (!consume && o.size() > 1) { // 도구가 넣은 값이 보이는 행부터
            Map<String, Boolean> made = new HashMap<>();
            for (Item it : o.subList(0, Math.min(30, o.size()))) made.put(it.sig, or(() -> (Boolean) el(it.sig).evaluate("(e, q) => /apimapper/i.test((e.closest(q) || e).innerText || '')", ROWLIKE), false));
            o.sort(Comparator.comparing(it -> !made.getOrDefault(it.sig, false)));
        }
        return skip < o.size() ? o.get(skip) : null;
    }
    private boolean press(String url, String pageName, String cls, List<String> prelude, String ctx, Boolean inHeader, int skip) {
        state.page = pageName; state.action = "load";
        openFresh(page, url, 30000); settle(page, 4000);
        List<Item> items = marks();
        Item target = pick(items, cls, ctx, inHeader, skip);
        for (String sig : prelude) { // 바로 안 보이면 크롤 때 그 버튼이 보이기까지 누른 클릭을 다시 누른다
            if (target != null) break;
            Item same = find(items, sig);
            Item near = same != null ? null : similar(items, sig, false);
            Item go = same != null ? same : near;
            if (go == null) { items = marks(); continue; }
            state.action = tag + ":prelude";
            click(go, 2000); settle(page, 1500);
            items = marks();
            target = pick(items, cls, ctx, inHeader, skip);
        }
        if (target == null && skip == 0 && !consume) target = similar(items.stream().filter(it -> !selfDestroy(it.text) && !(Boolean.FALSE.equals(inHeader) && it.inHeader)).toList(), cls, true);
        if (target == null) return false;
        state.action = tag + ":" + target.text;
        Guard.Who who = Guard.who(context); who.purge = has(PURGE_TEXT, target.text);
        try { return pressed(target); } finally { who.purge = false; }
    }
    private boolean pressed(Item target) {
        click(target, 2500); settle(page);
        Locator dlg = topDialog();
        if (cnt(dlg) > 0 && cnt(dlg.locator("input[type=password]")) == 0) { // 확인 모달 (비밀번호를 묻는 모달은 건드리지 않음)
            state.allowDanger = true;
            ok(() -> fillDialog(dlg));
            state.allowDanger = false;
            super.press("Escape");
        }
        return true;
    }
    /** 목록 행 안 select(등급 등) 변경: 다른 값을 고르고, 확인창이 뜨면 확인, 아니면 같은 행의 저장 버튼 */
    private boolean pressSelect(Deferred d) {
        state.page = d.page; state.action = "load";
        open(page, d.url); settle(page, 4000);
        ok(() -> page.evaluate(js("markSelects")));
        Locator loc = page.locator("[data-am-sel=\"" + d.selIndex + "\"]").first();
        if (cnt(loc) == 0) return false;
        state.action = tag + ":select-change";
        int cur = or(() -> ((Number) loc.evaluate("(s) => s.selectedIndex")).intValue(), 0), n = or(() -> loc.locator("option").count(), 2);
        ok(() -> loc.selectOption(new SelectOption().setIndex(cur == n - 1 ? n - 2 : n - 1), new Locator.SelectOptionOptions().setTimeout(1500)));
        settle(page);
        Locator dlg = topDialog();
        if (cnt(dlg) > 0) {
            Locator tx = dlg.locator("textarea:visible, input[type=text]:visible");
            for (int i = 0; i < Math.min(cnt(tx), 3); i++) { int k = i; ok(() -> tx.nth(k).fill("apimapper 자동 진단", fo(1000))); }
            ok(() -> dlg.locator("button:visible").filter(new Locator.FilterOptions().setHasText(rx("확인|변경|저장|적용|네|예|ok|save|apply|confirm"))).last().click(co(2000)));
        } else {
            Locator b = loc.locator("xpath=ancestor::*[self::tr or self::li or @role=\"row\"][1]").locator("button:visible").filter(new Locator.FilterOptions().setHasText(rx("저장|변경|적용|확인|save|apply|update"))).first();
            if (cnt(b) > 0) ok(() -> b.click(co(2000)));
        }
        settle(page);
        return true;
    }

    int run(Browser browser, Summary c, int rotate) {
        List<Deferred> all = c.deferred;
        List<Deferred> todo = all.stream().filter(d -> !d.selfDestroy && want(d)).toList();
        if (todo.isEmpty()) return 0;
        context = Har.open(browser, cfg, role);
        Guard.Who who = scopeGuard(context, cfg); who.role = role; who.deletePhase = true; who.onBlocked = this::hold; who.onRedirect = this::holdRedirect; context.setDefaultTimeout(5000);
        state.action = tag; stamp();
        context.onRequestFinished(inTurn(context, this::record));
        page = Auth.login(context, cfg, role).page();
        page.onDialog(d -> ok(d::accept));
        Set<String> done = new HashSet<>();
        // 방문한 화면의 60% 이상(최소 5개)에 똑같이 있는 버튼은 사이트 전체에서 한 번만
        Map<String, Set<String>> per = new HashMap<>();
        for (Deferred d : todo) addTo(per, classOf(d.sig), d.page);
        double allPages = Math.max(c.pagesVisited.size(), all.stream().map(d -> d.page).distinct().count());
        java.util.function.BiFunction<String, Item, String> keyOf = (pg, it) -> per.getOrDefault(classOf(it.sig), Set.of()).size() >= Math.max(5, allPages * 0.6) ? "GLOBAL|" + classOf(it.sig) : pg + "|" + kindOf(it.sig, it.ctx, false);
        int n = 0;
        // 같은 화면 안에서는 아래쪽 버튼(행 삭제)부터, 위쪽 버튼(부모 삭제)은 마지막에
        List<String> order = todo.stream().map(d -> d.url).distinct().toList();
        List<Deferred> ord = new ArrayList<>(todo);
        ord.sort(Comparator.<Deferred>comparingInt(d -> order.indexOf(d.url)).thenComparingInt(d -> -(d.prelude == null ? 0 : d.prelude.size())).thenComparingDouble(d -> -d.y));
        if (consume && rotate > 0) { // '수락/거절'처럼 배타적인 버튼은 계정마다 다른 것부터 누른다
            Map<String, List<Deferred>> g = new LinkedHashMap<>();
            for (Deferred d : ord) g.computeIfAbsent(d.url + "|" + String.join(">", d.prelude), k -> new ArrayList<>()).add(d);
            ord = new ArrayList<>();
            for (var l : g.values()) { Collections.rotate(l, -(rotate % l.size())); ord.addAll(l); }
        }
        if (childFirst != null) ord.sort(Comparator.comparingInt(d -> -depthOf(d)));
        ord.sort(Comparator.comparingInt(d -> d.kind.equals("select") ? 1 : 0));
        for (Deferred d : ord) {
            Item as = new Item(); as.sig = d.sig; as.ctx = d.ctx;
            String k = d.kind.equals("select") ? d.page + "|select" : keyOf.apply(d.page, as);
            if (done.contains(k) || childFirst != null && known(d)) continue;
            done.add(k);
            if (known(d)) continue;
            if (d.kind.equals("select")) { if (pressSelect(d)) n++; continue; }
            int before = state.held;
            for (int skip = 0; skip < (consume ? 1 : 4); skip++) { // 삭제 요청이 안 나갔거나 원래 있던 데이터라 막혔으면 같은 종류의 다음 항목
                int held0 = state.held, writes0 = state.writes.size();
                if (!press(d.url, d.page, classOf(d.sig), d.prelude, d.ctx, d.inHeader, skip)) break;
                n++;
                if (known(d) || childFirst == null && (state.held == held0 || state.writes.size() > writes0)) break;
            }
            if (!consume && !known(d) && state.held > before) for (String u : cfg.owned.others(d.url, 3)) { // 이 화면의 것은 원래 있던 데이터라 막혔다. 도구가 만든 같은 종류의 화면에서 한 번 더
                if (press(u, d.page, classOf(d.sig), d.prelude, d.ctx, d.inHeader, 0)) n++;
                if (known(d)) break;
            }
        }
        // 2차: 누른 뒤 새로 생긴 버튼 (정지 → 정지 해제 등). 새로 생기는 게 없을 때까지 최대 3바퀴
        Map<String, String> urls = new LinkedHashMap<>(); todo.forEach(d -> urls.put(d.url, d.page));
        for (int round = 0; round < (childFirst != null ? 0 : 3); round++) {
            int fresh = 0;
            for (var u : urls.entrySet()) {
                openFresh(page, u.getKey(), 30000); settle(page, 4000);
                List<Item> items = marks(); items.sort(Comparator.comparingDouble(i -> -i.y));
                for (Item it : items) {
                    String k = keyOf.apply(u.getValue(), it);
                    if (done.contains(k) || !fits(it) || selfDestroy(it.text)) continue;
                    done.add(k); fresh++;
                    if (press(u.getKey(), u.getValue(), classOf(it.sig), List.of(), it.ctx == null ? null : it.ctx, null, 0)) n++;
                }
            }
            // 쓰기가 일어났던 모달을 다시 열어 그 사이 생긴 버튼(초대 수락 뒤의 '회수' 등)도 누른다
            if (round == 0) for (Opener o : c.openers) for (String ou : cat2(o.url, o.alts)) for (String os : o.sigs) for (int t = 0; t < 5; t++) {
                openFresh(page, ou, 30000); settle(page, 4000);
                marks();
                if (cnt(el(os)) == 0) break;
                clickEl(el(os), false, 2000); settle(page, 2000);
                Locator dlg = topDialog();
                if (cnt(dlg) == 0) break;
                List<Item> items = marks();
                List<?> in = or(() -> (List<?>) dlg.locator("[data-am]").evaluateAll("(els) => els.map((e) => e.getAttribute('data-am'))"), List.of());
                Item it = items.stream().filter(x -> in.contains(x.sig) && !selfDestroy(x.text) && !done.contains(keyOf.apply(o.page, x)) && fits(x)).findFirst().orElse(null);
                if (it == null) break;
                done.add(keyOf.apply(o.page, it)); fresh++;
                if (press(ou, o.page, classOf(it.sig), List.of(os), it.ctx, null, 0)) n++;
            }
            if (fresh == 0) break;
        }
        log("[" + tag + ":" + role.name + "] " + (consume ? "상태 변경" : "위험") + " 버튼 " + n + "개 실행");
        Har.close(context);
        return n;
    }
    private static List<String> cat2(String a, List<String> b) { List<String> o = new ArrayList<>(); o.add(a); if (b != null) o.addAll(b); return o; }
}
