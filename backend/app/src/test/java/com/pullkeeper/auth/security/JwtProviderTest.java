package com.pullkeeper.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 서명 키 규칙. 여기서 예외가 나면 서버가 켜지지 않음 */
class JwtProviderTest {

	@Test
	@DisplayName("개발용 회원을 끄면 키가 없거나 짧을 때 서버가 켜지지 않는다")
	void refusesMissingOrShortKey() {
		assertThatThrownBy(() -> new JwtProvider("", 60_000, false))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
		assertThatThrownBy(() -> new JwtProvider("x".repeat(31), 60_000, false))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("31바이트");
	}

	@Test
	@DisplayName("개발용 회원을 켜면 키가 없어도 임시 키로 토큰을 만들고 확인한다")
	void usesTemporaryKeyForDevelopment() {
		JwtProvider jwt = new JwtProvider("", 60_000, true);
		assertThat(jwt.parsePublicId(jwt.createAccessToken("someone"))).isEqualTo("someone");
	}
}
