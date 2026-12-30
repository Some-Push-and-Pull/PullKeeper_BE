package apimapper;

import apimapper.Model.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import static apimapper.Util.*;

/**
 * 데이터의 주인 찾기 (3.6.6). 모은 요청 기록만 보고 resource-owners.json 의 줄을 만든다. 대상 웹에 요청을 보내지 않는다.
 * 번호와 데이터 종류를 읽는 규칙은 도구가 만든 것만 지우는 규칙(Guard.Owned)과 같다
 */
final class Owners {
    static final String CONFIRMED = "CONFIRMED", ESTIMATED = "ESTIMATED";
    private static final int MAX_TYPE = 100, MAX_KEY = 200;

    /** resource-owners.json 한 줄. method 와 url 은 주인을 알게 된 요청 */
    static class Owner {
        public String resourceType, resourceKey, role, certainty, method, url; public long ts;
        @JsonIgnore String id() { return resourceType + "|" + resourceKey; }
    }

    /**
     * calls: 크롤과 삭제 단계의 요청, replays: 역할을 바꿔 다시 부른 결과.
     * 다시 부른 조회와 진입 판정을 하려고 연 화면은 도구가 일부러 연 것이라, 본 계정으로 세면 주인을 가릴 수 없게 된다
     */
    static List<Owner> find(List<Exchange> calls, List<Row> replays) {
        List<Owner> made = new ArrayList<>(), saw = new ArrayList<>();
        for (Exchange x : calls) ok(() -> {
            if (x.isHeld() || x.role == null) return;
            if ("POST".equals(x.method)) created(made, x.role, x.url, x.status, x.resBody, x.resHeaders, x.ts);
            else if ("GET".equals(x.method) && !x.forced && good(x.status, x.resBody))
                Guard.Owned.chain(x.url).forEach(t -> add(saw, ESTIMATED, t, x.role, x.method, x.url, x.ts));
        });
        for (Row r : replays) if ("POST".equals(r.method)) r.roles.forEach((role, c) -> ok(() -> {
            if (c.url != null && c.status != null && c.ts != null && "ALLOW".equals(c.result)) created(made, role, c.url, c.status, c.resBody, c.resHeaders, c.ts);
        }));
        Map<String, Owner> out = new LinkedHashMap<>(); Set<String> known = new HashSet<>();
        made.stream().sorted(Comparator.comparingLong(o -> o.ts)).forEach(o -> { if (known.add(o.id())) out.put(o.id(), o); });
        saw.stream().filter(o -> !known.contains(o.id())).forEach(o -> out.putIfAbsent(o.id() + "|" + o.role, o));
        return new ArrayList<>(out.values());
    }

    private static void created(List<Owner> to, String role, String url, int status, String body, Map<String, String> headers, long ts) {
        if (!good(status, body)) return;
        String location = headers == null || status != 201 ? null : headers.entrySet().stream().filter(h -> h.getKey().equalsIgnoreCase("location")).map(Map.Entry::getValue).findFirst().orElse(null);
        Guard.Owned.created(url, body, location, ts).forEach(t -> add(to, CONFIRMED, t, role, "POST", url, ts));
    }
    /** 200번대인데 본문에 실패라고 적힌 것은 성공이 아니다 */
    private static boolean good(int status, String body) {
        if (status < 200 || status > 299) return false;
        JsonNode ok = body == null || !body.contains("\"success\"") ? null : or(() -> parse(body).get("success"), null);
        return ok == null || !ok.isBoolean() || ok.asBoolean();
    }
    private static void add(List<Owner> to, String certainty, Map.Entry<String, Guard.Owned.Spot> t, String role, String method, String url, long ts) {
        Owner o = new Owner(); o.resourceType = t.getValue().kind(); o.resourceKey = t.getKey(); o.role = role; o.certainty = certainty; o.method = method; o.url = url; o.ts = ts;
        if (o.resourceType.isEmpty() || o.resourceType.length() > MAX_TYPE || o.resourceKey.length() > MAX_KEY) return;
        to.add(o);
    }
}
