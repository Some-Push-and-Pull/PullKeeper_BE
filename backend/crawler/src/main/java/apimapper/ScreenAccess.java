package apimapper;

import apimapper.Model.*;
import java.util.*;
import static apimapper.Util.*;

/**
 * 역할별 화면 진입 판정 (3.7.4). 화면을 열 때마다 적은 결과(Look)를 역할과 화면마다 한 줄로 합쳐 screen-access.json 을 만든다.
 * 화면은 ? 뒤를 뺀 경로 틀 하나로 센다 (DB 의 screens 와 같다)
 */
final class ScreenAccess {
    /** MISSING: 404 화면, MOVED: 로그인이 아닌 다른 화면으로 넘어감, FAILED: 뜨지 않음, BLOCKED: 막는 주소라 열지 않음 */
    enum Kind { OPEN, DENIED, LOGIN, MISSING, MOVED, FAILED, BLOCKED }
    /** 주소 하나를 연 결과. to: 넘어간 주소, form: 비로그인으로 열었을 때 비밀번호 칸이 있던 화면의 글 */
    record Look(String url, Kind kind, String reason, String to, Map<String, Integer> form) {
        Look(String url, Kind kind, String reason, String to) { this(url, kind, reason, to, null); }
        Look withForm(Map<String, Integer> f) { return new Look(url, kind, reason, to, f); }
    }

    /** 변수가 있는 화면에서 다른 역할이 연 주소를 몇 개까지 넣어 볼지 */
    static final int MAX_TRIES = 3;

    static String template(String pageKey) { String t = pageKey.replaceFirst("\\?[^#]*", ""); return t.isEmpty() ? "/" : t; }
    static String of(String url) { return template(Crawl.pageKey(url)); }
    static boolean same(String a, String b) { return a.replaceFirst("(?<=.)/\\z", "").equals(b.replaceFirst("(?<=.)/\\z", "")); }
    /** 주소에서 호스트를 뺀 부분 */
    static String path(String url) { U u = U.of(url); return u.pathname + u.search + u.hash; }

    /** 한 번이라도 열린 주소는 나중에 지워져 안 열려도 열린 것으로 둔다 */
    static void add(Summary s, String template, Look l) {
        Map<String, Look> m = s.looks.computeIfAbsent(template, k -> new LinkedHashMap<>());
        if (!m.containsKey(l.url) || m.get(l.url).kind != Kind.OPEN) m.put(l.url, l);
    }
    /** 비로그인이 본 것이 로그인 화면이면 LOGIN 으로 바꾼다. 로그인 화면은 다른 계정이 로그인할 때 찾은 것이다 */
    static Look asLogin(Look l, Cfg cfg) {
        if (l.kind != Kind.OPEN && l.kind != Kind.MISSING && l.kind != Kind.MOVED) return l;
        // 첫 화면에서 로그인하는 웹은 없는 주소도 첫 화면으로 보낼 수 있어, 주소만으로는 로그인 화면으로 보지 않는다
        boolean moved = l.to != null && l.to.startsWith("/") && cfg.loginPages.stream().anyMatch(p -> !same(of(p.url()), of(cfg.target)) && same(of(p.url()), of(U.of(l.to, l.url).href())));
        boolean form = l.form != null && !Crawl.low(path(l.url)).contains(Crawl.low(Auth.marker(cfg))) && cfg.loginPages.stream().noneMatch(p -> same(of(p.url()), of(l.url))) && cfg.loginPages.stream().anyMatch(p -> Crawl.alike(p.words(), l.form));
        return moved || form ? new Look(l.url, Kind.LOGIN, null, l.to, l.form) : l;
    }
    /** 크롤 중에는 로그인 화면을 아직 못 찾았을 수 있어, 모든 역할의 크롤이 끝난 뒤 한 번 더 본다 */
    static void asLogin(Summary s, Cfg cfg) { s.looks.values().forEach(m -> m.replaceAll((u, l) -> asLogin(l, cfg))); }
    private static Set<String> templates(Summary s) {
        Set<String> t = new LinkedHashSet<>();
        s.pagesVisited.forEach(p -> t.add(template(p))); s.screens.keySet().forEach(p -> t.add(template(p)));
        t.removeIf(x -> !x.startsWith("/")); // 가입 단계의 캡처 이름은 화면이 아니다
        return t;
    }

    /** 이 역할로 더 열어 볼 화면과 주소. 다른 역할에서 열린 주소를 앞에 둔다 */
    static Map<String, List<String>> rest(Summary me, List<Summary> all) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        Set<String> every = new TreeSet<>(Util::lc);
        all.stream().filter(s -> s.ok).forEach(s -> every.addAll(templates(s)));
        for (String t : every) {
            Map<String, Look> mine = me.looks.getOrDefault(t, Map.of());
            boolean variable = t.contains("{"), retry = mine.values().stream().allMatch(l -> l.kind == Kind.FAILED || variable && (l.kind == Kind.MISSING || l.kind == Kind.DENIED));
            if (!retry) continue;
            List<Look> seen = new ArrayList<>();
            all.stream().filter(s -> s != me).forEach(s -> seen.addAll(s.looks.getOrDefault(t, Map.of()).values()));
            seen.addAll(mine.values());
            seen.sort(Comparator.comparingInt((Look l) -> l.kind == Kind.OPEN ? 0 : 1).thenComparingInt(l -> l.url.contains("?") ? 1 : 0));
            List<String> urls = seen.stream().map(Look::url).distinct().filter(u -> !mine.containsKey(u) || mine.get(u).kind == Kind.FAILED).limit(variable ? MAX_TRIES : 1).toList();
            if (!urls.isEmpty()) out.put(t, urls);
        }
        return out;
    }

    /** 역할 × 화면마다 한 줄. 열어 본 역할 모두에서 404 인 화면은 뺀다. old: 이번에 돌지 않은 역할의 지난 결과 */
    static List<Access> rows(List<String> roles, List<Summary> crawls, List<Access> old) {
        Map<String, Summary> by = new LinkedHashMap<>();
        for (String r : roles) crawls.stream().filter(c -> r.equals(c.role)).findFirst().ifPresent(c -> by.put(r, c));
        Set<String> every = new TreeSet<>(Util::lc);
        crawls.stream().filter(c -> c.ok).forEach(c -> every.addAll(templates(c)));
        List<Access> out = new ArrayList<>();
        for (String t : every) {
            Map<String, List<Look>> looks = new LinkedHashMap<>();
            by.forEach((r, s) -> looks.put(r, looks(s, t)));
            List<Look> opened = looks.values().stream().flatMap(List::stream).filter(l -> l.kind != Kind.BLOCKED && l.kind != Kind.FAILED).toList();
            if (!opened.isEmpty() && opened.stream().allMatch(l -> l.kind == Kind.MISSING)) continue;
            Set<String> open = new HashSet<>(); opened.stream().filter(l -> l.kind == Kind.OPEN).forEach(l -> open.add(l.url));
            for (String r : roles) {
                Summary s = by.get(r);
                Access before = s != null && s.ok && s.looks.isEmpty() ? old.stream().filter(a -> r.equals(a.role) && t.equals(a.template)).findFirst().orElse(null) : null;
                out.add(before != null ? before : row(r, s, t, looks.getOrDefault(r, List.of()), open));
            }
        }
        return out;
    }
    /** 정리 단계에서 가짜 화면으로 보고 캡처를 지운 화면은 열린 것이 아니라 404 로 본다 */
    private static List<Look> looks(Summary s, String t) {
        List<Look> l = new ArrayList<>(s.looks.getOrDefault(t, Map.of()).values());
        boolean fake = s.notFound.stream().anyMatch(p -> template(p).equals(t)) && s.screens.keySet().stream().noneMatch(p -> template(p).equals(t));
        if (fake) l.replaceAll(x -> x.kind == Kind.OPEN ? new Look(x.url, Kind.MISSING, null, x.to) : x);
        return l;
    }
    private static Access row(String role, Summary s, String t, List<Look> looks, Set<String> open) {
        Access a = new Access(); a.role = role; a.template = t; a.access = "UNKNOWN";
        if (s == null || !s.ok) { a.reason = "로그인 실패"; return a; }
        String shot = s.screens.containsKey(t) ? t : s.screens.keySet().stream().filter(k -> template(k).equals(t)).findFirst().orElse(null);
        if (shot != null) { a.capture = s.screens.get(shot); a.capturedAt = s.shotAt.get(shot); }
        Look l = looks.stream().min(Comparator.comparing(Look::kind).thenComparingInt(x -> shot != null && shot.equals(Crawl.pageKey(x.url)) ? 0 : 1)).orElse(null); // Kind 의 순서가 앞설수록 먼저
        if (l == null) { a.reason = "이 역할로 열지 않음"; return a; }
        if (l.kind != Kind.BLOCKED) a.url = l.url;
        a.redirectTo = l.to;
        switch (l.kind) {
            case OPEN -> a.access = "ENTERED";
            case DENIED -> a.access = "DENIED";
            case LOGIN -> a.access = "LOGIN_REDIRECT";
            case MISSING -> {
                // 변수가 있는 화면의 404 는 없는 글일 수 있어, 다른 역할에서 열린 바로 그 주소가 404 일 때만 막힌 것으로 추정한다
                Look same = looks.stream().filter(x -> open.contains(x.url)).min(Comparator.comparing(Look::kind)).orElse(null);
                if (same != null && same.kind == Kind.MISSING) a.url = same.url;
                if (!open.isEmpty() && t.contains("{") && (same == null || same.kind != Kind.MISSING)) {
                    if (same != null) { a.url = same.url; a.redirectTo = same.to; }
                    a.reason = "다른 역할에서 열린 주소를 확인하지 못함" + (same == null || same.reason == null ? "" : ": " + same.reason);
                } else if (open.isEmpty()) a.reason = "404 화면이고, 열린 역할이 없어 접근 거부인지 알 수 없음"; else { a.access = "DENIED"; a.isEstimated = true; }
            }
            default -> a.reason = l.reason;
        }
        // 404 는 다른 역할에서 열린 주소일 때만 막힌 것이다. 아니면 그냥 없는 글일 수 있다
        if (!a.access.equals("UNKNOWN")) a.blockedUrls = looks.stream().filter(x -> x.kind == Kind.DENIED || x.kind == Kind.LOGIN || x.kind == Kind.MISSING && (open.contains(x.url) || a.isEstimated && x == l)).map(x -> path(x.url)).distinct().toList();
        return a;
    }
}
