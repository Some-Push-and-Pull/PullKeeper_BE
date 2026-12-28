package com.pullkeeper.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.CurrentUserResolver;
import com.pullkeeper.common.exception.GlobalExceptionHandler;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/** 스프링 서버와 DB 없이, 로그인한 회원에 따른 응답만 확인 */
class UserControllerTest {

	private static final String UNAUTHORIZED_BODY =
			"{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"로그인이 필요합니다.\"}}";

	private final UserRepository users = mock(UserRepository.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new UserController())
			.setCustomArgumentResolvers(new CurrentUserResolver(users))
			.setControllerAdvice(new GlobalExceptionHandler()).build();

	private static void loginAs(String publicId) {
		SecurityContextHolder.getContext()
				.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(publicId, null, List.of()));
	}

	private MockHttpServletResponse me() throws Exception {
		return mvc.perform(get("/users/me")).andReturn().getResponse();
	}

	@AfterEach
	void logout() {
		SecurityContextHolder.clearContext();
	}

	@Test
	@DisplayName("로그인한 회원의 정보 4가지만 나오고 비밀번호 해시와 내부 번호는 없다")
	void showsOnlyMyInfo() throws Exception {
		when(users.findByPublicId("public-1")).thenReturn(Optional.of(User.builder().id(7L).publicId("public-1")
				.loginId("tester01").email("tester@example.com").passwordHash("dummy-hash")
				.createdAt(LocalDateTime.of(2026, 12, 28, 10, 0)).build()));
		loginAs("public-1");

		MockHttpServletResponse response = me();

		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(JsonMapper.builder().build().readValue(response.getContentAsString(StandardCharsets.UTF_8), Map.class))
				.isEqualTo(Map.of("data", Map.of("uuid", "public-1", "displayName", "tester01",
						"email", "tester@example.com", "createdAt", "2026-12-28T10:00:00")));
	}

	@Test
	@DisplayName("로그인하지 않았거나, 토큰은 맞는데 회원이 없으면 404가 아니라 401이다")
	void rejectsWithoutUser() throws Exception {
		MockHttpServletResponse anonymous = me();
		loginAs("deleted-user");
		MockHttpServletResponse deleted = me();

		for (MockHttpServletResponse response : List.of(anonymous, deleted)) {
			assertThat(response.getStatus()).isEqualTo(401);
			assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(UNAUTHORIZED_BODY);
		}
	}
}
