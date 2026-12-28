package com.pullkeeper.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import jakarta.servlet.Servlet;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** 개발용 회원과 토큰을 함께 쓸 때의 규칙. DevUserFilter를 지울 때 함께 지움 */
class DevUserFilterTest {

	private final JwtProvider jwt = new JwtProvider("", 60_000, true);
	private final UserRepository users = mock(UserRepository.class);

	@AfterEach
	void clear() {
		SecurityContextHolder.clearContext();
	}

	/** 두 필터를 지난 뒤 로그인한 회원의 public_id. 로그인하지 않았으면 null */
	private String loggedInAs(String authorization) throws Exception {
		when(users.findByLoginId("dev_user"))
				.thenReturn(Optional.of(User.builder().publicId("dev-id").loginId("dev_user").build()));
		SecurityContextHolder.clearContext();
		MockHttpServletRequest request = new MockHttpServletRequest();
		if (authorization != null) {
			request.addHeader(HttpHeaders.AUTHORIZATION, authorization);
		}
		new MockFilterChain(mock(Servlet.class), new JwtAuthFilter(jwt), new DevUserFilter(users))
				.doFilter(request, new MockHttpServletResponse());
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		return authentication == null ? null : authentication.getName();
	}

	@Test
	@DisplayName("토큰이 없으면 개발용 회원, 있으면 토큰의 회원, 잘못됐으면 로그인 안 됨")
	void devUserOnlyWithoutToken() throws Exception {
		assertThat(loggedInAs(null)).isEqualTo("dev-id");
		assertThat(loggedInAs("Bearer " + jwt.createAccessToken("real-id"))).isEqualTo("real-id");
		assertThat(loggedInAs("Bearer wrong")).isNull();
	}
}
