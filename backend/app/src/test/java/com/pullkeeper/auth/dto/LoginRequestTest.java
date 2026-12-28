package com.pullkeeper.auth.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LoginRequestTest {

	private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

	@ParameterizedTest
	@ValueSource(strings = { "tester01", "TESTER01", "  Tester01 ", "tester01\t", "\u3000tester01" })
	@DisplayName("대소문자나 앞뒤 공백을 바꿔도 같은 아이디가 된다")
	void normalizesLoginId(String loginId) {
		assertThat(new LoginRequest(loginId, "Dummy-pass-01").loginId()).isEqualTo("tester01");
	}

	@Test
	@DisplayName("아이디나 비밀번호가 비어 있으면 검사에서 걸린다")
	void rejectsBlank() {
		assertThat(VALIDATOR.validate(new LoginRequest(null, "Dummy-pass-01"))).hasSize(1);
		assertThat(VALIDATOR.validate(new LoginRequest("  ", "Dummy-pass-01"))).hasSize(1);
		assertThat(VALIDATOR.validate(new LoginRequest("tester01", null))).hasSize(1);
		assertThat(VALIDATOR.validate(new LoginRequest("tester01", ""))).hasSize(1);
		assertThat(VALIDATOR.validate(new LoginRequest("tester01", "Dummy-pass-01"))).isEmpty();
	}

	@Test
	@DisplayName("로그에 찍혀도 비밀번호와 토큰이 보이지 않는다")
	void hidesSecrets() {
		assertThat(new LoginRequest("tester01", "Dummy-pass-01").toString()).doesNotContain("Dummy-pass-01");
		assertThat(new TokenResponse("dummy-access", "tester01").toString()).doesNotContain("dummy-access");
	}
}
