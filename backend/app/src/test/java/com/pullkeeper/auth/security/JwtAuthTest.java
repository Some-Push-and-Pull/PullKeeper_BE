package com.pullkeeper.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/** 토큰 확인 필터를 실제 보안 설정과 MySQL로 확인. 개발용 회원은 끈 상태 */
@SpringBootTest(properties = {
		"app.target-account-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
		"spring.config.import=",
		"app.dev-user=false",
		"app.crawler.result-root=target/crawl-results" })
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class JwtAuthTest {

	@Container
	@ServiceConnection
	static MySQLContainer mysql = new MySQLContainer("mysql:8.0");

	@Autowired MockMvc mvc;
	@Autowired JwtProvider jwt;
	@Autowired UserRepository users;
	@Value("${jwt.secret}") String secret;

	private String newUser() {
		String id = UUID.randomUUID().toString();
		return users.save(User.builder().publicId(id).loginId("u" + id.substring(0, 8))
				.email(id + "@example.com").passwordHash("x").build()).getPublicId();
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	@Test
	@DisplayName("맞는 토큰이면 그 회원의 프로젝트만 나온다")
	void validTokenSeesOnlyOwnProjects() throws Exception {
		String mine = bearer(jwt.createAccessToken(newUser()));
		String others = bearer(jwt.createAccessToken(newUser()));
		mvc.perform(post("/projects").header(HttpHeaders.AUTHORIZATION, mine)
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"name":"토큰 확인","targetBaseUrl":"http://pushme.test:5173","excludedPaths":[],"defaultRunMode":"SAFE",
						 "roles":[{"displayName":"사원","accounts":[
						  {"alias":"staff1","loginId":"b","password":"dummy","isDisposable":true}]}]}
						"""))
				.andExpect(status().isCreated());

		mvc.perform(get("/projects").header(HttpHeaders.AUTHORIZATION, mine))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.projects.length()").value(1));
		mvc.perform(get("/projects").header(HttpHeaders.AUTHORIZATION, others))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.projects.length()").value(0));
	}

	@Test
	@DisplayName("토큰이 없거나, 만료됐거나, 위조됐거나, 회원이 없으면 401이다")
	void rejectsBadTokens() throws Exception {
		String mine = newUser();
		String[] myToken = jwt.createAccessToken(mine).split("\\.");
		String[] otherToken = jwt.createAccessToken(newUser()).split("\\.");

		Map<String, String> headers = new LinkedHashMap<>();
		headers.put("헤더 없음", null);
		headers.put("Bearer가 아님", "Basic dGVzdDp0ZXN0");
		headers.put("빈 토큰", "Bearer ");
		headers.put("토큰 모양이 아님", bearer("abc"));
		headers.put("만료됨", bearer(new JwtProvider(secret, -60_000, false).createAccessToken(mine)));
		headers.put("다른 키로 서명함", bearer(new JwtProvider("x".repeat(40), 60_000, false).createAccessToken(mine)));
		headers.put("내용을 다른 회원으로 바꿈", bearer(myToken[0] + "." + otherToken[1] + "." + myToken[2]));
		headers.put("서명 없음", bearer(Jwts.builder().subject(mine).compact()));
		headers.put("회원이 없음", bearer(jwt.createAccessToken(UUID.randomUUID().toString())));

		for (var header : headers.entrySet()) {
			var request = get("/projects");
			if (header.getValue() != null) {
				request.header(HttpHeaders.AUTHORIZATION, header.getValue());
			}
			var response = mvc.perform(request).andReturn().getResponse();
			assertThat(response.getStatus()).as(header.getKey()).isEqualTo(401);
			assertThat(response.getContentAsString(StandardCharsets.UTF_8)).as(header.getKey())
					.isEqualTo("{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"로그인이 필요합니다.\"}}");
		}
	}

	@Test
	@DisplayName("토큰에는 public_id와 시각만 있고 15분 뒤 만료된다")
	void tokenHoldsOnlyPublicId() {
		String id = UUID.randomUUID().toString();
		Claims claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).build()
				.parseSignedClaims(jwt.createAccessToken(id)).getPayload();
		assertThat(claims.keySet()).containsExactlyInAnyOrder("sub", "iat", "exp");
		assertThat(claims.getSubject()).isEqualTo(id);
		assertThat(Duration.between(claims.getIssuedAt().toInstant(), claims.getExpiration().toInstant()))
				.isEqualTo(Duration.ofMinutes(15));
	}

	/** refresh는 쿠키가 없으면 스스로 401을 주는 API라 AUTH-003을 만들 때 확인 */
	@ParameterizedTest
	@ValueSource(strings = { "/auth/signup", "/auth/login", "/auth/logout", "/auth/find-id", "/auth/password-reset",
			"/auth/password-reset/confirm" })
	@DisplayName("로그인 없이 여는 주소는 토큰이 없거나 만료돼도 막히지 않는다")
	void publicPathsAreOpen(String path) throws Exception {
		String expired = bearer(new JwtProvider(secret, -60_000, false).createAccessToken(UUID.randomUUID().toString()));
		assertThat(mvc.perform(post(path)).andReturn().getResponse().getStatus()).isNotIn(401, 403);
		assertThat(mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, expired)).andReturn().getResponse()
				.getStatus()).isNotIn(401, 403);
	}
}
