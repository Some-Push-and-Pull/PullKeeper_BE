package apimapper;

import apimapper.Model.*;
import java.util.*;
import static apimapper.Util.*;

/** 화면 이동 관계 (3.5.3). 크롤 중에 모은 링크와 이동을 역할마다 합쳐 screen-edges.json 을 만든다 */
final class Edges {
    /** 이동 하나. link: 누르지 않고 화면에서 읽은 링크. 아니면 눌러서 실제로 도착한 주소 */
    record Move(String from, String to, String text, boolean link) {}
    /** 이 수보다 적은 화면에 있으면 메뉴로 보지 않는다 */
    static final int MENU_SCREENS = 3;

    static Move move(String from, String to, String text, boolean link) { return new Move(from, to, cut(text == null ? "" : text.replaceAll("\\s+", " ").trim(), 100), link); }

    /** 역할마다 이동을 합친다. rows: 이번 실행의 화면. old: 이번에 돌지 않은 역할의 지난 결과 */
    static List<Edge> rows(Cfg cfg, List<String> roles, List<Summary> crawls, List<Access> rows, List<Edge> old) {
        Set<String> screens = new HashSet<>(); rows.forEach(a -> screens.add(a.template));
        List<Edge> out = new ArrayList<>();
        for (String r : roles) {
            Summary s = crawls.stream().filter(c -> r.equals(c.role)).findFirst().orElse(null);
            if (s == null || s.ok && s.looks.isEmpty()) old.stream().filter(e -> r.equals(e.role) && screens.contains(e.from) && screens.contains(e.to)).forEach(out::add);
            else if (s.ok) out.addAll(role(cfg, s, screens));
        }
        return out;
    }

    private static Collection<Edge> role(Cfg cfg, Summary s, Set<String> screens) {
        Map<String, Set<String>> on = new HashMap<>();
        for (Move m : s.moves) if (m.link) on.computeIfAbsent(m.to + "\n" + m.text, k -> new HashSet<>()).add(ScreenAccess.of(m.from));
        Map<String, Edge> out = new LinkedHashMap<>();
        for (Move m : s.moves) {
            Edge e = arrive(cfg, s, m);
            if (e == null || !screens.contains(e.from) || !screens.contains(e.to) || ScreenAccess.same(e.from, e.to)) continue;
            int n = on.getOrDefault(m.to + "\n" + m.text, Set.of()).size();
            e.viaGlobalMenu = n >= MENU_SCREENS && n * 2 >= s.linkScreens.size();
            out.putIfAbsent(e.from + "\n" + e.to + "\n" + e.viaGlobalMenu + e.isRedirect, e);
        }
        return out.values();
    }

    /** 이 주소를 열었을 때의 판정으로 도착한 화면을 정한다. 404 이거나 범위 밖이면 null */
    private static Edge arrive(Cfg cfg, Summary s, Move m) {
        Edge e = new Edge(); e.role = s.role; e.from = ScreenAccess.of(m.from); e.fromUrl = m.from; e.text = m.text; e.toUrl = m.to;
        if (!m.link && login(cfg, m.to)) e.isRedirect = true;
        else {
            Map<String, ScreenAccess.Look> looks = s.looks.getOrDefault(ScreenAccess.of(m.to), Map.of());
            ScreenAccess.Look l = looks.containsKey(m.to) ? looks.get(m.to) : looks.values().stream().min(Comparator.comparing(ScreenAccess.Look::kind)).orElse(null);
            if (l != null && l.kind() == ScreenAccess.Kind.MISSING) return null;
            if (l != null && l.to() != null) {
                if (!l.to().startsWith("/")) return null; // 대상 웹 밖이나 제외 범위로 넘어가 멈춘 것
                e.toUrl = U.of(l.to(), l.url()).href();
            }
            e.isRedirect = l != null && (l.kind() == ScreenAccess.Kind.DENIED || l.kind() == ScreenAccess.Kind.LOGIN) || login(cfg, e.toUrl);
        }
        e.to = ScreenAccess.of(e.toUrl);
        return e;
    }
    /** 첫 화면에서 로그인하는 웹은 첫 화면으로 가는 이동이 모두 로그인으로 보이므로 뺀다 */
    private static boolean login(Cfg cfg, String url) {
        String t = ScreenAccess.of(url);
        return !ScreenAccess.same(t, ScreenAccess.of(cfg.target)) && cfg.loginPages.stream().anyMatch(p -> ScreenAccess.same(ScreenAccess.of(p.url()), t));
    }
}
