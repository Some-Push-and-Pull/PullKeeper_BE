package com.pullkeeper.auth.security;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 로그인을 만들기 전까지만 쓰는 임시 코드. 모든 요청을 개발용 회원이 보낸 것으로 본다.
 * 로그인 담당은 이 필터를 토큰을 확인하는 필터로 바꾸고 이 파일과 DEV_USER 설정을 지운다.
 * 인증의 이름 칸에 users.public_id만 넣으면 {@link CurrentUser}는 그대로 동작한다.
 */
@RequiredArgsConstructor
class DevUserFilter extends OncePerRequestFilter {

	private static final String LOGIN_ID = "dev_user";

	private final UserRepository users;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(devUser().getPublicId(), null, List.of()));
		chain.doFilter(request, response);
	}

	/** 첫 화면은 요청을 여러 개 함께 보낸다. 회원이 두 번 만들어지지 않게 차례로 처리한다 */
	private synchronized User devUser() {
		return users.findByLoginId(LOGIN_ID).orElseGet(() -> users.save(User.builder()
				.publicId(UUID.randomUUID().toString())
				.loginId(LOGIN_ID)
				.email("dev@pullkeeper.local")
				.passwordHash("로그인할 수 없음")
				.build()));
	}
}
