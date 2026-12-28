package com.pullkeeper.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** AUTH-002 로그인을 실제 MySQL과 Redis로 확인 */
@SpringBootTest(properties = {
		"app.target-account-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"app.crawler.result-root=target/crawl-results" })
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(OutputCaptureExtension.class)
class LoginTest {

	private static final String PASSWORD = "Dummy-pass-01";
	private static final String WRONG = "Wrong-pass-99";
	private static final String INVALID_BODY =
			"{\"error\":{\"code\":\"INVALID_CREDENTIALS\",\"message\":\"아이디 또는 비밀번호가 올바르지 않습니다.\"}}";
	private static final String LOCKED_BODY =
			"{\"error\":{\"code\":\"ACCOUNT_LOCKED\",\"message\":\"계정이 잠겼습니다. 15분 뒤에 다시 시도하세요.\"}}";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Container
	@ServiceConnection
	static MySQLContainer mysql = new MySQLContainer("mysql:8.0");

	@Container
	static GenericContainer<?> redisServer = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

	@DynamicPropertySource
	static void redisAddress(DynamicPropertyRegistry registry) {
		registry.add("spring.data.redis.host", redisServer::getHost);
		registry.add("spring.data.redis.port", () -> redisServer.getMappedPort(6379));
	}

	@Autowired MockMvc mvc;
	@Autowired StringRedisTemplate redis;
	@Autowired UserRepository users;
	@MockitoSpyBean PasswordEncoder encoder;

	private static String newId() {
		return "u" + UUID.randomUUID().toString().substring(0, 8);
	}

	private String newUser() {
		String id = newId();
		users.save(User.builder().publicId(UUID.randomUUID().toString()).loginId(id).email(id + "@example.com")
				.passwordHash(encoder.encode(PASSWORD)).build());
		return id;
	}

	private MockHttpServletResponse login(String loginId, String password) throws Exception {
		Map<String, String> body = new HashMap<>();
		body.put("loginId", loginId);
		body.put("password", password);
		return mvc.perform(post("/api/auth/login").contextPath("/api").contentType(MediaType.APPLICATION_JSON)
				.content(JSON.writeValueAsString(body))).andReturn().getResponse();
	}

	private static String text(MockHttpServletResponse response) throws Exception {
		return response.getContentAsString(StandardCharsets.UTF_8);
	}

	private void assertRejected(String loginId, String password, int status, String body) throws Exception {
		MockHttpServletResponse response = login(loginId, password);
		assertThat(response.getStatus()).as(loginId).isEqualTo(status);
		assertThat(text(response)).as(loginId).isEqualTo(body);
		assertThat(response.getCookie("pk_refresh")).as(loginId).isNull();
	}

	private static String sha256(String value) throws Exception {
		return HexFormat.of().formatHex(
				MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	@DisplayName("로그인하면 access token은 본문으로, refresh token은 쿠키로만 나가고 로그에 남지 않는다")
	void issuesTokens(CapturedOutput output) throws Exception {
		String id = newUser();
		assertThat(users.findByLoginId(id).orElseThrow().getLastLoginAt()).isNull();

		MockHttpServletResponse response = login(id, PASSWORD);

		assertThat(response.getStatus()).isEqualTo(200);
		String accessToken = JSON.readTree(text(response)).get("data").get("accessToken").asString();
		assertThat(text(response)).isEqualTo(
				"{\"data\":{\"accessToken\":\"" + accessToken + "\",\"displayName\":\"" + id + "\"}}");
		assertThat(mvc.perform(get("/projects").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andReturn().getResponse().getStatus()).isEqualTo(200);

		Cookie cookie = response.getCookie("pk_refresh");
		assertThat(cookie.isHttpOnly()).isTrue();
		assertThat(cookie.getSecure()).isTrue();
		assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
		assertThat(cookie.getPath()).isEqualTo("/api/auth");
		assertThat(cookie.getMaxAge()).isEqualTo(1_209_600);

		assertThat(users.findByLoginId(id).orElseThrow().getLastLoginAt()).isNotNull();
		assertThat(output.getAll()).doesNotContain(PASSWORD, accessToken, cookie.getValue());
	}

	@Test
	@DisplayName("refresh token은 해시로만 Redis에 14일 동안 저장된다")
	void storesOnlyHash() throws Exception {
		String id = newUser();
		String publicId = users.findByLoginId(id).orElseThrow().getPublicId();
		String first = login(id, PASSWORD).getCookie("pk_refresh").getValue();
		String second = login(id, PASSWORD).getCookie("pk_refresh").getValue();

		assertThat(first).hasSize(43).isNotEqualTo(second);
		for (String token : List.of(first, second)) {
			String key = "refresh:token:" + sha256(token);
			assertThat(redis.opsForHash().entries(key)).isEqualTo(Map.of("publicId", publicId));
			assertThat(redis.getExpire(key)).isBetween(1_209_500L, 1_209_600L);
			assertThat(redis.keys("*" + token + "*")).isEmpty();
		}
		assertThat(redis.opsForZSet().range("refresh:user:" + publicId, 0, -1))
				.containsExactlyInAnyOrder(sha256(first), sha256(second));
	}

	@Test
	@DisplayName("없는 아이디, 틀린 비밀번호, 이메일로 로그인은 응답이 같고 모두 비밀번호를 한 번 대조한다")
	void hidesReason() throws Exception {
		String id = newUser();
		String[][] cases = { { newId(), PASSWORD }, { id, WRONG }, { id + "@example.com", PASSWORD },
				{ id + "\u200B", PASSWORD }, { "한글아이디", PASSWORD } };
		for (String[] c : cases) {
			clearInvocations(encoder);
			assertRejected(c[0], c[1], 401, INVALID_BODY);
			verify(encoder).matches(any(), any());
		}
	}

	@Test
	@DisplayName("5번째까지 401이고 6번째부터는 맞는 비밀번호여도 대조하지 않고 423이다. 없는 아이디도 같다")
	void locksAfterFiveFailures() throws Exception {
		for (String id : List.of(newUser(), newId())) {
			for (int i = 1; i <= 5; i++) {
				assertRejected(id, WRONG, 401, INVALID_BODY);
				if (i < 5) {
					assertThat(redis.getExpire("login:failure:" + sha256(id))).isBetween(850L, 900L);
				}
			}
			clearInvocations(encoder);
			assertRejected(id, WRONG, 423, LOCKED_BODY);
			assertRejected(id, PASSWORD, 423, LOCKED_BODY);
			verify(encoder, never()).matches(any(), any());
			assertThat(redis.hasKey("login:failure:" + sha256(id))).isFalse();
			assertThat(redis.getExpire("login:lock:" + sha256(id))).isBetween(850L, 900L);
		}
	}

	@Test
	@DisplayName("잠금 시간이 지나면 저절로 풀린다")
	void unlocksByItself() throws Exception {
		String id = newUser();
		for (int i = 0; i < 5; i++) {
			login(id, WRONG);
		}
		assertRejected(id, PASSWORD, 423, LOCKED_BODY);

		// 15분을 기다리는 대신 남은 시간만 줄임
		redis.expire("login:lock:" + sha256(id), Duration.ofMillis(100));
		Thread.sleep(300);
		assertThat(login(id, PASSWORD).getStatus()).isEqualTo(200);
	}

	@Test
	@DisplayName("대소문자나 앞뒤 공백을 바꿔도 같은 아이디로 센다")
	void countsVariantsTogether() throws Exception {
		String id = newUser();
		assertThat(login("  " + id.toUpperCase() + " ", PASSWORD).getStatus()).isEqualTo(200);
		for (String variant : List.of(id, id.toUpperCase(), " " + id, id + "\t", "\u3000" + id)) {
			assertRejected(variant, WRONG, 401, INVALID_BODY);
		}
		assertRejected(id, PASSWORD, 423, LOCKED_BODY);
	}

	@Test
	@DisplayName("로그인에 성공하면 실패 횟수를 다시 0부터 센다")
	void successResetsCount() throws Exception {
		String id = newUser();
		for (int round = 0; round < 2; round++) {
			for (int i = 0; i < 4; i++) {
				assertRejected(id, WRONG, 401, INVALID_BODY);
			}
			assertThat(login(id, PASSWORD).getStatus()).isEqualTo(200);
		}
	}

	@Test
	@DisplayName("한꺼번에 시도해도 5번까지만 401이고 나머지는 423이다")
	void parallelAttemptsCannotPassLimit() throws Exception {
		String id = newUser();
		ExecutorService pool = Executors.newFixedThreadPool(12);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<Integer>> waiting = new ArrayList<>();
			for (int i = 0; i < 12; i++) {
				waiting.add(pool.submit(() -> {
					start.await();
					return login(id, WRONG).getStatus();
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> result : waiting) {
				statuses.add(result.get(30, TimeUnit.SECONDS));
			}
			assertThat(Collections.frequency(statuses, 401)).as(statuses.toString()).isEqualTo(5);
			assertThat(Collections.frequency(statuses, 423)).as(statuses.toString()).isEqualTo(7);
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	@DisplayName("비밀번호를 대조하는 동안 잠기면 맞는 비밀번호여도 423이다")
	void lockWinsOverRunningLogin() throws Exception {
		String id = newUser();
		String lock = "login:lock:" + sha256(id);
		doAnswer(call -> {
			redis.opsForValue().set(lock, "1", Duration.ofMinutes(15));
			return call.callRealMethod();
		}).when(encoder).matches(any(), any());

		assertRejected(id, PASSWORD, 423, LOCKED_BODY);
		assertThat(users.findByLoginId(id).orElseThrow().getLastLoginAt()).isNull();
	}

	@Test
	@DisplayName("아이디나 비밀번호가 비어 있으면 400이고 실패로 세지 않는다")
	void rejectsBlank() throws Exception {
		String id = newUser();
		String[][] cases = { { null, PASSWORD, "loginId: 아이디를 입력하세요." }, { "  ", PASSWORD, "loginId: 아이디를 입력하세요." },
				{ id, null, "password: 비밀번호를 입력하세요." }, { id, "", "password: 비밀번호를 입력하세요." } };
		for (String[] c : cases) {
			assertRejected(c[0], c[1], 400,
					"{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"" + c[2] + "\"}}");
		}
		assertThat(redis.hasKey("login:failure:" + sha256(id))).isFalse();
	}
}
