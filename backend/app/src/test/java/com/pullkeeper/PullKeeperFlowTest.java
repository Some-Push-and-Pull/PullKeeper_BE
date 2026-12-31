package com.pullkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.crypto.AccountPasswordCipher;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제 MySQL을 도커로 잠깐 띄워 프로젝트와 구조 파악 흐름을 확인한다. 도커가 꺼져 있으면 건너뛴다.
 * 서버가 켜지는 것만으로 ERD의 SQL과 엔티티가 맞는지도 확인된다 (ddl-auto: validate).
 */
@SpringBootTest(properties = {
		"app.target-account-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"spring.config.import=",
		"app.crawler.jar=target/fake-engine.jar",
		"app.crawler.result-root=target/crawl-results",
		"app.crawler.runnable-hosts=localhost",
		"app.crawler.poll=200ms",
		"app.crawler.stall-limit=2s" })
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class PullKeeperFlowTest {

	@Container
	@ServiceConnection
	static MySQLContainer mysql = new MySQLContainer("mysql:8.0");

	/** 엔진은 java -jar로 실행하므로 테스트용 클래스도 jar로 묶어 둔다 */
	@BeforeAll
	static void packFakeEngine() throws Exception {
		Manifest manifest = new Manifest();
		manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
		manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, FakeEngine.class.getName());
		try (var jar = new JarOutputStream(Files.newOutputStream(Path.of("target/fake-engine.jar")), manifest);
				var type = FakeEngine.class.getResourceAsStream("FakeEngine.class")) {
			jar.putNextEntry(new JarEntry("com/pullkeeper/FakeEngine.class"));
			type.transferTo(jar);
		}
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired AccountPasswordCipher cipher;
	@Autowired UserRepository users;

	private MockHttpServletResponse call(HttpMethod method, String path, Object body, String user)
			throws Exception {
		var request = MockMvcRequestBuilders.request(method, path);
		if (body != null) {
			request.contentType(MediaType.APPLICATION_JSON)
					.content(body instanceof String s ? s : JSON.writeValueAsString(body));
		}
		if (user != null) {
			request.with(SecurityMockMvcRequestPostProcessors.user(user));
		}
		return mvc.perform(request).andReturn().getResponse();
	}

	private static JsonNode json(MockHttpServletResponse response) throws Exception {
		return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
	}

	private static String errorCode(MockHttpServletResponse response) throws Exception {
		return json(response).get("error").get("code").asString();
	}

	/** 새 회원을 만들고, 그 회원으로 요청을 보낼 때 쓸 public_id를 돌려준다 */
	private String newUser() {
		String id = UUID.randomUUID().toString();
		return users.save(User.builder().publicId(id).loginId("u" + id.substring(0, 8))
				.email(id + "@example.com").passwordHash("x").build())
				.getPublicId();
	}

	private static String project(String name, String url, String alias2) {
		return """
				{"name":"%s","targetBaseUrl":"%s","excludedPaths":["admin/*"],"defaultRunMode":"SAFE","roles":[
				 {"displayName":"관리자","accounts":[{"alias":"admin","loginId":"a","password":"같은비번","isDisposable":false}]},
				 {"displayName":"사원","accounts":[{"alias":"%s","loginId":"b","password":"같은비번","isDisposable":true}]}]}
				""".formatted(name, url, alias2);
	}

	@Test
	@DisplayName("프로젝트는 역할, 계정과 함께 저장되고 만든 회원만 본다")
	void projectIsVisibleOnlyToOwner() throws Exception {
		String mine = newUser();
		String others = newUser();
		MockHttpServletResponse created = call(HttpMethod.POST, "/projects",
				project("PushMe 진단", "http://pushme.test:5173/", "staff1"), mine);
		assertThat(created.getStatus()).isEqualTo(201);
		long id = json(created).get("data").get("projectId").asLong();

		JsonNode detail = json(call(HttpMethod.GET, "/projects/" + id, null, mine)).get("data");
		assertThat(detail.get("targetBaseUrl").asString()).isEqualTo("http://pushme.test:5173");
		assertThat(detail.get("excludedPaths").get(0).asString()).isEqualTo("/admin/*");
		assertThat(json(call(HttpMethod.GET, "/projects", null, mine)).get("data").get("projects")).hasSize(1);
		assertThat(json(call(HttpMethod.GET, "/projects", null, others)).get("data").get("projects")).isEmpty();
		MockHttpServletResponse denied = call(HttpMethod.GET, "/projects/" + id, null, others);
		assertThat(denied.getStatus()).isEqualTo(404);
		assertThat(errorCode(denied)).isEqualTo("PROJECT_NOT_FOUND");

		assertThat(jdbc.queryForList("select role_key from target_roles where project_id=? order by id", String.class, id))
				.containsExactly("role1", "role2", "anonymous");
		var stored = jdbc.queryForList("select a.password_enc from target_accounts a join target_roles r "
				+ "on r.id=a.target_role_id where r.project_id=?", byte[].class, id);
		assertThat(stored.get(0)).isNotEqualTo(stored.get(1));
		assertThat(stored).allMatch(enc -> cipher.decrypt(enc).equals("같은비번"));

		// 최근 실행은 가장 나중 것 하나만 붙는다
		for (String status : new String[] { "DONE", "RUNNING" }) {
			jdbc.update("insert into crawl_runs(project_id,status,run_mode,config_snapshot_json,result_dir,requested_by,created_at) "
					+ "select id,?,'SAFE','{}','x',created_by,now() from projects where id=?", status, id);
		}
		JsonNode list = json(call(HttpMethod.GET, "/projects", null, mine)).get("data").get("projects");
		assertThat(list).hasSize(1);
		assertThat(list.get(0).get("latestRun").get("status").asString()).isEqualTo("RUNNING");
	}

	private long newProject(String user, String url) throws Exception {
		return json(call(HttpMethod.POST, "/projects", project("p", url, "staff1"), user))
				.get("data").get("projectId").asLong();
	}

	/** CRAWL-001 요청. 두 모드 모두 확인한 주소를 함께 보낸다 */
	private static Map<String, String> confirmed(String mode, String url) {
		return Map.of("mode", mode, "confirmedTargetUrl", url);
	}

	private MockHttpServletResponse startCrawl(String user, long projectId, Object body) throws Exception {
		return call(HttpMethod.POST, "/projects/" + projectId + "/crawl-runs", body, user);
	}

	/** 실행이 끝날 때까지 기다렸다가 CRAWL-003의 응답을 돌려준다 */
	private JsonNode crawl(String user, long projectId, Object body) throws Exception {
		MockHttpServletResponse started = startCrawl(user, projectId, body);
		assertThat(started.getStatus()).isEqualTo(201);
		assertThat(json(started).get("data").get("status").asString()).isEqualTo("QUEUED");
		return waitUntilFinished(user, json(started).get("data").get("crawlRunId").asLong());
	}

	private long queued(String user, long projectId, String url) throws Exception {
		return json(startCrawl(user, projectId, confirmed("SAFE", url))).get("data").get("crawlRunId").asLong();
	}

	private JsonNode waitUntilFinished(String user, long runId) throws Exception {
		for (int i = 0; i < 150; i++) {
			JsonNode run = json(call(HttpMethod.GET, "/crawl-runs/" + runId, null, user)).get("data");
			if (!run.get("finishedAt").isNull()) {
				return run;
			}
			Thread.sleep(200);
		}
		throw new AssertionError("실행이 끝나지 않았습니다. runId=" + runId);
	}

	private Path resultDir(JsonNode run) {
		return Path.of(jdbc.queryForObject("select result_dir from crawl_runs where id=?", String.class,
				run.get("crawlRunId").asLong()));
	}

	@Test
	@DisplayName("구조 파악은 엔진을 실행해 DONE으로 끝나고, 비밀번호가 든 설정 파일을 남기지 않는다")
	void crawlRunsEngine() throws Exception {
		String me = newUser();
		long id = newProject(me, "http://localhost:9/ok");
		JsonNode run = crawl(me, id, confirmed("SAFE", "http://localhost:9/ok"));
		assertThat(run.get("status").asString()).isEqualTo("DONE");
		assertThat(run.get("progress").get("phase").asString()).isEqualTo("crawl");
		assertThat(run.get("blockedHosts").toString()).contains("fonts.example.com", "\"count\":2");
		assertThat(run.get("progress").get("roles").toString())
				.contains("\"WAITING\"", "\"RUNNING\"", "\"DONE\"", "\"screenCount\":7");

		Path dir = resultDir(run);
		assertThat(dir.resolve("config.json")).doesNotExist();
		JsonNode config = JSON.readTree(Files.readString(dir.resolve("seen.json")));
		assertThat(config.get("roles")).hasSize(3);
		assertThat(config.get("roles").get(0).get("level").asInt()).isEqualTo(2);
		assertThat(config.get("roles").get(0).get("password").asString()).isEqualTo("같은비번");
		// 안전 모드는 엔진이 조회만 보내게 하고, 폼은 눌러서 막은 요청을 기록하게 한다
		assertThat(config.get("crawl").get("readOnly").asBoolean()).isTrue();
		assertThat(config.get("crawl").get("submitForms").asBoolean()).isTrue();
		assertThat(config.get("crawl").get("excludedPaths").get(0).asString()).isEqualTo("/admin/*");
		assertThat(config.get("crawl").get("destructivePhase").asBoolean()).isFalse();
		assertThat(config.get("replay").get("allowUnsafeMethods").asBoolean()).isFalse();
		// 역할의 이름과 직급 순서, 계정 별칭은 남기고 비밀번호는 남기지 않는다
		long runId = run.get("crawlRunId").asLong();
		String snapshot = jdbc.queryForObject("select cast(config_snapshot_json as char) from crawl_runs where id=?",
				String.class, runId);
		assertThat(snapshot).doesNotContain("같은비번");
		JsonNode roles = JSON.readTree(snapshot).get("roles");
		assertThat(roles).hasSize(3);
		assertThat(roles.get(0).get("displayName").asString()).isEqualTo("관리자");
		assertThat(roles.get(1).get("rankLevel").asInt()).isEqualTo(2);
		assertThat(roles.get(1).get("accounts").get(0).get("alias").asString()).isEqualTo("staff1");

		// 완료되면 마지막 성공 실행이 바뀌고, 실행 기록에 화면 수와 API 수가 보인다
		assertThat(json(call(HttpMethod.GET, "/projects/" + id, null, me)).get("data").get("currentCrawlRunId").asLong())
				.isEqualTo(runId);
		jdbc.update("insert into screens(crawl_run_id,route_template,segment_count,sort_key) values (?,'/a',1,'a'),(?,'/b',1,'b')",
				runId, runId);
		jdbc.update("insert into endpoints(crawl_run_id,method,host,path_template,folder_path,sort_key,is_verified,is_common) "
				+ "values (?,'GET','h','/api/a','/api','a',true,false)", runId);
		JsonNode runs = json(call(HttpMethod.GET, "/projects/" + id + "/crawl-runs", null, me)).get("data").get("runs");
		assertThat(runs).hasSize(1);
		assertThat(runs.get(0).get("requestedBy").asString()).isEqualTo("u" + me.substring(0, 8));
		assertThat(runs.get(0).get("screenTotal").asInt()).isEqualTo(2);
		assertThat(runs.get(0).get("endpointTotal").asInt()).isEqualTo(1);
		assertThat(errorCode(call(HttpMethod.GET, "/crawl-runs/" + run.get("crawlRunId").asLong(), null,
				newUser()))).isEqualTo("RUN_NOT_FOUND");
	}

	@Test
	@DisplayName("대상 웹에 접속하지 못하면 엔진이 적은 이유로 FAILED가 되고, 이전에 성공한 결과를 계속 보여 준다")
	void unreachableTargetKeepsLastResult() throws Exception {
		String me = newUser();
		long id = newProject(me, "http://localhost:9/ok");
		long done = crawl(me, id, confirmed("SAFE", "http://localhost:9/ok")).get("crawlRunId").asLong();
		jdbc.update("update projects set target_base_url='http://localhost:9/down' where id=?", id);

		JsonNode run = crawl(me, id, confirmed("SAFE", "http://localhost:9/down"));
		assertThat(run.get("status").asString()).isEqualTo("FAILED");
		assertThat(run.get("errorMessage").asString()).isEqualTo("대상 웹에 접속할 수 없습니다.");
		assertThat(json(call(HttpMethod.GET, "/projects/" + id, null, me)).get("data").get("currentCrawlRunId").asLong())
				.isEqualTo(done);
	}

	@Test
	@DisplayName("엔진이 오류로 끝나거나 멈추면 FAILED가 되고, 엔진이 띄운 프로세스까지 꺼진다")
	void crawlFailsWhenEngineDies() throws Exception {
		String me = newUser();
		JsonNode failed = crawl(me, newProject(me, "http://localhost:9/fail"), confirmed("SAFE", "http://localhost:9/fail"));
		assertThat(failed.get("status").asString()).isEqualTo("FAILED");
		String failedProject = "/projects/" + failed.get("projectId").asLong();
		assertThat(json(call(HttpMethod.GET, failedProject, null, me)).get("data").get("currentCrawlRunId").isNull()).isTrue();
		JsonNode failedRun = json(call(HttpMethod.GET, failedProject + "/crawl-runs", null, me)).get("data").get("runs").get(0);
		assertThat(failedRun.get("screenTotal").isNull()).isTrue();
		assertThat(resultDir(failed).resolve("config.json")).doesNotExist();

		JsonNode hung = crawl(me, newProject(me, "http://localhost:9/hang"), confirmed("SAFE", "http://localhost:9/hang"));
		assertThat(hung.get("status").asString()).isEqualTo("FAILED");
		assertThat(hung.get("errorMessage").asString()).contains("반응이 없어");
		assertThat(resultDir(hung).resolve("config.json")).doesNotExist();
		long child = Long.parseLong(Files.readString(resultDir(hung).resolve("child.pid")));
		// 끄라는 신호를 보낸 뒤 실제로 사라지기까지 잠깐 걸릴 수 있다
		ProcessHandle.of(child).ifPresent(p -> p.onExit().orTimeout(5, TimeUnit.SECONDS).join());
	}

	@Test
	@DisplayName("여러 프로젝트를 연달아 시작하면 하나씩 돌고, 앞이 완료되거나 실패하면 다음이 자동으로 시작된다")
	void queuedRunsStartOneByOne() throws Exception {
		String me = newUser();
		// 멈춰서 실패, 오류로 실패, 완료, 완료
		List<String> urls = Stream.of("hang", "fail", "ok", "ok").map(path -> "http://localhost:9/" + path).toList();
		List<Long> runs = new ArrayList<>();
		for (String url : urls) {
			runs.add(queued(me, newProject(me, url), url));
		}
		JsonNode last = json(call(HttpMethod.GET, "/crawl-runs/" + runs.get(3), null, me)).get("data");
		assertThat(last.get("status").asString()).isEqualTo("QUEUED");
		assertThat(last.get("queuePosition").asInt()).isGreaterThanOrEqualTo(2);

		List<String> statuses = new ArrayList<>();
		JsonNode before = null;
		for (long runId : runs) {
			JsonNode run = waitUntilFinished(me, runId);
			statuses.add(run.get("status").asString());
			if (before != null) {
				assertThat(LocalDateTime.parse(run.get("startedAt").asString()))
						.isAfterOrEqualTo(LocalDateTime.parse(before.get("finishedAt").asString()));
			}
			before = run;
		}
		assertThat(statuses).containsExactly("FAILED", "FAILED", "DONE", "DONE");
	}

	@Test
	@DisplayName("대기 중에 추가한 역할은 쓰지 않고 지운 역할은 그대로 쓰며, 로그인 ID와 비밀번호는 고친 값을 쓴다")
	void waitingRunKeepsItsRoles() throws Exception {
		String me = newUser();
		queued(me, newProject(me, "http://localhost:9/hang"), "http://localhost:9/hang");
		long id = newProject(me, "http://localhost:9/ok");
		long runId = queued(me, id, "http://localhost:9/ok");
		JsonNode admin = json(call(HttpMethod.GET, "/projects/" + id + "/roles", null, me)).get("data").get("roles").get(0);
		// 새 역할을 맨 위에 넣고, 관리자는 로그인 정보를 고치고, 사원은 지운다
		assertThat(call(HttpMethod.PUT, "/projects/" + id + "/roles", """
				{"roles":[
				 {"displayName":"새 역할","accounts":[{"alias":"new1","loginId":"n","password":"새비번","isDisposable":false}]},
				 {"roleId":%d,"displayName":"관리자","accounts":[{"accountId":%d,"alias":"admin","loginId":"고친아이디","password":"고친비번","isDisposable":false}]}]}
				""".formatted(admin.get("roleId").asLong(), admin.get("accounts").get(0).get("accountId").asLong()), me).getStatus())
				.isEqualTo(200);
		assertThat(jdbc.queryForObject("select status from crawl_runs where id=?", String.class, runId)).isEqualTo("QUEUED");

		JsonNode run = waitUntilFinished(me, runId);
		assertThat(run.get("status").asString()).isEqualTo("DONE");
		JsonNode roles = JSON.readTree(Files.readString(resultDir(run).resolve("seen.json"))).get("roles");
		assertThat(roles.valueStream().map(r -> r.get("name").asString().split("#")[0] + " " + r.get("level").asInt()))
				.containsExactly("role1 2", "role2 1", "anonymous 0");
		assertThat(roles.get(0).get("username").asString()).isEqualTo("고친아이디");
		assertThat(roles.get(0).get("password").asString()).isEqualTo("고친비번");
		assertThat(roles.get(1).get("username").asString()).isEqualTo("b");
	}

	@Test
	@DisplayName("허용하지 않은 웹, 확인하지 않은 주소, 겹친 실행은 시작하지 않는다")
	void crawlIsGuarded() throws Exception {
		String me = newUser();
		assertThat(errorCode(startCrawl(me, newProject(me, "http://a.test"), confirmed("SAFE", "http://a.test"))))
				.isEqualTo("TARGET_NOT_RUNNABLE");
		long id = newProject(me, "http://localhost:9/ok");
		assertThat(errorCode(startCrawl(me, id, "{}"))).isEqualTo("INVALID_MODE");
		for (String mode : List.of("SAFE", "FULL")) {
			assertThat(errorCode(startCrawl(me, id, Map.of("mode", mode)))).isEqualTo("TARGET_NOT_CONFIRMED");
			assertThat(errorCode(startCrawl(me, id, confirmed(mode, "http://localhost:8")))).isEqualTo("TARGET_NOT_CONFIRMED");
		}
		assertThat(errorCode(startCrawl(newUser(), id, confirmed("SAFE", "http://localhost:9/ok")))).isEqualTo("PROJECT_NOT_FOUND");

		// 동시에 여러 번 눌러도 하나만 들어간다
		long busy = newProject(me, "http://localhost:9/hang");
		List<Integer> statuses = IntStream.range(0, 6).parallel().mapToObj(i -> {
			try {
				return startCrawl(me, busy, confirmed("SAFE", "http://localhost:9/hang")).getStatus();
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}).toList();
		assertThat(statuses).containsOnlyOnce(201).contains(409).hasSize(6);
	}

	@Test
	@DisplayName("실행 중에 취소한 실행은 엔진이 끝나도 완료로 덮이지 않는다")
	void canceledRunStaysCanceled() throws Exception {
		String me = newUser();
		long id = newProject(me, "http://localhost:9/hang");
		long runId = json(startCrawl(me, id, confirmed("SAFE", "http://localhost:9/hang"))).get("data").get("crawlRunId").asLong();
		for (int i = 0; i < 150 && jdbc.update(
				"update crawl_runs set status='CANCELED' where id=? and status='RUNNING'", runId) == 0; i++) {
			Thread.sleep(200);
		}
		Thread.sleep(4000); // 엔진이 멈춘 것으로 보고 끝낼 때까지 기다린다 (stall-limit 2초)
		assertThat(jdbc.queryForObject("select status from crawl_runs where id=?", String.class, runId)).isEqualTo("CANCELED");
	}

	@Test
	@DisplayName("에러는 모두 같은 모양이다")
	void errorsShareOneShape() throws Exception {
		String me = newUser();
		assertThat(errorCode(call(HttpMethod.GET, "/projects", null, null))).isEqualTo("UNAUTHORIZED");
		assertThat(errorCode(call(HttpMethod.GET, "/nowhere", null, me))).isEqualTo("NOT_FOUND");
		assertThat(errorCode(call(HttpMethod.GET, "/projects/abc", null, me))).isEqualTo("VALIDATION_ERROR");
		assertThat(errorCode(call(HttpMethod.PUT, "/projects", null, me))).isEqualTo("METHOD_NOT_ALLOWED");
		assertThat(errorCode(call(HttpMethod.POST, "/projects", "{", me))).isEqualTo("VALIDATION_ERROR");
		assertThat(errorCode(call(HttpMethod.POST, "/projects", project("p".repeat(101), "http://a.test", "s"), me)))
				.isEqualTo("VALIDATION_ERROR");
		assertThat(errorCode(call(HttpMethod.POST, "/projects", project("p", "ftp://a.test", "s"), me)))
				.isEqualTo("INVALID_TARGET_URL");
		assertThat(errorCode(call(HttpMethod.POST, "/projects", project("p", "http://a.test", "admin"), me)))
				.isEqualTo("DUPLICATED_NAME");
	}
}
