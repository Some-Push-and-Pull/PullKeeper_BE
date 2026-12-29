package com.pullkeeper.view.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.view.entity.CollectSource;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.EndpointParam;
import com.pullkeeper.view.entity.EndpointRoleAccess;
import com.pullkeeper.view.entity.EndpointSource;
import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.repository.EndpointParamRepository;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.EndpointRoleAccessRepository;
import com.pullkeeper.view.repository.EndpointSourceRepository;
import com.pullkeeper.view.repository.ScreenRepository;
import com.pullkeeper.view.repository.ScreenRoleViewRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

/** 스프링과 DB 없이 엔진 결과를 엔티티로 바꾸는 규칙만 확인. 저장소는 저장한 값을 모아 두는 가짜 사용 */
class CrawlResultSaverTest {

	private static final long ADMIN = 1;
	private static final long STAFF = 2;
	private static final long GUEST = 3;
	private static final long ANONYMOUS = 4;
	private static final Map<String, Object> SNAPSHOT = Map.of("roles", List.of(role(ADMIN, 1, 11), role(STAFF, 2, 21, 22),
			role(GUEST, 3, 31), role(ANONYMOUS, null)));

	@TempDir Path dir;

	private final List<Object> stored = new ArrayList<>();
	private final ExchangeSaver exchangeSaver = mock(ExchangeSaver.class);
	private String inventory;
	private String crawls;
	private String replay;
	private String probeCalls;

	@BeforeEach
	void prepare() {
		inventory = """
				[{"key":"GET /api/documents/{id}","method":"GET","origin":"http://sample.test:8080","template":"/api/documents/{id}",
				  "query":["page"],"body":[],"headers":["X-Trace"],"byRole":{"role1#11":{"count":2,"statuses":{"200":2}},"role2#21":{"count":1,"statuses":{"403":1}}},
				  "samples":[{"role":"role1#11","page":"/documents/{id}","url":"http://sample.test:8080/api/documents/1?page=2","status":200},
				             {"role":"role1#11","page":"/documents/{id}","url":"http://sample.test:8080/api/documents/2","status":200}]},
				 {"key":"GET /api/admin/users","method":"GET","origin":"http://sample.test:8080","template":"/api/admin/users",
				  "byRole":{"role1#11":{"count":1,"statuses":{"200":1}},"disposable":{"count":1,"statuses":{"200":1}}},
				  "samples":[{"role":"role1#11","page":"/admin","url":"http://sample.test:8080/api/admin/users","status":200}]},
				 {"key":"POST /api/auth/login","method":"POST","origin":"http://sample.test:8080","template":"/api/auth/login","body":["loginId","password"],
				  "byRole":{"role1#11":{"count":1,"statuses":{"200":1}}},
				  "samples":[{"role":"role1#11","url":"http://sample.test:8080/api/auth/login","postData":"{\\"loginId\\":\\"fake\\",\\"password\\":\\"[가림:비밀번호:9]\\"}","status":200}]},
				 {"key":"DELETE /api/documents/{id}","method":"DELETE","origin":"http://sample.test:8080","template":"/api/documents/{id}","heldOnly":true,
				  "byRole":{"role1#11":{"count":1,"statuses":{"0":1}}},
				  "samples":[{"role":"role1#11","url":"http://sample.test:8080/api/documents/1","status":0,"blockReason":"SAFE_MODE"}]}]
				""";
		crawls = """
				[{"role":"anonymous","ok":true,"pagesVisited":["/"],"screens":{"/":"screens/anonymous/root.jpg"}},
				 {"role":"role1#11","ok":true,"pagesVisited":["/","/documents/{id}?tab=info","/admin"],
				  "screens":{"/":"screens/role1#11/root.jpg","/documents/{id}?tab=info":"screens/role1#11/documents_id.jpg","/admin":"screens/role1#11/admin.jpg"}},
				 {"role":"role2#21","ok":true,"pagesVisited":["/","/admin"],"screens":{"/":"screens/role2#21/root.jpg"}},
				 {"role":"role2#22","ok":true,"pagesVisited":[],"screens":{}},
				 {"role":"role3#31","ok":false,"reason":"login failed","pagesVisited":[],"screens":{}},
				 {"role":"disposable","ok":true,"pagesVisited":["/welcome"],"screens":{"/welcome":"screens/disposable/welcome.jpg"}}]
				""";
		replay = """
				{"results":[
				  {"key":"GET /api/documents/{id}","method":"GET","template":"/api/documents/{id}","sampleUrl":"http://sample.test:8080/api/documents/1",
				   "roles":{"role1#11":{"observed":true,"result":"NOT_FOUND","status":404},"role2#21":{"observed":true,"result":"NOT_FOUND","status":404},
				            "role2#22":{"observed":false,"result":"DENY_403","status":403},"role3#31":{"observed":false,"result":"ALLOW","status":200},"anonymous":{"observed":false,"result":"DENY_401","status":401}}},
				  {"key":"GET /api/admin/users","method":"GET","template":"/api/admin/users","sampleUrl":"http://sample.test:8080/api/admin/users",
				   "roles":{"role1#11":{"observed":true,"result":"ALLOW","status":200},"role2#21":{"observed":false,"result":"DENY_403","status":403},
				            "role2#22":{"observed":false,"result":"ALLOW","status":200},"anonymous":{"observed":false,"result":"ERROR_5XX","status":500}}},
				  {"key":"DELETE /api/documents/{id}","method":"DELETE","template":"/api/documents/{id}","held":true,
				   "roles":{"role1#11":{"observed":true,"result":"SKIPPED_HELD"},"role2#21":{"observed":false,"result":"SKIPPED_UNSAFE"},"anonymous":{"observed":false,"result":"CLIENT_422","status":422}}},
				  {"key":"GET /api/fake-page","method":"GET","template":"/api/fake-page","roles":{"role1#11":{"result":"NOT_FOUND"}}}],
				 "probes":[
				  {"template":"/api/health","source":"dictionary(child)","url":"http://sample.test:8080/api/health","exists":true,"roles":{"role1#11":{"result":"ALLOW","status":200},"anonymous":{"result":"ALLOW","status":200}}},
				  {"template":"/api/ghost","source":"js-bundle","url":"http://sample.test:8080/api/ghost","exists":false,"roles":{}}]}
				""";
		probeCalls = "[" + probeCall("role1#11", "/api/health", 200, "application/json") + ","
				+ probeCall("anonymous", "/api/health", 200, "application/json") + "]";
	}

	@Test
	@DisplayName("화면과 역할, API와 역할마다 한 줄씩 있고 이유 없는 미확인이 없다")
	void leavesNoBlank() throws Exception {
		save();
		assertThat(all(Screen.class)).hasSize(4);
		assertThat(all(ScreenRoleView.class)).hasSize(16);
		assertThat(all(Endpoint.class)).hasSize(5);
		assertThat(all(EndpointRoleAccess.class)).hasSize(20)
				.allMatch(a -> a.getResult().name().equals("UNKNOWN") == (a.getUnknownReason() != null));
		assertThat(all(EndpointSource.class)).filteredOn(s -> s.getSource() == CollectSource.PROBE).hasSize(1);
	}

	@Test
	@DisplayName("엔진 결과를 역할별 판정으로 바꾸고, 낮은 역할이 높은 역할의 API를 쓰면 의심으로 표시한다")
	void judgesAccess() throws Exception {
		save();
		assertThat(access("GET", "/api/documents/{id}", ADMIN)).isEqualTo("ALLOWED null NONE");
		assertThat(access("GET", "/api/documents/{id}", STAFF)).isEqualTo("FORBIDDEN null NONE");
		assertThat(access("GET", "/api/documents/{id}", GUEST)).isEqualTo("UNKNOWN LOGIN_FAILED NONE");
		assertThat(access("GET", "/api/documents/{id}", ANONYMOUS)).isEqualTo("UNAUTHORIZED null NONE");
		assertThat(access("GET", "/api/admin/users", STAFF)).isEqualTo("ALLOWED null SUSPECT");
		assertThat(access("GET", "/api/admin/users", ANONYMOUS)).isEqualTo("UNKNOWN SERVER_ERROR NONE");
		assertThat(access("DELETE", "/api/documents/{id}", ADMIN)).isEqualTo("UNKNOWN NOT_SENT NONE");
		assertThat(access("DELETE", "/api/documents/{id}", ANONYMOUS)).isEqualTo("UNKNOWN BAD_VALUE NONE");
		assertThat(access("GET", "/api/health", ANONYMOUS)).isEqualTo("ALLOWED null NONE");
		assertThat(access("GET", "/api/health", STAFF)).isEqualTo("UNKNOWN NOT_SENT NONE");
	}

	@Test
	@DisplayName("같은 역할에서 로그인에 실패한 계정의 허용은 판정에 넣지 않는다")
	void ignoresAccountThatFailedToLogIn() throws Exception {
		crawls = crawls.replace("\"ok\":true,\"pagesVisited\":[],", "\"ok\":false,\"pagesVisited\":[],");
		inventory = inventory.replace("\"disposable\":{", "\"role2#22\":{");
		save();
		assertThat(access("GET", "/api/admin/users", STAFF)).isEqualTo("FORBIDDEN null NONE");
	}

	@Test
	@DisplayName("엔진이 주소를 짐작해 찾은 API는 출처를 탐침으로 적고, 화면에서 부른 역할로 치지 않는다")
	void separatesProbedApi() throws Exception {
		inventory = inventory.replaceFirst("\\[", """
				[{"key":"GET /api/health","method":"GET","origin":"http://sample.test:8080","template":"/api/health","probed":true,
				  "byRole":{"role1#11":{"count":1,"statuses":{"200":1}}}},""");
		save();
		Long id = endpoint("GET", "/api/health").getId();
		assertThat(all(EndpointSource.class)).filteredOn(s -> s.getEndpointId().equals(id))
				.extracting(EndpointSource::getSource).containsExactly(CollectSource.PROBE);
		assertThat(access("GET", "/api/health", ADMIN)).isEqualTo("ALLOWED null NONE");
		assertThat(access("GET", "/api/health", ANONYMOUS)).isEqualTo("ALLOWED null NONE");
	}

	@Test
	@DisplayName("401이나 500번대만 받은 탐침, JSON이 아닌 탐침, 없는 주소와 응답이 같은 탐침은 목록에 넣지 않는다")
	void dropsUnconfirmedProbe() throws Exception {
		addProbe("/api/denied", "/api/denied", "\"role1#11\":{\"result\":\"ERROR_5XX\",\"status\":500},\"anonymous\":{\"result\":\"DENY_401\",\"status\":401}");
		addProbe("/api/page", "/api/page", "\"role1#11\":{\"result\":\"ALLOW\",\"status\":200,\"differs\":true}");
		addProbe("/api/same", "/api/same", "\"role1#11\":{\"result\":\"CLIENT_400\",\"status\":400,\"differs\":false}");
		addProbeCall(probeCall("anonymous", "/api/denied", 401, "application/json"));
		addProbeCall(probeCall("role1#11", "/api/page", 200, "text/html"));
		addProbeCall(probeCall("role1#11", "/api/same", 400, "application/json"));
		inventory = inventory.replaceFirst("\\[", """
				[{"key":"GET /api/page","method":"GET","origin":"http://sample.test:8080","template":"/api/page","probed":true,
				  "byRole":{"role1#11":{"count":1,"statuses":{"200":1}}}},""");
		save();
		assertThat(all(Endpoint.class)).hasSize(5).extracting(Endpoint::getPathTemplate)
				.contains("/api/health").doesNotContain("/api/denied", "/api/page", "/api/same");
	}

	@Test
	@DisplayName("모든 역할이 403이나 거부 본문만 받은 탐침도 있는 API로 저장하고, 없는 주소와 응답이 같으면 뺀다")
	void savesForbiddenProbe() throws Exception {
		addProbe("/api/secret", "/api/secret", "\"role1#11\":{\"result\":\"DENY_403\",\"status\":403,\"differs\":true},\"anonymous\":{\"result\":\"DENY_401\",\"status\":401,\"differs\":true}");
		addProbe("/api/refused", "/api/refused", "\"role1#11\":{\"result\":\"DENY_BODY\",\"status\":200,\"differs\":true}");
		addProbe("/api/wall", "/api/wall", "\"role1#11\":{\"result\":\"DENY_403\",\"status\":403,\"differs\":false}");
		addProbeCall(probeCall("role1#11", "/api/secret", 403, "application/json"));
		addProbeCall(probeCall("anonymous", "/api/secret", 401, "application/json"));
		addProbeCall(probeCall("role1#11", "/api/refused", 200, "application/json"));
		addProbeCall(probeCall("role1#11", "/api/wall", 403, "application/json"));
		save();
		assertThat(all(Endpoint.class)).extracting(Endpoint::getPathTemplate)
				.contains("/api/secret", "/api/refused").doesNotContain("/api/wall");
		assertThat(access("GET", "/api/secret", ADMIN)).isEqualTo("FORBIDDEN null NONE");
	}

	@Test
	@DisplayName("화면에서 찾은 API를 탐침이 다른 변수 이름으로 찾아도 한 줄로 합치고 출처를 모두 적는다")
	void mergesProbeIntoBrowserApi() throws Exception {
		addProbe("/api/documents/{uuid}", "/api/documents/7", "\"role2#21\":{\"result\":\"ALLOW\",\"status\":200,\"differs\":true}");
		addProbeCall(probeCall("role2#21", "/api/documents/7", 200, "application/json"));
		save();
		Long id = endpoint("GET", "/api/documents/{id}").getId();
		assertThat(all(Endpoint.class)).hasSize(5);
		assertThat(all(EndpointSource.class)).filteredOn(s -> s.getEndpointId().equals(id))
				.extracting(EndpointSource::getSource).containsExactlyInAnyOrder(CollectSource.BROWSER, CollectSource.PROBE);
	}

	@Test
	@DisplayName("역할마다 다른 주소로 확인한 탐침은 그 주소의 API에 권한을 적는다")
	void usesUrlOfRole() throws Exception {
		addProbe("/api/files/{id}", "/api/files/1", """
				"role1#11":{"result":"NOT_FOUND","status":404,"differs":false},
				"role2#21":{"result":"ALLOW","status":200,"differs":true,"url":"http://sample.test:8080/api/files/2026-12-29"}""");
		addProbeCall(probeCall("role2#21", "/api/files/2026-12-29", 200, "application/json"));
		save();
		assertThat(access("GET", "/api/files/{date}", STAFF)).isEqualTo("ALLOWED null NONE");
		assertThat(all(Endpoint.class)).hasSize(6);
	}

	private void addProbe(String template, String path, String roles) {
		replay = replay.replace("\"probes\":[", "\"probes\":[{\"template\":\"%s\",\"url\":\"http://sample.test:8080%s\",\"exists\":true,\"roles\":{%s}},"
				.formatted(template, path, roles));
	}

	private void addProbeCall(String call) {
		probeCalls = "[" + call + "," + probeCalls.substring(1);
	}

	private static String probeCall(String role, String path, int status, String type) {
		return """
				{"role":"%s","action":"probe","method":"GET","url":"http://sample.test:8080%s","status":%d,
				 "resHeaders":{"content-type":"%s"},"ts":1000}""".formatted(role, path, status, type);
	}

	@Test
	@DisplayName("경로와 쿼리의 형식과 예시 값, 정렬 키와 폴더를 채운다")
	void fillsParams() throws Exception {
		save();
		assertThat(param("/api/documents/{id}", "PATH", "id")).isEqualTo("number 1 true");
		assertThat(param("/api/documents/{id}", "QUERY", "page")).isEqualTo("number 2 null");
		assertThat(param("/api/auth/login", "BODY", "password")).isEqualTo("string [가림:비밀번호:9] null");
		Endpoint endpoint = endpoint("GET", "/api/documents/{id}");
		assertThat(endpoint.getHost()).isEqualTo("sample.test:8080");
		assertThat(endpoint.getFolderPath()).isEqualTo("/documents");
		assertThat(endpoint.getSortKey()).isEqualTo("documents/~id#1");
	}

	@Test
	@DisplayName("진입 판정이 없으므로 모두 미확인과 이유로 적고, 사진이 있으면 경로를 남긴다")
	void leavesScreenAccessUnknown() throws Exception {
		save();
		assertThat(view("/admin", ADMIN)).isEqualTo("UNKNOWN 사진은 있지만 진입 여부를 아직 판정하지 않음 screens/role1#11/admin.jpg");
		assertThat(view("/admin", STAFF)).isEqualTo("UNKNOWN 열었지만 도착을 확인하지 못함 null");
		assertThat(view("/documents/{id}", STAFF)).isEqualTo("UNKNOWN 이 역할로 열지 않음 null");
		assertThat(view("/", GUEST)).isEqualTo("UNKNOWN 로그인 실패 null");
	}

	@Test
	@DisplayName("요청과 응답 저장에 저장한 화면과 API의 번호를 넘긴다")
	void passesSavedIds() throws Exception {
		save();
		verify(exchangeSaver).save(eq(dir), any(), any(), eq(Set.of("role3#31")),
				argThat(ids -> ids.get("/documents/{id}").equals(one(Screen.class, s -> s.getRouteTemplate().equals("/documents/{id}")).getId())),
				argThat(ids -> ids.get("GET /api/documents/{id}").equals(endpoint("GET", "/api/documents/{id}").getId())));
	}

	@Test
	@DisplayName("변환하지 못하는 값이나 결과 폴더 밖의 경로가 있으면 예외를 던진다")
	void rejectsBadResult() {
		String good = replay;
		replay = good.replace("ERROR_5XX", "SOMETHING_NEW");
		assertThatThrownBy(this::save).isInstanceOf(IllegalStateException.class).hasMessageContaining("SOMETHING_NEW")
				.hasMessageContaining("GET /api/admin/users");
		replay = good;
		crawls = crawls.replace("screens/anonymous/root.jpg", "../../secret.jpg");
		assertThatThrownBy(this::save).isInstanceOf(IllegalStateException.class).hasMessageContaining("결과 폴더 밖");
	}

	private void save() throws Exception {
		Files.writeString(dir.resolve("inventory.json"), inventory);
		Files.writeString(dir.resolve("03-crawls.json"), crawls);
		Files.writeString(dir.resolve("04-replay.json"), replay);
		Files.writeString(dir.resolve("03-exchanges.json"), "[]");
		Files.writeString(dir.resolve("04-probe-exchanges.json"), probeCalls);
		JsonMapper json = JsonMapper.builder().build();
		new CrawlResultSaver(new EngineResultReader(json), json, repository(ScreenRepository.class),
				repository(ScreenRoleViewRepository.class), repository(EndpointRepository.class),
				repository(EndpointSourceRepository.class), repository(EndpointParamRepository.class),
				repository(EndpointRoleAccessRepository.class), exchangeSaver)
				.save(CrawlRun.builder().id(1L).projectId(1L).configSnapshotJson(SNAPSHOT).resultDir(dir.toString()).build());
	}

	/** saveAll로 받은 값을 모으고, DB처럼 화면과 API에 번호를 붙여 돌려주는 가짜 저장소 */
	private <T> T repository(Class<T> type) {
		return mock(type, call -> {
			List<Object> saved = new ArrayList<>();
			for (Object entity : (Iterable<?>) call.getArgument(0)) {
				stored.add(entity);
				saved.add(entity);
				if (entity instanceof Screen || entity instanceof Endpoint) {
					ReflectionTestUtils.setField(entity, "id", (long) stored.size());
				}
			}
			return saved;
		});
	}

	private static Map<String, Object> role(long roleId, Integer rank, long... accountIds) {
		Map<String, Object> role = new LinkedHashMap<>();
		role.put("roleId", roleId);
		role.put("rankLevel", rank);
		role.put("isAnonymous", rank == null);
		List<Map<String, Object>> accounts = new ArrayList<>();
		for (long id : accountIds) {
			accounts.add(Map.of("accountId", id, "alias", "a"));
		}
		role.put("accounts", accounts);
		return role;
	}

	private <T> List<T> all(Class<T> type) {
		return stored.stream().filter(type::isInstance).map(type::cast).toList();
	}

	private <T> T one(Class<T> type, Predicate<T> condition) {
		List<T> found = all(type).stream().filter(condition).toList();
		assertThat(found).hasSize(1);
		return found.get(0);
	}

	private Endpoint endpoint(String method, String template) {
		return one(Endpoint.class, e -> e.getMethod().equals(method) && e.getPathTemplate().equals(template));
	}

	private String access(String method, String template, long roleId) {
		Long id = endpoint(method, template).getId();
		EndpointRoleAccess a = one(EndpointRoleAccess.class,
				x -> x.getEndpointId().equals(id) && x.getTargetRoleId() == roleId);
		return a.getResult() + " " + a.getUnknownReason() + " " + a.getSuspicion();
	}

	private String param(String template, String location, String name) {
		Long id = one(Endpoint.class, e -> !e.getMethod().equals("DELETE") && e.getPathTemplate().equals(template)).getId();
		EndpointParam p = one(EndpointParam.class, x -> x.getEndpointId().equals(id)
				&& x.getLocation().name().equals(location) && x.getName().equals(name));
		return p.getValueType() + " " + p.getExampleValue() + " " + p.getRequired();
	}

	private String view(String template, long roleId) {
		Long id = one(Screen.class, s -> s.getRouteTemplate().equals(template)).getId();
		ScreenRoleView v = one(ScreenRoleView.class, x -> x.getScreenId().equals(id) && x.getTargetRoleId() == roleId);
		return v.getAccess() + " " + v.getUnknownReason() + " " + v.getCaptureFileKey();
	}
}
