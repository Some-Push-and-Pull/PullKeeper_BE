package com.pullkeeper.auth.security;

import com.pullkeeper.auth.repository.UserRepository;
import jakarta.servlet.DispatcherType;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * 필터와 공개 주소 설정. 여섯 명이 함께 쓰는 파일이라 바꿀 때 먼저 알린다.
 * 토큰이 있으면 그 회원으로 본다. 토큰이 없으면 DEV_USER를 켠 서버만 개발용 회원으로 통과하고, 나머지는 401이다.
 */
@Slf4j
@Configuration
public class SecurityConfig {

	/** API 문서. SWAGGER_ENABLED가 false면 주소 자체가 없다 */
	private static final String[] SWAGGER_PATHS = { "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**" };

	/** 로그인 없이 부르는 주소 (AUTH-001~004, 006~008). 모두 POST */
	private static final String[] PUBLIC_AUTH_PATHS = { "/auth/signup", "/auth/login", "/auth/refresh",
			"/auth/logout", "/auth/find-id", "/auth/password-reset", "/auth/password-reset/confirm" };

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, UserRepository users, JwtProvider jwtProvider,
			@Value("${app.dev-user}") boolean devUser, RestAuthenticationEntryPoint entryPoint,
			RestAccessDeniedHandler deniedHandler) throws Exception {
		http.addFilterBefore(new JwtAuthFilter(jwtProvider), UsernamePasswordAuthenticationFilter.class);
		if (devUser) {
			log.warn("DEV_USER가 켜져 있어 로그인 없이 모든 요청을 받습니다. 배포할 때는 반드시 끄세요.");
			http.addFilterBefore(new DevUserFilter(users), UsernamePasswordAuthenticationFilter.class);
		}
		return http
				.csrf(csrf -> csrf.disable())
				.cors(cors -> {})
				.httpBasic(basic -> basic.disable())
				.formLogin(form -> form.disable())
				.logout(logout -> logout.disable())
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						// 서버 안에서 이어 도는 요청이다. 처음 들어올 때 이미 확인했다
						.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
						// 로그인 없이 여는 주소는 위의 PUBLIC_AUTH_PATHS에 더한다 (회원가입, 로그인 등)
						.requestMatchers(HttpMethod.POST, PUBLIC_AUTH_PATHS).permitAll()
						.requestMatchers(SWAGGER_PATHS).permitAll()
						.anyRequest().authenticated())
				.exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
				.build();
	}

	/** 진단웹 회원의 비밀번호 해시. 대상 웹 계정의 비밀번호는 AccountPasswordCipher 사용 */
	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	/** 화면과 API가 같은 주소(로컬은 Vite 프록시)면 쓰이지 않는다. 주소가 갈리면 CORS_ORIGINS에 적는다 */
	@Bean
	CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") List<String> origins) {
		CorsConfiguration config = new CorsConfiguration();
		config.setAllowedOrigins(origins);
		config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
		config.setAllowCredentials(false);
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", config);
		return source;
	}
}
