package com.pullkeeper.auth.security;

import com.pullkeeper.auth.repository.UserRepository;
import jakarta.servlet.DispatcherType;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * 필터와 공개 주소 설정. 여섯 명이 함께 쓰는 파일이라 바꿀 때 먼저 알린다.
 * 로그인은 아직 없다. DEV_USER가 켜져 있으면 모두 개발용 회원으로 통과하고, 꺼져 있으면 모두 401이다.
 */
@Slf4j
@Configuration
public class SecurityConfig {

	/** API 문서. SWAGGER_ENABLED가 false면 주소 자체가 없다 */
	private static final String[] SWAGGER_PATHS = { "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**" };

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, UserRepository users,
			@Value("${app.dev-user}") boolean devUser, RestAuthenticationEntryPoint entryPoint,
			RestAccessDeniedHandler deniedHandler) throws Exception {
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
						// 로그인 없이 여는 주소는 여기에 더한다 (회원가입, 로그인 등)
						.requestMatchers(SWAGGER_PATHS).permitAll()
						.anyRequest().authenticated())
				.exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
				.build();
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
