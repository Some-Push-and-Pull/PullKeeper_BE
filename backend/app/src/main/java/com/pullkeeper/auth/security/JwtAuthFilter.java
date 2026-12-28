package com.pullkeeper.auth.security;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authorization 헤더의 토큰을 확인하고 인증의 이름 칸에 public_id를 넣음.
 * 토큰이 잘못돼도 응답을 직접 쓰지 않음. 로그인이 필요한 주소면 뒤에서 401 처리
 */
@Slf4j
@RequiredArgsConstructor
class JwtAuthFilter extends OncePerRequestFilter {

	private static final String BEARER = "Bearer ";

	private final JwtProvider jwtProvider;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header != null && header.startsWith(BEARER)) {
			authenticate(header.substring(BEARER.length()).trim());
		}
		chain.doFilter(request, response);
	}

	private void authenticate(String token) {
		try {
			String publicId = jwtProvider.parsePublicId(token);
			SecurityContextHolder.getContext().setAuthentication(
					new UsernamePasswordAuthenticationToken(publicId, null, List.of()));
		} catch (JwtException | IllegalArgumentException e) {
			// 예외 문구에 토큰 내용이 섞일 수 있어 종류만 기록
			SecurityContextHolder.clearContext();
			log.debug("access token 거부: {}", e.getClass().getSimpleName());
		}
	}
}
