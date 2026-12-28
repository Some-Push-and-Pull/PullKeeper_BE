package com.pullkeeper.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pullkeeper.crawl.entity.CrawlRun;
import com.pullkeeper.view.service.CrawlResultSaver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 실제 MySQL에 저장되는 것과 실패하면 되돌리는 것만 확인. 변환 규칙은 단위 테스트에서 확인. 도커가 꺼져 있으면 건너뜀 */
@SpringBootTest(properties = {
		"app.target-account-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"spring.config.import=" })
@DirtiesContext
@Testcontainers(disabledWithoutDocker = true)
class CrawlResultSaveDbTest {

	/** 저장이 채우는 테이블 여섯 개의 줄 수 */
	private static final String COUNTS = """
			select concat_ws(' ', (select count(*) from screens), (select count(*) from screen_role_views),
			(select count(*) from endpoints), (select count(*) from endpoint_sources),
			(select count(*) from endpoint_params), (select count(*) from endpoint_role_access))""";
	private static final String INVENTORY = """
			[{"key":"GET /api/users/{id}","method":"GET","origin":"http://sample.test","template":"/api/users/{id}",
			  "byRole":{"admin#ACCOUNT":{"statuses":{"200":1}}},"samples":[{"url":"http://sample.test/api/users/1"}]}]""";
	private static final String CRAWLS = """
			[{"role":"admin#ACCOUNT","ok":true,"pagesVisited":["/users"],"screens":{"/users":"screens/users.jpg"}}]""";
	private static final String REPLAY = """
			{"results":[{"key":"GET /api/users/{id}","roles":{"anonymous":{"result":"RESULT"}}}]}""";

	@Container
	@ServiceConnection
	static MySQLContainer mysql = new MySQLContainer("mysql:8.0");

	@Autowired CrawlResultSaver saver;
	@Autowired JdbcTemplate jdbc;
	@TempDir Path dir;

	private CrawlRun run;
	private long account;

	@BeforeEach
	void prepare() {
		for (String table : List.of("endpoint_role_access", "endpoint_params", "endpoint_sources", "endpoints",
				"screen_role_views", "screens", "crawl_runs", "target_accounts", "target_roles", "projects", "users")) {
			jdbc.update("delete from " + table);
		}
		long user = insert("users", "insert into users(public_id,login_id,email,password_hash,created_at,updated_at) "
				+ "values (uuid(),'tester','tester@example.com','x',now(),now())");
		long project = insert("projects", "insert into projects(name,target_base_url,default_run_mode,created_by,created_at,updated_at) "
				+ "values ('p','http://sample.test','SAFE',?,now(),now())", user);
		String role = "insert into target_roles(project_id,role_key,display_name,is_anonymous,rank_level) values (?,?,?,?,?)";
		long admin = insert("target_roles", role, project, "admin", "관리자", false, 1);
		long anonymous = insert("target_roles", role, project, "anonymous", "비로그인", true, null);
		account = insert("target_accounts", "insert into target_accounts(target_role_id,alias,is_disposable,login_id,password_enc,created_at,updated_at) "
				+ "values (?,'a',false,'a','x',now(),now())", admin);
		long runId = insert("crawl_runs", "insert into crawl_runs(project_id,status,run_mode,config_snapshot_json,result_dir,requested_by,created_at) "
				+ "values (?,'RUNNING','SAFE','{}','x',?,now())", project, user);
		run = CrawlRun.builder().id(runId).projectId(project).resultDir(dir.toString()).configSnapshotJson(Map.of("roles", List.of(
				Map.of("roleId", admin, "rankLevel", 1, "isAnonymous", false, "accounts", List.of(Map.of("accountId", account))),
				Map.of("roleId", anonymous, "isAnonymous", true, "accounts", List.of())))).build();
	}

	@Test
	@DisplayName("엔진 결과를 여섯 테이블에 저장한다")
	void savesRows() throws Exception {
		save("ALLOW");
		assertThat(jdbc.queryForObject(COUNTS, String.class)).isEqualTo("1 2 1 1 1 2");
		assertThat(jdbc.queryForList("select concat(result,' ',suspicion) from endpoint_role_access order by target_role_id", String.class))
				.containsExactly("ALLOWED NONE", "ALLOWED SUSPECT");
	}

	@Test
	@DisplayName("화면을 넣은 뒤 API를 변환하다 실패하면 아무것도 남지 않는다")
	void rollsBack() {
		assertThatThrownBy(() -> save("SOMETHING_NEW")).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("GET /api/users/{id}");
		assertThat(jdbc.queryForObject(COUNTS, String.class)).isEqualTo("0 0 0 0 0 0");
	}

	private void save(String result) throws Exception {
		Files.writeString(dir.resolve("inventory.json"), INVENTORY.replace("ACCOUNT", "" + account));
		Files.writeString(dir.resolve("03-crawls.json"), CRAWLS.replace("ACCOUNT", "" + account));
		Files.writeString(dir.resolve("04-replay.json"), REPLAY.replace("RESULT", result));
		saver.save(run);
	}

	private long insert(String table, String sql, Object... values) {
		jdbc.update(sql, values);
		return jdbc.queryForObject("select max(id) from " + table, Long.class);
	}
}
