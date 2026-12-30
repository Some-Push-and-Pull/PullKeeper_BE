package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Redis 없이, Redis에 보내는 값만 확인. 스크립트의 동작은 Redis가 있어야 확인됨 */
class RefreshTokenStoreTest {

	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	private final RefreshTokenStore store = new RefreshTokenStore(redis);

	@Test
	@DisplayName("Redis에는 토큰의 해시와 14일 만료만 보내고 원문은 보내지 않는다")
	void sendsOnlyHash() {
		String token = store.issue("public-1");

		String hash = Sha256.hex(token);
		assertThat(token).hasSize(43);
		assertThat(hash).hasSize(64).doesNotContain(token);
		verify(redis).execute(ArgumentMatchers.<RedisScript<String>>any(), eq(List.<String>of()), eq(hash),
				eq("1209600"), eq("public-1"));
		verifyNoMoreInteractions(redis);
		assertThat(store.issue("public-1")).isNotEqualTo(token);
	}

	@Test
	@DisplayName("쓸 수 있는 토큰이면 주인과 새 토큰을 돌려준다")
	void rotates() {
		when(redis.execute(ArgumentMatchers.<RedisScript<String>>any(),
				eq(List.of("refresh:token:" + Sha256.hex("old-token"))), any(Object[].class))).thenReturn("public-1");

		RefreshTokenStore.Rotated rotated = store.rotate("old-token").orElseThrow();

		assertThat(rotated.publicId()).isEqualTo("public-1");
		assertThat(rotated.token()).hasSize(43);
		verify(redis).execute(ArgumentMatchers.<RedisScript<String>>any(),
				eq(List.of("refresh:token:" + Sha256.hex("old-token"))), eq(Sha256.hex(rotated.token())), eq("1209600"));
	}

	@Test
	@DisplayName("모든 로그인을 끝낼 때는 그 회원의 번호만 보낸다")
	void revokesAll() {
		store.revokeAll("public-1");
		verify(redis).execute(ArgumentMatchers.<RedisScript<String>>any(), eq(List.<String>of()), eq("public-1"));
	}

	@Test
	@DisplayName("쓸 수 없는 토큰이면 새 토큰을 돌려주지 않는다")
	void rejectsUnusable() {
		assertThat(store.rotate("used-token")).isEmpty();
	}
}
