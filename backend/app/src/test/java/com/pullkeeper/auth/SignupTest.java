package com.pullkeeper.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** AUTH-001 회원가입을 실제 MySQL로 확인. UNIQUE와 대소문자 구분은 MySQL에서만 확인됨 */
@SpringBootTest(properties = {
		"app.target-account-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"app.crawler.result-root=target/crawl-results" })
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(OutputCaptureExtension.class)
class SignupTest {

	private static final String PASSWORD = "Dummy-pass-01";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Container
	@ServiceConnection
	static MySQLContainer mysql = new MySQLContainer("mysql:8.0");

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired UserRepository users;
	@MockitoSpyBean PasswordEncoder encoder;

	private static String newId() {
		return "u" + UUID.randomUUID().toString().substring(0, 8);
	}

	private MockHttpServletResponse signup(String loginId, String email, String password) throws Exception {
		Map<String, String> body = new HashMap<>();
		body.put("loginId", loginId);
		body.put("email", email);
		body.put("password", password);
		return mvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON)
				.content(JSON.writeValueAsString(body))).andReturn().getResponse();
	}

	private static String text(MockHttpServletResponse response) throws Exception {
		return response.getContentAsString(StandardCharsets.UTF_8);
	}

	private static void assertAccepted(MockHttpServletResponse response) throws Exception {
		assertThat(response.getStatus()).isEqualTo(202);
		assertThat(text(response)).isEqualTo("{\"data\":null}");
	}

	private int countByEmail(String email) {
		return jdbc.queryForObject("select count(*) from users where email=?", Integer.class, email);
	}

	@Test
	@DisplayName("새로 가입하면 202이고, 비밀번호는 해시로만 저장되며 로그에 남지 않는다")
	void createsAccount(CapturedOutput output) throws Exception {
		String id = newId();
		assertAccepted(signup(id, id + "@example.com", PASSWORD));

		User user = users.findByLoginId(id).orElseThrow();
		assertThat(user.getEmail()).isEqualTo(id + "@example.com");
		assertThat(UUID.fromString(user.getPublicId())).hasToString(user.getPublicId());
		assertThat(user.getPasswordHash()).startsWith("$2").doesNotContain(PASSWORD);
		assertThat(encoder.matches(PASSWORD, user.getPasswordHash())).isTrue();
		assertThat(output.getAll()).doesNotContain(PASSWORD);
	}

	@Test
	@DisplayName("이미 가입된 이메일도 응답이 같고, 새 계정을 만들거나 원래 계정을 바꾸지 않는다")
	void hidesUsedEmail() throws Exception {
		String first = newId();
		String second = newId();
		assertAccepted(signup(first, first + "@example.com", PASSWORD));
		String hash = users.findByLoginId(first).orElseThrow().getPasswordHash();
		clearInvocations(encoder);

		assertAccepted(signup(second, "  " + first.toUpperCase() + "@Example.COM ", "Other-pass-02"));

		verify(encoder).encode("Other-pass-02");
		assertThat(users.findByLoginId(second)).isEmpty();
		assertThat(countByEmail(first + "@example.com")).isEqualTo(1);
		assertThat(users.findByLoginId(first).orElseThrow().getPasswordHash()).isEqualTo(hash);
	}

	@Test
	@DisplayName("이미 쓰는 아이디는 이메일과 상관없이 409다")
	void rejectsUsedLoginId() throws Exception {
		String id = newId();
		assertAccepted(signup(id, id + "@example.com", PASSWORD));
		for (String email : new String[] { newId() + "@example.com", id + "@example.com" }) {
			MockHttpServletResponse response = signup(id, email, PASSWORD);
			assertThat(response.getStatus()).as(email).isEqualTo(409);
			assertThat(text(response)).isEqualTo(
					"{\"error\":{\"code\":\"LOGIN_ID_DUPLICATED\",\"message\":\"이미 쓰는 아이디입니다.\"}}");
		}
	}

	@Test
	@DisplayName("형식이 틀리면 400과 틀린 칸을 알려 주고, 저장하거나 비밀번호를 로그에 남기지 않는다")
	void rejectsInvalidInput(CapturedOutput output) throws Exception {
		String email = newId() + "@example.com";
		List<String[]> cases = new ArrayList<>();
		for (String id : new String[] { null, "", "abc", "a".repeat(21), "Tester01", "한글아이디", "abc def", "a@b.com" }) {
			cases.add(new String[] { "loginId", id, email, PASSWORD });
		}
		for (String wrong : new String[] { null, "", "not-an-email", "a".repeat(250) + "@example.com" }) {
			cases.add(new String[] { "email", newId(), wrong, PASSWORD });
		}
		for (String password : new String[] { null, "", "abc-123", "a1".repeat(32) + "a", "onlyletters", "1234567890",
				"!@#$%^&*()", "비밀번호password1", "secret pass1", " secret-pass1", "secret-pass1 " }) {
			cases.add(new String[] { "password", newId(), email, password });
		}
		long before = users.count();

		for (String[] c : cases) {
			MockHttpServletResponse response = signup(c[1], c[2], c[3]);
			assertThat(response.getStatus()).as(String.join(" / ", c[0], c[1], c[2], c[3])).isEqualTo(400);
			JsonNode error = JSON.readTree(text(response)).get("error");
			assertThat(error.get("code").asString()).isEqualTo("VALIDATION_ERROR");
			assertThat(error.get("message").asString()).startsWith(c[0] + ": ");
		}
		assertThat(users.count()).isEqualTo(before);
		assertThat(output.getAll()).doesNotContain(PASSWORD, "secret-pass1", "secret pass1");
	}

	@Test
	@DisplayName("규칙의 끝에 걸친 값으로 가입할 수 있다")
	void acceptsBoundaryValues() throws Exception {
		String suffix = newId().substring(1);
		assertAccepted(signup("a_" + suffix.substring(0, 2), newId() + "@example.com", "abcdef12"));
		assertAccepted(signup(suffix + "_" + "a".repeat(11), newId() + "@example.com", "a1".repeat(32)));
	}

	/** 요청 여러 개를 한꺼번에 보내고 상태 코드를 모음 */
	private List<Integer> signupTogether(int count, IntFunction<String[]> idAndEmail) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(count);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Integer>> waiting = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				String[] values = idAndEmail.apply(i);
				waiting.add(pool.submit(() -> {
					start.await();
					return signup(values[0], values[1], PASSWORD).getStatus();
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> result : waiting) {
				statuses.add(result.get(30, TimeUnit.SECONDS));
			}
			return statuses;
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	@DisplayName("같은 아이디로 동시에 가입하면 하나만 202이고 나머지는 409다")
	void oneWinnerForSameLoginId() throws Exception {
		String id = newId();
		List<Integer> statuses = signupTogether(8, i -> new String[] { id, id + i + "@example.com" });
		assertThat(Collections.frequency(statuses, 202)).as(statuses.toString()).isEqualTo(1);
		assertThat(Collections.frequency(statuses, 409)).as(statuses.toString()).isEqualTo(7);
	}

	@Test
	@DisplayName("같은 이메일로 동시에 가입하면 모두 202이고 계정은 하나다")
	void oneAccountForSameEmail() throws Exception {
		String email = newId() + "@example.com";
		// 모두 해시를 끝낸 뒤 함께 이메일을 조회하게 맞춤. 조회는 통과하고 저장에서 겹치는 경우를 만들기 위함
		CyclicBarrier hashed = new CyclicBarrier(8);
		doAnswer(call -> {
			Object hash = call.callRealMethod();
			hashed.await(30, TimeUnit.SECONDS);
			return hash;
		}).when(encoder).encode(PASSWORD);

		assertThat(signupTogether(8, i -> new String[] { newId(), email })).containsOnly(202);
		assertThat(countByEmail(email)).isEqualTo(1);
	}
}
