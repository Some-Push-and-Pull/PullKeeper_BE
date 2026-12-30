package apimapper;

import apimapper.Model.*;
import java.util.*;

/** 데이터의 주인 찾기 점검. 더미 요청 기록만 쓴다. SelfTest 가 함께 부른다 */
public class OwnersTest {
    private static final String H = "http://h/api";
    private static long clock;

    static Exchange call(String role, String method, String path, int status, String body) {
        Exchange x = new Exchange(); x.role = role; x.method = method; x.url = H + path; x.status = status; x.resBody = body; x.ts = x.sent = x.done = ++clock;
        return x;
    }
    static List<String> find(Exchange... xs) { return show(Owners.find(List.of(xs), List.of())); }
    static List<String> show(List<Owners.Owner> l) { return l.stream().map(o -> o.resourceType + " " + o.resourceKey + " " + o.role + " " + o.certainty).toList(); }
    static Row row(String method, String path, Map<String, Cell> cells) { Row r = new Row(); r.method = method; r.roles.putAll(cells); return r; }
    static Cell cell(String path, String result, int status, String body) {
        Cell c = new Cell(); c.url = H + path; c.result = result; c.status = status; c.resBody = body; c.ts = ++clock;
        return c;
    }

    static void run() throws Exception {
        // 만든 것은 확정. 나중에 다른 계정이 봐도 추정을 더하지 않는다
        SelfTest.eq(find(call("staff#21", "POST", "/documents", 200, "{\"data\":{\"id\":3}}"), call("staff#22", "GET", "/documents/3", 200, "{\"id\":3}")), List.of("document 3 staff#21 CONFIRMED"));
        // 응답에서 번호가 있을 수 있는 자리와 이름
        for (String b : List.of("{\"id\":3}", "{\"result\":{\"uuid\":3}}", "{\"item\":{\"no\":3}}", "{\"document\":{\"seq\":3}}", "{\"data\":{\"documentId\":3}}"))
            SelfTest.eq(find(call("a#1", "POST", "/documents", 201, b)), List.of("document 3 a#1 CONFIRMED"));
        Exchange loc = call("a#1", "POST", "/categories", 201, ""); loc.resHeaders = Map.of("Location", "/api/categories/8");
        SelfTest.eq(find(loc), List.of("category 8 a#1 CONFIRMED"));
        // 아래에 만든 것은 위의 번호가 아니라 자기 번호로 적는다
        SelfTest.eq(find(call("a#1", "POST", "/documents/3/comments", 200, "{\"id\":9,\"documentId\":3}")), List.of("comment document/3/9 a#1 CONFIRMED"));

        // 주문마다 1번부터 세는 상품은 바로 위 번호로 구분한다. 만든 것도 본 것도 같다
        SelfTest.eq(find(call("a#1", "POST", "/orders/1024/items", 201, "{\"id\":1}"), call("b#2", "POST", "/orders/2048/items", 201, "{\"id\":1}")), List.of("item order/1024/1 a#1 CONFIRMED", "item order/2048/1 b#2 CONFIRMED"));
        SelfTest.eq(find(call("a#1", "GET", "/orders/1024/items/1", 200, "{}"), call("b#2", "GET", "/orders/2048/items/1", 200, "{}")),
                List.of("order 1024 a#1 ESTIMATED", "item order/1024/1 a#1 ESTIMATED", "order 2048 b#2 ESTIMATED", "item order/2048/1 b#2 ESTIMATED"));
        SelfTest.eq(find(call("a#1", "POST", "/posts/3/comments", 200, "{\"id\":9}"), call("b#2", "POST", "/documents/3/comments", 200, "{\"id\":9}")), List.of("comment post/3/9 a#1 CONFIRMED", "comment document/3/9 b#2 CONFIRMED"));
        // 만든 주소와 보거나 고친 주소 중 한쪽에만 위 번호가 있으면 같은 것일 수 있어 다른 주인을 적지 않는다
        SelfTest.eq(find(call("a#1", "POST", "/posts/1/comments", 200, "{\"id\":9}"), call("b#2", "GET", "/comments/9", 200, "{}"), call("b#2", "POST", "/comments/update", 200, "{\"id\":9}")), List.of("comment post/1/9 a#1 CONFIRMED"));
        SelfTest.eq(find(call("a#1", "POST", "/comments", 200, "{\"id\":9}"), call("b#2", "GET", "/posts/1/comments/9", 200, "{}")), List.of("comment 9 a#1 CONFIRMED", "post 1 b#2 ESTIMATED"));

        // 만드는 것을 못 봤으면 본 계정마다 한 줄. 같은 계정이 여러 번 봐도 한 줄이다
        SelfTest.eq(find(call("a#1", "GET", "/documents/5", 200, "{}"), call("a#1", "GET", "/documents/5/comments", 200, "[]"), call("b#2", "GET", "/documents/5", 200, "{}")),
                List.of("document 5 a#1 ESTIMATED", "document 5 b#2 ESTIMATED"));
        // 실패한 것, 200 인데 실패라고 적힌 것, 막은 것, 진입 판정을 하려고 연 것은 본 것이 아니다
        Exchange held = call("a#1", "GET", "/documents/6", 200, "{}"); held.held = true;
        Exchange forced = call("a#1", "GET", "/documents/6", 200, "{}"); forced.forced = true;
        SelfTest.eq(find(call("a#1", "GET", "/documents/6", 403, "{}"), call("a#1", "GET", "/documents/6", 200, "{\"success\":false}"), held, forced), List.of());

        // 만드는 요청이 아니거나 번호가 없으면 적지 않는다. 깨진 본문이 있어도 나머지는 적는다
        SelfTest.eq(find(call("a#1", "POST", "/auth/login", 200, "{\"id\":1}"), call("a#1", "POST", "/documents/search", 200, "{\"id\":1}"), call("a#1", "POST", "/documents/3/approve", 200, "{\"id\":3}"),
                call("a#1", "POST", "/documents", 400, "{\"id\":1}"), call("a#1", "PUT", "/documents/4", 200, "{\"id\":4}"), call("a#1", "POST", "/documents", 200, "{\"id\":7,\"tex…(+30)"),
                call("a#1", "POST", "/documents", 200, "{\"message\":\"ok\"}"), call("a#1", "POST", "/documents", 200, null), call("a#1", "POST", "/boards", 200, "{\"id\":2}")), List.of("board 2 a#1 CONFIRMED"));

        // 역할을 바꿔 다시 부른 만들기도 확정. 다시 부른 조회는 본 것으로 세지 않는다
        var again = Owners.find(List.of(call("a#1", "GET", "/documents/5", 200, "{}")), List.of(
                row("POST", "/documents", Map.of("b#2", cell("/documents", "ALLOW", 200, "{\"id\":11}"))), row("POST", "/documents", Map.of("c#3", cell("/documents", "DENY_BODY", 200, "{\"id\":12}"))),
                row("GET", "/documents/5", Map.of("b#2", cell("/documents/5", "ALLOW", 200, "{}"))), row("POST", "/documents", Map.of("d#4", new Cell()))));
        SelfTest.eq(show(again), List.of("document 11 b#2 CONFIRMED", "document 5 a#1 ESTIMATED"));

        // 보내기 전에 GET 으로 이미 본 번호는 고치거나 지운 것이라 확정이 아니다. 다른 계정이 목록에서 본 것도 센다
        String edited = "{\"id\":3}", three = "{\"data\":[{\"id\":3,\"title\":\"apimapper 3\"}]}";
        SelfTest.eq(find(call("a#1", "GET", "/documents/3", 200, "{}"), call("b#2", "POST", "/documents/update", 200, edited), call("b#2", "POST", "/documents/delete", 200, edited)), List.of("document 3 a#1 ESTIMATED"));
        for (String p : List.of("/documents", "/documents?page=1", "/documents/list", "/documents/search?q=a", "/documents/detail?id=3"))
            SelfTest.eq(find(call("a#1", "GET", p, 200, three), call("b#2", "POST", "/documents/update", 200, edited)), List.of());
        SelfTest.eq(show(Owners.find(List.of(), List.of(row("GET", "/documents/3", Map.of("a#1", cell("/documents/3", "ALLOW", 200, "{}"))), row("POST", "/documents/update", Map.of("b#2", cell("/documents/update", "ALLOW", 200, edited)))))), List.of());
        // 만든 뒤에 보거나 고친 것은 만든 계정이 그대로 주인이다
        SelfTest.eq(find(call("a#1", "POST", "/documents", 200, edited), call("b#2", "GET", "/documents", 200, three), call("b#2", "POST", "/documents/update", 200, edited)), List.of("document 3 a#1 CONFIRMED"));
        // 저장한 뒤의 조회가 엔진 기록(ts)에는 먼저 적혀도 브라우저 시각으로 가린다. 보낸 시각을 모르면 확정을 빼지 않는다
        Exchange reload = call("a#1", "GET", "/documents", 200, three), save = call("a#1", "POST", "/documents", 200, edited); save.sent = reload.sent - 1;
        SelfTest.eq(find(reload, save), List.of("document 3 a#1 CONFIRMED"));
        save.sent = 0; SelfTest.eq(find(reload, save), List.of("document 3 a#1 CONFIRMED"));
        // 실패한 조회, 종류가 다른 같은 번호, 다른 글의 댓글은 본 것이 아니다
        SelfTest.eq(find(call("a#1", "GET", "/documents/3", 404, "{}"), call("a#1", "GET", "/boards/3", 200, edited), call("a#1", "POST", "/documents", 200, edited)), List.of("document 3 a#1 CONFIRMED", "board 3 a#1 ESTIMATED"));
        SelfTest.eq(find(call("a#1", "GET", "/posts/1/comments", 200, "[{\"id\":9}]"), call("a#1", "POST", "/posts/2/comments", 200, "{\"id\":9}")).get(0), "comment post/2/9 a#1 CONFIRMED");

        // 파일의 칸은 명세 C.6 과 같다
        var f = java.nio.file.Files.createTempDirectory("owners").resolve("resource-owners.json"); Util.writeJson(f, again);
        var names = new TreeSet<String>(); Util.M.readTree(f.toFile()).get(0).fieldNames().forEachRemaining(names::add);
        SelfTest.eq(names, new TreeSet<>(Set.of("resourceType", "resourceKey", "role", "certainty", "method", "url", "ts")));
        System.out.println("ok 데이터의 주인 찾기");
    }
}
