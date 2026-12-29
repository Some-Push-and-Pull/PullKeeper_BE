package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.common.exception.BusinessException;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Redis 없이, 잠금 여부에 따른 처리만 확인. 횟수를 세는 스크립트는 Redis가 있어야 확인됨 */
class LoginAttemptServiceTest {

	private static final String ID = "tester01";

	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	private final LoginAttemptService service = new LoginAttemptService(redis);

	private void scriptReturns(long result) {
		when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(Object[].class)))
				.thenReturn(result);
	}

	private static void assertLocked(ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(AuthErrorCode.ACCOUNT_LOCKED);
	}

	@Test
	@DisplayName("잠겼으면 확인할 때와 성공을 기록할 때 모두 423이고 횟수를 지우지 않는다")
	void lockedIsRejected() {
		when(redis.hasKey("login:lock:" + Sha256.hex(ID))).thenReturn(true);

		assertLocked(() -> service.checkLocked(ID));
		assertLocked(() -> service.recordSuccess(ID));
		verify(redis, never()).delete(anyString());
	}

	@Test
	@DisplayName("성공하면 실패 횟수를 지운다")
	void successClearsFailures() {
		when(redis.hasKey(anyString())).thenReturn(false);

		service.recordSuccess(ID);
		verify(redis).delete("login:failure:" + Sha256.hex(ID));
	}

	@Test
	@DisplayName("비밀번호를 새로 정하면 실패 횟수와 잠금을 모두 지운다")
	void resetClearsLock() {
		service.reset(ID);
		verify(redis).delete(List.of("login:failure:" + Sha256.hex(ID), "login:lock:" + Sha256.hex(ID)));
	}

	@Test
	@DisplayName("실패를 기록할 때 이미 잠겼으면 423이고, 아니면 그대로 끝난다")
	void failureWhileLocked() {
		scriptReturns(1);
		assertThatCode(() -> service.recordFailure(ID)).doesNotThrowAnyException();

		scriptReturns(0);
		assertLocked(() -> service.recordFailure(ID));
	}
}
