package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.auth.dto.LoginRequest;
import com.pullkeeper.auth.dto.SignupRequest;
import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.JwtProvider;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 스프링과 DB 없이, 동시 가입의 데드락 처리, 로그인, 토큰 다시 받기, 로그아웃을 확인 */
class AuthServiceTest {

	private static final String PASSWORD = "Dummy-pass-01";
	private static final SignupRequest REQUEST = new SignupRequest("tester01", "tester@example.com", PASSWORD);

	private final UserRepository users = mock(UserRepository.class);
	private final PasswordEncoder encoder = mock(PasswordEncoder.class);
	private final LoginAttemptService attempts = mock(LoginAttemptService.class);
	private final RefreshTokenStore refreshTokens = mock(RefreshTokenStore.class);
	private final JwtProvider jwt = new JwtProvider("test-only-dummy-key-0123456789-abcdef", 900_000, false);
	private AuthService service;

	@BeforeEach
	void prepare() {
		when(encoder.encode(any())).thenReturn("fake-hash");
		service = new AuthService(users, encoder, attempts, refreshTokens, jwt);
		Optional<User> user = Optional.of(User.builder().id(7L).publicId("public-1").loginId("tester01")
				.passwordHash("real-hash").build());
		when(users.findByLoginId("tester01")).thenReturn(user);
		when(users.findByPublicId("public-1")).thenReturn(user);
		when(encoder.matches(PASSWORD, "real-hash")).thenReturn(true);
		when(refreshTokens.issue("public-1")).thenReturn("dummy-refresh");
	}

	private void assertRejected(String loginId, String password, AuthErrorCode code) {
		assertThatThrownBy(() -> service.login(new LoginRequest(loginId, password)))
				.isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
		verifyNoInteractions(refreshTokens);
		verify(users, never()).updateLastLoginAt(any(), any());
	}

	@Test
	@DisplayName("데드락으로 취소된 뒤 아이디가 이미 있으면 409다")
	void deadlockThenUsedLoginId() {
		when(users.existsByLoginId("tester01")).thenReturn(false, true);
		when(users.saveAndFlush(any())).thenThrow(new CannotAcquireLockException("deadlock"));

		assertThatThrownBy(() -> service.signup(REQUEST)).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(AuthErrorCode.LOGIN_ID_DUPLICATED);
		verify(users).saveAndFlush(any());
	}

	@Test
	@DisplayName("데드락으로 취소된 뒤 이메일이 이미 있으면 오류 없이 끝난다")
	void deadlockThenUsedEmail() {
		when(users.existsByEmail("tester@example.com")).thenReturn(false, true);
		when(users.saveAndFlush(any())).thenThrow(new CannotAcquireLockException("deadlock"));

		service.signup(REQUEST);
		verify(users).saveAndFlush(any());
	}

	@Test
	@DisplayName("데드락으로 취소됐는데 둘 다 비어 있으면 다시 저장한다")
	void deadlockThenRetry() {
		when(users.saveAndFlush(any())).thenThrow(new CannotAcquireLockException("deadlock")).thenReturn(null);

		service.signup(REQUEST);
		verify(users, times(2)).saveAndFlush(any());
	}

	@Test
	@DisplayName("로그인하면 토큰을 주고, 실패 횟수를 지우고, 마지막 로그인 시각을 바꾼다")
	void loginIssuesTokens() {
		IssuedTokens tokens = service.login(new LoginRequest("tester01", PASSWORD));

		assertThat(jwt.parsePublicId(tokens.body().accessToken())).isEqualTo("public-1");
		assertThat(tokens.body().displayName()).isEqualTo("tester01");
		assertThat(tokens.refreshToken()).isEqualTo("dummy-refresh");
		verify(attempts).recordSuccess("tester01");
		verify(attempts, never()).recordFailure(any());
		verify(users).updateLastLoginAt(eq(7L), any());
	}

	@Test
	@DisplayName("비밀번호가 틀리면 401이고 실패를 기록한다")
	void wrongPassword() {
		assertRejected("tester01", "Wrong-pass-99", AuthErrorCode.INVALID_CREDENTIALS);
		verify(encoder).matches("Wrong-pass-99", "real-hash");
		verify(attempts).recordFailure("tester01");
	}

	@Test
	@DisplayName("없는 아이디도 가짜 해시와 대조하고 똑같이 401과 실패를 기록한다")
	void unknownLoginId() {
		assertRejected("nobody01", PASSWORD, AuthErrorCode.INVALID_CREDENTIALS);
		verify(encoder).matches(PASSWORD, "fake-hash");
		verify(attempts).recordFailure("nobody01");
	}

	@ParameterizedTest
	@ValueSource(strings = { "tester@example.com", "tester01\u200B", "한글아이디" })
	@DisplayName("이메일처럼 아이디 형식이 아니면 회원을 찾지 않고 없는 아이디와 똑같이 처리한다")
	void malformedLoginId(String loginId) {
		assertRejected(loginId, PASSWORD, AuthErrorCode.INVALID_CREDENTIALS);
		verify(users, never()).findByLoginId(any());
		verify(encoder).matches(PASSWORD, "fake-hash");
		verify(attempts).recordFailure(loginId);
	}

	@Test
	@DisplayName("잠겼으면 맞는 비밀번호여도 대조하지 않고 423이다")
	void lockedBeforeCheck() {
		doThrow(new BusinessException(AuthErrorCode.ACCOUNT_LOCKED)).when(attempts).checkLocked("tester01");

		assertRejected("tester01", PASSWORD, AuthErrorCode.ACCOUNT_LOCKED);
		verify(encoder, never()).matches(any(), any());
	}

	@Test
	@DisplayName("비밀번호를 대조하는 동안 잠기면 맞든 틀리든 423이다")
	void lockedWhileChecking() {
		doThrow(new BusinessException(AuthErrorCode.ACCOUNT_LOCKED)).when(attempts).recordSuccess("tester01");
		doThrow(new BusinessException(AuthErrorCode.ACCOUNT_LOCKED)).when(attempts).recordFailure("tester01");

		assertRejected("tester01", PASSWORD, AuthErrorCode.ACCOUNT_LOCKED);
		assertRejected("tester01", "Wrong-pass-99", AuthErrorCode.ACCOUNT_LOCKED);
	}

	@Test
	@DisplayName("토큰을 다시 받으면 그 회원의 새 토큰 두 개를 준다")
	void refreshIssuesNewTokens() {
		when(refreshTokens.rotate("old-refresh"))
				.thenReturn(Optional.of(new RefreshTokenStore.Rotated("public-1", "new-refresh")));

		IssuedTokens tokens = service.refresh("old-refresh");

		assertThat(jwt.parsePublicId(tokens.body().accessToken())).isEqualTo("public-1");
		assertThat(tokens.body().displayName()).isEqualTo("tester01");
		assertThat(tokens.refreshToken()).isEqualTo("new-refresh");
	}

	@Test
	@DisplayName("쿠키가 없거나, 쓸 수 없는 토큰이거나, 회원이 없으면 모두 401이다")
	void refreshRejected() {
		when(refreshTokens.rotate("used-refresh")).thenReturn(Optional.empty());
		when(refreshTokens.rotate("deleted-user"))
				.thenReturn(Optional.of(new RefreshTokenStore.Rotated("public-9", "new-refresh")));

		for (String token : new String[] { null, "used-refresh", "deleted-user" }) {
			assertThatThrownBy(() -> service.refresh(token)).as(String.valueOf(token)).isInstanceOf(BusinessException.class)
					.extracting("errorCode").isEqualTo(CommonErrorCode.UNAUTHORIZED);
		}
	}

	@Test
	@DisplayName("로그아웃하면 토큰을 폐기하고, 쿠키가 없으면 아무것도 하지 않는다")
	void logoutRevokes() {
		service.logout(null);
		verifyNoInteractions(refreshTokens);

		service.logout("old-refresh");
		verify(refreshTokens).revoke("old-refresh");
	}
}
