package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

/** Redis 없이, Redis에 보내는 값만 확인. 스크립트의 동작은 Redis가 있어야 확인됨 */
class PasswordResetTokenStoreTest {

	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	private final PasswordResetTokenStore store = new PasswordResetTokenStore(redis);

	@Test
	@DisplayName("Redis에는 토큰의 해시와 30분 만료만 보내고 원문은 보내지 않는다")
	void sendsOnlyHash() {
		String token = store.issue("public-1");

		assertThat(token).hasSize(43);
		verify(redis).execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.<String>of()), eq(Sha256.hex(token)),
				eq("public-1"), eq("1800"));
		assertThat(store.issue("public-1")).isNotEqualTo(token);
	}

	@Test
	@DisplayName("토큰은 꺼내면서 지운다. 없는 토큰이면 빈 값이다")
	void takesOnce() {
		@SuppressWarnings("unchecked")
		ValueOperations<String, String> values = mock(ValueOperations.class);
		when(redis.opsForValue()).thenReturn(values);
		when(values.getAndDelete("password-reset:token:" + Sha256.hex("dummy-token"))).thenReturn("public-1");

		assertThat(store.take("dummy-token")).contains("public-1");
		assertThat(store.take("used-token")).isEmpty();
	}
}
