package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class RefreshTokenStoreTest {

	@Test
	@DisplayName("Redis에는 토큰의 해시와 14일 만료만 보내고 원문은 보내지 않는다")
	void sendsOnlyHash() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		RefreshTokenStore store = new RefreshTokenStore(redis);

		String token = store.issue("public-1");

		String hash = Sha256.hex(token);
		assertThat(token).hasSize(43);
		assertThat(hash).hasSize(64).doesNotContain(token);
		verify(redis).execute(ArgumentMatchers.<RedisScript<Long>>any(),
				eq(List.of("refresh:token:" + hash, "refresh:user:public-1")), eq("public-1"), eq(hash), eq("1209600"));
		verifyNoMoreInteractions(redis);
		assertThat(store.issue("public-1")).isNotEqualTo(token);
	}
}
