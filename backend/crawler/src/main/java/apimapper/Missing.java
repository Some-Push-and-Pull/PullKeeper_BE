package apimapper;

import java.time.Instant;
import java.util.*;
import java.util.stream.*;
import com.fasterxml.jackson.annotation.JsonInclude;
import static apimapper.Model.*;
import static apimapper.Util.*;

/** 정답지 없이 놓쳤을 수 있는 것을 모은다 (3.9.4). missing-estimate.json */
final class Missing {
    record Unlisted(String path, String source, String reason) {}
    record Unvisited(String role, String page, String reason) {}
    record Form(String role, String page, String form, String reason) {}
    record Unclicked(String role, String page, String text, String reason) {}
    record Budget(String role, String limit, String page) {}
    record Minute(String role, int minute, int newApis, int total) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Estimate(List<Unlisted> candidates, List<Unvisited> unvisited, List<Form> forms, List<Unclicked> unclicked, List<Budget> budget, List<Minute> discovery, String saturatedAt) {}

    /** 새 API 가 이만큼 없으면 더 늘지 않는 것으로 본다 */
    static final long QUIET = 5 * 60000;
    static String reason(String limit) { return switch (limit) { case "pages" -> "화면 수 한도"; case "actions" -> "동작 수 한도"; default -> "시간 한도"; }; }

    static Estimate find(List<Summary> crawls, List<Exchange> xs, List<Endpoint> inv, List<Candidate> cands, List<ProbeRow> probes, List<FormLog> forms) {
        List<Endpoint> seen = inv.stream().filter(e -> !e.probed).toList();
        Set<String> called = seen.stream().map(e -> shape(e.template)).collect(Collectors.toSet()), keys = seen.stream().map(e -> e.key).collect(Collectors.toSet());
        Set<String> gone = probes.stream().filter(p -> gone(p.roles.values())).map(p -> p.template).collect(Collectors.toSet());
        // 흔한 단어로 지어낸 주소는 웹에서 나온 것이 아니라 뺀다
        List<Unlisted> unlisted = cands.stream().filter(c -> !c.dictionary && !called.contains(shape(c.template)) && !gone.contains(c.template)).map(c -> new Unlisted(c.template, c.source, "화면이 부르지 않음")).toList();
        List<Summary> done = crawls.stream().filter(c -> c.ok && c.endedAt > 0).toList();
        Set<String> noScreen = crawls.stream().flatMap(c -> c.notFound.stream()).collect(Collectors.toSet());
        List<Budget> budget = done.stream().filter(c -> c.limit != null).map(c -> new Budget(c.role, c.limit, c.limitPage)).toList();
        List<Minute> found = new ArrayList<>(); Map<String, Long> first = new HashMap<>();
        for (Summary c : done) {
            Map<String, Long> mine = new HashMap<>();
            for (Exchange x : xs) if (c.role.equals(x.role) && x.ts <= c.endedAt) { String k = endpointKey(x.method, x.url); if (keys.contains(k)) mine.merge(k, x.ts, Math::min); }
            mine.forEach((k, t) -> first.merge(k, t, Math::min));
            int total = 0, last = minute(c, c.endedAt);
            for (int m = 1; m <= last; m++) { int now = m, n = (int) mine.values().stream().filter(t -> minute(c, t) == now).count(); found.add(new Minute(c.role, m, n, total += n)); }
        }
        String at = null;
        if (!done.isEmpty() && budget.isEmpty()) {
            long end = done.stream().mapToLong(c -> c.endedAt).max().getAsLong(), start = done.stream().mapToLong(c -> c.startedAt).min().getAsLong();
            at = Instant.ofEpochMilli(Math.min(end, first.values().stream().mapToLong(t -> t).max().orElse(start) + QUIET)).toString();
        }
        Estimate e = new Estimate(unlisted, done.stream().flatMap(c -> c.unvisited.stream()).filter(u -> !noScreen.contains(u.page())).toList(),
                forms.stream().filter(x -> "FAILED".equals(x.result)).map(x -> new Form(x.role, x.page, x.form, x.reason)).toList(),
                done.stream().flatMap(c -> c.unclicked.stream()).toList(), budget, found, at);
        log("[missing] 놓쳤을 수 있는 API " + e.candidates.size() + "개, 열지 못한 화면 " + e.unvisited.size() + "개, 막힌 폼 " + e.forms.size() + "개, 누르지 못한 요소 " + e.unclicked.size() + "개, 한도에 걸린 역할 " + budget.size() + "개");
        return e;
    }
    /** 없는 주소인지. 로그인부터 막은 역할은 있는지 알 수 없어 빼고, 남은 역할이 모두 404 여야 한다 */
    private static boolean gone(Collection<Cell> roles) {
        List<Cell> in = roles.stream().filter(c -> !Set.of("DENY_401", "DENY_REDIRECT").contains(String.valueOf(c.result))).toList();
        return !in.isEmpty() && in.stream().allMatch(c -> "NOT_FOUND".equals(c.result));
    }
    /** 변수의 이름({id}, {uuid})을 지운 경로. JS 에서 뽑은 주소는 값을 몰라 {id} 로 적혀 있다 */
    private static String shape(String template) { return template.replaceAll("\\{[^}]*\\}", "{}"); }
    /** 그 역할이 시작한 뒤 몇 번째 1분인지 */
    private static int minute(Summary c, long t) { return (int) (Math.max(0, t - c.startedAt) / 60000) + 1; }
}
