package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.auth.dto.SignupRequest;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 스프링과 DB 없이, 동시 가입으로 저장이 데드락으로 취소됐을 때의 처리만 확인 */
class AuthServiceTest {

	private static final SignupRequest REQUEST =
			new SignupRequest("tester01", "tester@example.com", "Dummy-pass-01");

	private final UserRepository users = mock(UserRepository.class);
	private final AuthService service = new AuthService(users, mock(PasswordEncoder.class));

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
}
