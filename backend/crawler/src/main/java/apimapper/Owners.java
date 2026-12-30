package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.regex.Pattern;
import static apimapper.Util.*;

/**
 * 데이터의 주인 찾기 (3.6.6). 모은 요청 기록만 보고 resource-owners.json 의 줄을 만든다. 대상 웹에 요청을 보내지 않는다.
 * 번호와 데이터 종류를 읽는 규칙은 도구가 만든 것만 지우는 규칙(Guard.Owned)과 같다
 */
final class Owners {
    static final String CONFIRMED = "CONFIRMED", ESTIMATED = "ESTIMATED";
    private static final int MAX_TYPE = 100, MAX_KEY = 200;
    /** 조회 주소의 끝에 붙는 동작 이름. 빼야 /documents/list 에서 본 번호도 document 가 된다 */
    private static final Pattern READS = rx("/(list|search|find|all|get|view|detail)/?(?=[?#]|\\z)");

    /** resource-owners.json 한 줄. resourceKey 는 바로 위 대상까지 적은 번호(order/1024/1), 위가 없으면 번호만(3). method 와 url 은 주인을 알게 된 요청 */
    static class Owner {
        public String resourceType, resourceKey, role, certainty, method, url; public long ts;
        @JsonIgnore String number; @JsonIgnore boolean nested;
        @JsonIgnore String id() { return resourceType + "|" + resourceKey; }
        /** 종류와 번호가 같고 한쪽만 위 대상이 있는 것. /posts/1/comments/9 와 /comments/9 는 같은 것일 수 있다 */
        @JsonIgnore String other() { return resourceType + "|" + number + "|" + !nested; }
        @JsonIgnore String self() { return resourceType + "|" + number + "|" + nested; }
    }

    /**
     * calls: 크롤과 삭제 단계의 요청, replays: 역할을 바꿔 다시 부른 결과.
     * 다시 부른 조회와 진입 판정을 하려고 연 화면은 도구가 일부러 연 것이라, 본 계정으로 세면 주인을 가릴 수 없게 된다.
     * POST 를 보내기 전에 어느 계정이든 GET 으로 이미 본 번호는 새로 만든 것이 아니다 (POST /documents/update)
     */
    static List<Owner> find(List<Exchange> calls, List<Row> replays) {
        List<Owner> made = new ArrayList<>(), saw = new ArrayList<>();
        Guard.Owned before = new Guard.Owned();
        for (Exchange x : calls) if (!x.isHeld() && x.done > 0) look(before, x.method, x.url, x.status, x.resBody, x.done);
        for (Row r : replays) for (Cell c : r.roles.values()) if (c.url != null && c.status != null && c.ts != null) look(before, r.method, c.url, c.status, c.resBody, c.ts);
        for (Exchange x : calls) ok(() -> {
            if (x.isHeld() || x.role == null) return;
            if ("POST".equals(x.method)) created(made, before, x.role, x.url, x.status, x.resBody, x.resHeaders, x.ts, x.sent);
            else if ("GET".equals(x.method) && !x.forced && good(x.status, x.resBody))
                Guard.Owned.chain(x.url).forEach(t -> add(saw, ESTIMATED, t, x.role, x.method, x.url, x.ts));
        });
        for (Row r : replays) if ("POST".equals(r.method)) r.roles.forEach((role, c) -> ok(() -> {
            if (c.url != null && c.status != null && c.ts != null && "ALLOW".equals(c.result)) created(made, before, role, c.url, c.status, c.resBody, c.resHeaders, c.ts, c.ts - (c.timeMs == null ? 0 : c.timeMs));
        }));
        Map<String, Owner> out = new LinkedHashMap<>(); Set<String> known = new HashSet<>();
        made.stream().sorted(Comparator.comparingLong(o -> o.ts)).forEach(o -> { if (!known.contains(o.other()) && known.add(o.id())) { known.add(o.self()); out.put(o.id(), o); } });
        saw.stream().filter(o -> !known.contains(o.id()) && !known.contains(o.other())).forEach(o -> out.putIfAbsent(o.id() + "|" + o.role, o));
        return new ArrayList<>(out.values());
    }

    /** GET 의 주소와 응답에 나온 번호를 본 시각과 함께 기억한다 */
    private static void look(Guard.Owned before, String method, String url, int status, String body, long end) {
        if ("GET".equals(method) && good(status, body)) ok(() -> before.learn("GET", READS.matcher(url).replaceFirst(""), status, body, null, end, end));
    }
    /** start: 요청을 보낸 시각. 0 이면 앞뒤를 알 수 없어 이미 본 번호인지 가리지 않는다 */
    private static void created(List<Owner> to, Guard.Owned before, String role, String url, int status, String body, Map<String, String> headers, long ts, long start) {
        if (!good(status, body)) return;
        String location = headers == null || status != 201 ? null : headers.entrySet().stream().filter(h -> h.getKey().equalsIgnoreCase("location")).map(Map.Entry::getValue).findFirst().orElse(null);
        Guard.Owned.created(url, body, location, start).stream().filter(t -> !before.knew(t.getKey(), t.getValue())).forEach(t -> add(to, CONFIRMED, t, role, "POST", url, ts));
    }
    /** 200번대인데 본문에 실패라고 적힌 것은 성공이 아니다 */
    private static boolean good(int status, String body) {
        if (status < 200 || status > 299) return false;
        JsonNode ok = body == null || !body.contains("\"success\"") ? null : or(() -> parse(body).get("success"), null);
        return ok == null || !ok.isBoolean() || ok.asBoolean();
    }
    private static void add(List<Owner> to, String certainty, Map.Entry<String, Guard.Owned.Spot> t, String role, String method, String url, long ts) {
        String parent = t.getValue().parent();
        Owner o = new Owner(); o.resourceType = t.getValue().kind(); o.number = t.getKey(); o.nested = parent != null; o.resourceKey = parent == null ? o.number : parent.replace('|', '/') + "/" + o.number; o.role = role; o.certainty = certainty; o.method = method; o.url = url; o.ts = ts;
        if (o.resourceType.isEmpty() || o.resourceType.length() > MAX_TYPE || o.resourceKey.length() > MAX_KEY) return;
        to.add(o);
    }
}
