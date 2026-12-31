package apimapper;

import apimapper.Model.*;
import java.util.*;
import java.util.regex.*;
import static apimapper.Util.*;

/** 기록한 요청을 METHOD + 경로 템플릿으로 묶어 API 목록을 만들고, 아직 못 본 후보를 뽑는다 */
final class Normalize {
    static List<Endpoint> buildInventory(List<Exchange> xs) {
        Map<String, Endpoint> eps = new LinkedHashMap<>();
        for (Exchange x : xs) {
            U u = U.of(x.url);
            String key = endpointKey(x.method, x.url);
            Endpoint e = eps.computeIfAbsent(key, k -> { Endpoint n = new Endpoint(); n.key = k; n.method = x.method.toUpperCase(Locale.ROOT); n.template = templatePath(u.pathname); n.origin = u.origin(); return n; });
            u.params().forEach(p -> e.query.add(p[0]));
            Body b = parseBodyParams(x.postData, x.reqHeaders.get("content-type"));
            if (b.kind() != null) e.bodyKind = b.kind();
            e.body.addAll(b.keys());
            for (String h : x.reqHeaders.keySet()) if (h.toLowerCase(Locale.ROOT).startsWith("x-")) e.headers.add(h);
            e.responseKeys.addAll(jsonKeys(x.resBody));
            e.pages.computeIfAbsent(x.page == null || x.page.isEmpty() ? "?" : x.page, k -> new LinkedHashSet<>()).add(x.action);
            e.concreteUrls.add(x.url);
            ByRole r = e.byRole.computeIfAbsent(x.role, k -> new ByRole());
            r.count++; r.statuses.merge(String.valueOf(x.status), 1, Integer::sum); r.urls.add(x.url);
            // 보류(status 0) 샘플은 실제 응답 샘플이 오면 바꿔 끼운다
            long mine = e.samples.stream().filter(s -> x.role.equals(s.role)).count();
            if (mine >= 2 && x.status > 0) for (int i = 0; i < e.samples.size(); i++) if (x.role.equals(e.samples.get(i).role) && e.samples.get(i).status == 0) { e.samples.remove(i); mine--; break; }
            if (mine < 2) {
                Sample s = new Sample();
                s.role = x.role; s.page = x.page; s.action = x.action; s.url = x.url; s.method = x.method; s.reqHeaders = maskHeaders(x.reqHeaders); s.rawReqHeaders = x.reqHeaders; s.postData = x.postData;
                s.status = x.status; s.resHeaders = maskHeaders(x.resHeaders); s.resBody = x.resBody; s.blockReason = x.blockReason;
                s.ts = x.ts; s.timeMs = x.timeMs; s.resSizeBytes = x.resSizeBytes; s.resTruncated = x.resTruncated;
                e.samples.add(s);
            }
        }
        List<Endpoint> list = new ArrayList<>(eps.values());
        for (Endpoint e : list) {
            e.heldOnly = e.byRole.values().stream().allMatch(r -> r.statuses.keySet().stream().allMatch("0"::equals)); e.recordState = e.heldOnly ? "REQUEST_ONLY" : "FULL";
            e.responseKeys = e.responseKeys.stream().limit(80).toList(); e.concreteUrls = e.concreteUrls.stream().limit(20).toList();
            e.pages.replaceAll((k, v) -> v.stream().limit(8).toList());
            e.byRole.values().forEach(r -> { r.allUrls = r.urls; r.urls = new LinkedHashSet<>(r.urls.stream().limit(20).toList()); });
        }
        list.sort((a, b) -> { int c = lc(a.template, b.template); return c != 0 ? c : lc(a.method, b.method); });
        return list;
    }

    static String guessApiPrefix(List<Endpoint> inv) {
        Map<String, Integer> c = new LinkedHashMap<>();
        for (Endpoint e : inv) { String[] s = e.template.split("/"); if (s.length > 1 && !s[1].isEmpty()) c.merge(s[1], 1, Integer::sum); }
        return c.entrySet().stream().max(Map.Entry.comparingByValue()).filter(t -> (double) t.getValue() / inv.size() > 0.6).map(t -> "/" + t.getKey()).orElse("");
    }

    static List<Candidate> unobserved(List<Endpoint> inv, Discovered d, Katana k, String prefix) {
        Set<String> known = new HashSet<>();
        inv.stream().filter(e -> e.method.equals("GET")).forEach(e -> known.add(e.template)); // GET 으로 본 적 없으면 GET 존재 확인을 한다
        Map<String, Candidate> out = new LinkedHashMap<>();
        // 공개 문서의 주소는 API 인 것이 분명해 접두사와 비교하지 않는다
        for (PathCand c : d.candidates) if (c.kind.equals("api-doc")) add(out, known, c.path.replaceAll("\\{[^}]*\\}", "{id}"), "api-doc");
        if (prefix.isEmpty()) return new ArrayList<>(out.values());
        for (PathCand c : d.candidates) {
            if (c.kind.equals("route") || c.kind.equals("api-doc")) continue;
            if (c.path.startsWith(prefix + "/")) add(out, known, c.path, "js-bundle");
            else if (!c.path.startsWith(prefix)) add(out, known, prefix + c.path, "js-bundle(+prefix)");
        }
        for (String u : k.urls) { String p = U.of(u).pathname; if (p.startsWith(prefix + "/")) add(out, known, p, "katana"); }
        return new ArrayList<>(out.values());
    }
    private static void add(Map<String, Candidate> out, Set<String> known, String path, String source) {
        String t = templatePath(path.replace("{param}", "{id}").replaceAll("/:[A-Za-z_]+", "/{id}"));
        if (known.contains(t) || out.containsKey(t) || ApiDocs.forbidden(t)) return;
        Candidate c = new Candidate(); c.template = t; c.source = source; out.put(t, c);
    }

    static List<String> routeSeeds(Discovered d, Katana k, Cfg cfg, String prefix) {
        Set<String> s = new LinkedHashSet<>();
        for (PathCand c : d.candidates) {
            if (c.kind.equals("api-doc") || !prefix.isEmpty() && c.path.startsWith(prefix) || c.path.matches(".*[{:$].*") || c.path.split("/").length > 4 || ApiDocs.forbidden(c.path)) continue;
            s.add(U.of(c.path, cfg.target).href());
        }
        for (String u : k.urls) if (prefix.isEmpty() || !U.of(u).pathname.startsWith(prefix)) if (!ApiDocs.forbidden(u)) s.add(u);
        return new ArrayList<>(s);
    }

    /** 사전 기반 숨은 경로 후보: 관찰한 API 경로에 흔한 단어를 붙인다. 실제 존재 여부는 재검증 단계에서 기준선과 비교한다 */
    static List<Candidate> dictionary(List<Endpoint> inv, String prefix, Cfg.Probe pd, Set<String> already, String target) {
        Set<String> known = new HashSet<>(already);
        Map<String, String> parents = new LinkedHashMap<>(), leaves = new LinkedHashMap<>();
        for (Endpoint e : inv) {
            known.add(e.template);
            Sample s = e.samples.stream().filter(x -> x.status > 0 && x.status < 400).findFirst().orElse(e.samples.get(0));
            String[] cs = U.of(s.url).pathname.split("/", -1), ts = e.template.split("/", -1);
            if (cs.length != ts.length) continue;
            int start = prefix.isEmpty() ? 1 : prefix.split("/", -1).length;
            for (int n = start + 1; n <= Math.min(ts.length, start + 4); n++) parents.putIfAbsent(join(ts, n), join(cs, n));
            if (e.method.equals("GET") && !ts[ts.length - 1].matches("\\{.*\\}")) leaves.put(e.template, String.join("/", cs));
        }
        List<Candidate> out = new ArrayList<>();
        leaves.forEach((t, c) -> pd.suffixWords.forEach(w -> push(out, known, t + w, U.of(c + w, target).href(), "dictionary(suffix)")));
        parents.entrySet().stream().sorted(Comparator.comparingInt(a -> a.getKey().split("/", -1).length)).forEach(p -> pd.childWords.forEach(w -> push(out, known, p.getKey() + "/" + w, U.of(p.getValue() + "/" + w, target).href(), "dictionary(child)")));
        return out.size() > pd.maxProbes ? new ArrayList<>(out.subList(0, pd.maxProbes)) : out;
    }
    private static String join(String[] a, int n) { return String.join("/", Arrays.copyOf(a, n)); }
    private static void push(List<Candidate> out, Set<String> known, String t, String url, String src) {
        if (ApiDocs.forbidden(t) || !known.add(t)) return;
        Candidate c = new Candidate(); c.template = t; c.url = url; c.source = src; c.dictionary = true; out.add(c);
    }
}
