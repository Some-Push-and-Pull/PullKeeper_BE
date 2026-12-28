package com.pullkeeper.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.view.service.CrawlResultSaver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 엔진과 같은 모양의 가짜 결과 파일을 실제 MySQL에 저장. 도커가 꺼져 있으면 건너뜀 */
@SpringBootTest(properties = {
		"app.target-account-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"spring.config.import=" })
@Testcontainers(disabledWithoutDocker = true)
class CrawlResultSaverTest {

	@Container
	@ServiceConnection
	static MySQLContainer mysql = new MySQLContainer("mysql:8.0");

	@Autowired CrawlResultSaver saver;
	@Autowired JdbcTemplate jdbc;
	@TempDir Path dir;

	private long projectId;
	private long admin;
	private long staff;
	private long guest;
	private long anonymous;
	private Map<String, Object> snapshot;
	private String inventory;
	private String crawls;
	private String replay;
	private String staff2;

	@BeforeEach
	void prepare() {
		String user = UUID.randomUUID().toString();
		jdbc.update("insert into users(public_id,login_id,email,password_hash,created_at,updated_at) values (?,?,?,'x',now(),now())",
				user, "u" + user.substring(0, 8), user + "@example.com");
		jdbc.update("insert into projects(name,target_base_url,default_run_mode,created_by,created_at,updated_at) "
				+ "select 'p','http://sample.test','SAFE',id,now(),now() from users where public_id=?", user);
		projectId = lastId("projects");
		admin = role("role1", 1);
		staff = role("role2", 2);
		guest = role("role3", 3);
		anonymous = role("anonymous", null);
		String admin1 = "role1#" + account(admin);
		String staff1 = "role2#" + account(staff);
		String second = "role2#" + account(staff);
		staff2 = "\"" + second + "\"";
		String guest1 = "role3#" + account(guest);
		snapshot = Map.of("roles", List.of(snapshot(admin, 1, admin1), snapshot(staff, 2, staff1, second),
				snapshot(guest, 3, guest1), snapshot(anonymous, null)));

		inventory = """
				[{"key":"GET /api/documents/{id}","method":"GET","origin":"http://sample.test:8080","template":"/api/documents/{id}",
				  "query":["page"],"body":[],"headers":["X-Trace"],"byRole":{"ADMIN1":{"count":2,"statuses":{"200":2}},"STAFF1":{"count":1,"statuses":{"403":1}}},
				  "samples":[{"role":"ADMIN1","page":"/documents/{id}","url":"http://sample.test:8080/api/documents/1?page=2","status":200},
				             {"role":"ADMIN1","page":"/documents/{id}","url":"http://sample.test:8080/api/documents/2","status":200}]},
				 {"key":"GET /api/admin/users","method":"GET","origin":"http://sample.test:8080","template":"/api/admin/users",
				  "byRole":{"ADMIN1":{"count":1,"statuses":{"200":1}},"disposable":{"count":1,"statuses":{"200":1}}},
				  "samples":[{"role":"ADMIN1","page":"/admin","url":"http://sample.test:8080/api/admin/users","status":200}]},
				 {"key":"POST /api/auth/login","method":"POST","origin":"http://sample.test:8080","template":"/api/auth/login","body":["loginId","password"],
				  "byRole":{"ADMIN1":{"count":1,"statuses":{"200":1}}},
				  "samples":[{"role":"ADMIN1","url":"http://sample.test:8080/api/auth/login","postData":"{\\"loginId\\":\\"fake\\",\\"password\\":\\"[가림:비밀번호:9]\\"}","status":200}]},
				 {"key":"DELETE /api/documents/{id}","method":"DELETE","origin":"http://sample.test:8080","template":"/api/documents/{id}","heldOnly":true,
				  "byRole":{"ADMIN1":{"count":1,"statuses":{"0":1}}},
				  "samples":[{"role":"ADMIN1","url":"http://sample.test:8080/api/documents/1","status":0,"blockReason":"SAFE_MODE"}]}]
				""";
		crawls = """
				[{"role":"anonymous","ok":true,"pagesVisited":["/"],"screens":{"/":"screens/anonymous/root.jpg"}},
				 {"role":"ADMIN1","ok":true,"pagesVisited":["/","/documents/{id}?tab=info","/admin"],
				  "screens":{"/":"screens/ADMIN1/root.jpg","/documents/{id}?tab=info":"screens/ADMIN1/documents_id.jpg","/admin":"screens/ADMIN1/admin.jpg"}},
				 {"role":"STAFF1","ok":true,"pagesVisited":["/","/admin"],"screens":{"/":"screens/STAFF1/root.jpg"}},
				 {"role":"STAFF2","ok":true,"pagesVisited":[],"screens":{}},
				 {"role":"GUEST1","ok":false,"reason":"login failed","pagesVisited":[],"screens":{}},
				 {"role":"disposable","ok":true,"pagesVisited":["/welcome"],"screens":{"/welcome":"screens/disposable/welcome.jpg"}}]
				""";
		replay = """
				{"results":[
				  {"key":"GET /api/documents/{id}","method":"GET","template":"/api/documents/{id}","sampleUrl":"http://sample.test:8080/api/documents/1",
				   "roles":{"ADMIN1":{"observed":true,"result":"NOT_FOUND","status":404},"STAFF1":{"observed":true,"result":"NOT_FOUND","status":404},
				            "STAFF2":{"observed":false,"result":"DENY_403","status":403},"GUEST1":{"observed":false,"result":"ALLOW","status":200},"anonymous":{"observed":false,"result":"DENY_401","status":401}}},
				  {"key":"GET /api/admin/users","method":"GET","template":"/api/admin/users","sampleUrl":"http://sample.test:8080/api/admin/users",
				   "roles":{"ADMIN1":{"observed":true,"result":"ALLOW","status":200},"STAFF1":{"observed":false,"result":"DENY_403","status":403},
				            "STAFF2":{"observed":false,"result":"ALLOW","status":200},"anonymous":{"observed":false,"result":"ERROR_5XX","status":500}}},
				  {"key":"DELETE /api/documents/{id}","method":"DELETE","template":"/api/documents/{id}","held":true,
				   "roles":{"ADMIN1":{"observed":true,"result":"SKIPPED_HELD"},"STAFF1":{"observed":false,"result":"SKIPPED_UNSAFE"},"anonymous":{"observed":false,"result":"CLIENT_422","status":422}}},
				  {"key":"GET /api/fake-page","method":"GET","template":"/api/fake-page","roles":{"ADMIN1":{"result":"NOT_FOUND"}}}],
				 "probes":[
				  {"template":"/api/health","source":"dictionary(child)","url":"http://sample.test:8080/api/health","exists":true,"roles":{"ADMIN1":{"result":"ALLOW"},"anonymous":{"result":"ALLOW"}}},
				  {"template":"/api/ghost","source":"js-bundle","url":"http://sample.test:8080/api/ghost","exists":false,"roles":{}}]}
				""";
		inventory = named(inventory, admin1, staff1, second, guest1);
		crawls = named(crawls, admin1, staff1, second, guest1);
		replay = named(replay, admin1, staff1, second, guest1);
	}

	@Test
	@DisplayName("화면과 역할, API와 역할마다 한 줄씩 있고 이유 없는 미확인이 없다")
	void leavesNoBlank() throws Exception {
		long run = save();
		assertThat(count("screens where crawl_run_id=?", run)).isEqualTo(4);
		assertThat(count("screen_role_views v join screens s on s.id=v.screen_id where s.crawl_run_id=?", run)).isEqualTo(16);
		assertThat(count("endpoints where crawl_run_id=?", run)).isEqualTo(5);
		assertThat(count("endpoint_role_access a join endpoints e on e.id=a.endpoint_id where e.crawl_run_id=?", run)).isEqualTo(20);
		assertThat(count("endpoint_role_access a join endpoints e on e.id=a.endpoint_id where e.crawl_run_id=? "
				+ "and (a.result='UNKNOWN') <> (a.unknown_reason is not null)", run)).isZero();
	}

	@Test
	@DisplayName("엔진 결과를 역할별 판정으로 바꾸고, 낮은 역할이 높은 역할의 API를 쓰면 의심으로 표시한다")
	void judgesAccess() throws Exception {
		long run = save();
		assertThat(access(run, "GET", "/api/documents/{id}", admin)).isEqualTo("ALLOWED - NONE");
		assertThat(access(run, "GET", "/api/documents/{id}", staff)).isEqualTo("FORBIDDEN - NONE");
		assertThat(access(run, "GET", "/api/documents/{id}", guest)).isEqualTo("UNKNOWN LOGIN_FAILED NONE");
		assertThat(access(run, "GET", "/api/documents/{id}", anonymous)).isEqualTo("UNAUTHORIZED - NONE");
		assertThat(access(run, "GET", "/api/admin/users", staff)).isEqualTo("ALLOWED - SUSPECT");
		assertThat(access(run, "GET", "/api/admin/users", anonymous)).isEqualTo("UNKNOWN SERVER_ERROR NONE");
		assertThat(access(run, "DELETE", "/api/documents/{id}", admin)).isEqualTo("UNKNOWN NOT_SENT NONE");
		assertThat(access(run, "DELETE", "/api/documents/{id}", anonymous)).isEqualTo("UNKNOWN BAD_VALUE NONE");
		assertThat(access(run, "GET", "/api/health", anonymous)).isEqualTo("ALLOWED - NONE");
		assertThat(access(run, "GET", "/api/health", staff)).isEqualTo("UNKNOWN NOT_SENT NONE");
	}

	@Test
	@DisplayName("같은 역할에서 로그인에 실패한 계정의 허용은 판정에 넣지 않는다")
	void ignoresAccountThatFailedToLogIn() throws Exception {
		crawls = crawls.replace("\"ok\":true,\"pagesVisited\":[],", "\"ok\":false,\"pagesVisited\":[],");
		inventory = inventory.replace("\"disposable\":{", staff2 + ":{");
		assertThat(access(save(), "GET", "/api/admin/users", staff)).isEqualTo("FORBIDDEN - NONE");
	}

	@Test
	@DisplayName("경로와 쿼리의 형식과 예시 값, 정렬 키와 폴더를 저장한다")
	void savesParams() throws Exception {
		long run = save();
		assertThat(param(run, "/api/documents/{id}", "PATH", "id")).isEqualTo("number 1 1");
		assertThat(param(run, "/api/documents/{id}", "QUERY", "page")).isEqualTo("number 2 -");
		assertThat(param(run, "/api/auth/login", "BODY", "password")).isEqualTo("string [가림:비밀번호:9] -");
		assertThat(jdbc.queryForObject("select concat(host,' ',folder_path,' ',sort_key) from endpoints "
				+ "where crawl_run_id=? and method='GET' and path_template='/api/documents/{id}'", String.class, run))
				.isEqualTo("sample.test:8080 /documents documents/~id#1");
	}

	@Test
	@DisplayName("도착해서 찍은 화면만 진입으로 적고, 열어 보기만 한 화면은 미확인으로 남긴다")
	void separatesTriedFromEntered() throws Exception {
		long run = save();
		assertThat(view(run, "/admin", admin)).startsWith("ENTERED - screens/");
		assertThat(view(run, "/admin", staff)).isEqualTo("UNKNOWN 열었지만 도착을 확인하지 못함 -");
		assertThat(view(run, "/documents/{id}", staff)).isEqualTo("UNKNOWN 이 역할로 열지 않음 -");
		assertThat(view(run, "/", guest)).isEqualTo("UNKNOWN 로그인 실패 -");
	}

	@Test
	@DisplayName("변환하지 못하는 값이나 결과 폴더 밖의 경로가 있으면 아무것도 저장하지 않는다")
	void rollsBack() throws Exception {
		String good = replay;
		replay = good.replace("ERROR_5XX", "SOMETHING_NEW");
		long run = newRun();
		assertThatThrownBy(() -> save(run)).isInstanceOf(IllegalStateException.class);
		assertThat(count("screens where crawl_run_id=?", run)).isZero();
		replay = good;
		crawls = crawls.replace("screens/anonymous/root.jpg", "../../secret.jpg");
		assertThatThrownBy(() -> save(run)).isInstanceOf(IllegalStateException.class);
		assertThat(count("screens where crawl_run_id=?", run)).isZero();
	}

	private long save() throws Exception {
		long run = newRun();
		save(run);
		return run;
	}

	private long newRun() {
		jdbc.update("insert into crawl_runs(project_id,status,run_mode,config_snapshot_json,result_dir,requested_by,created_at) "
				+ "select id,'RUNNING','SAFE','{}','x',created_by,now() from projects where id=?", projectId);
		return lastId("crawl_runs");
	}

	private void save(long run) throws Exception {
		Files.writeString(dir.resolve("inventory.json"), inventory);
		Files.writeString(dir.resolve("03-crawls.json"), crawls);
		Files.writeString(dir.resolve("04-replay.json"), replay);
		saver.save(CrawlRun.builder().id(run).projectId(projectId).configSnapshotJson(snapshot).resultDir(dir.toString()).build());
	}

	private long role(String key, Integer rank) {
		jdbc.update("insert into target_roles(project_id,role_key,display_name,is_anonymous,rank_level) values (?,?,?,?,?)",
				projectId, key, key, rank == null, rank);
		return lastId("target_roles");
	}

	private long account(long roleId) {
		jdbc.update("insert into target_accounts(target_role_id,alias,is_disposable,login_id,password_enc,created_at,updated_at) "
				+ "values (?,'a',false,'a','x',now(),now())", roleId);
		return lastId("target_accounts");
	}

	private long lastId(String table) {
		return jdbc.queryForObject("select max(id) from " + table, Long.class);
	}

	private static Map<String, Object> snapshot(long roleId, Integer rank, String... names) {
		Map<String, Object> role = new LinkedHashMap<>();
		role.put("roleId", roleId);
		role.put("rankLevel", rank);
		role.put("isAnonymous", rank == null);
		role.put("accounts", List.of(names).stream()
				.map(n -> Map.of("accountId", Long.valueOf(n.substring(n.indexOf('#') + 1)), "alias", "a")).toList());
		return role;
	}

	private static String named(String text, String admin1, String staff1, String staff2, String guest1) {
		return text.replace("ADMIN1", admin1).replace("STAFF1", staff1).replace("STAFF2", staff2).replace("GUEST1", guest1);
	}

	private int count(String from, long run) {
		return jdbc.queryForObject("select count(*) from " + from, Integer.class, run);
	}

	private String access(long run, String method, String template, long roleId) {
		return jdbc.queryForObject("select concat(a.result,' ',ifnull(a.unknown_reason,'-'),' ',a.suspicion) from endpoint_role_access a "
				+ "join endpoints e on e.id=a.endpoint_id where e.crawl_run_id=? and e.method=? and e.path_template=? and a.target_role_id=?",
				String.class, run, method, template, roleId);
	}

	private String param(long run, String template, String location, String name) {
		return jdbc.queryForObject("select concat(p.value_type,' ',p.example_value,' ',ifnull(p.is_required,'-')) from endpoint_params p "
				+ "join endpoints e on e.id=p.endpoint_id where e.crawl_run_id=? and e.method<>'DELETE' and e.path_template=? and p.location=? and p.name=?",
				String.class, run, template, location, name);
	}

	private String view(long run, String template, long roleId) {
		return jdbc.queryForObject("select concat(v.access,' ',ifnull(v.unknown_reason,'-'),' ',ifnull(v.capture_file_key,'-')) "
				+ "from screen_role_views v join screens s on s.id=v.screen_id where s.crawl_run_id=? and s.route_template=? and v.target_role_id=?",
				String.class, run, template, roleId);
	}
}
