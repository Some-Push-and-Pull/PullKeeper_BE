package com.pullkeeper.auth.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** refresh token 저장소 (1.1.3). Redis에는 해시만 두고 원문은 저장하지 않음 */
@Component
@RequiredArgsConstructor
public class RefreshTokenStore {

	public static final Duration LIFETIME = Duration.ofDays(14);

	private static final int TOKEN_BYTES = 32;
	private static final SecureRandom RANDOM = new SecureRandom();

	/** 토큰과 회원별 토큰 목록을 한 번에 저장. 목록은 회원의 토큰을 모두 폐기할 때 쓰고, 만료된 것은 이때 정리 */
	private static final RedisScript<Long> SAVE = RedisScript.of("""
			local now = tonumber(redis.call('TIME')[1])
			redis.call('HSET', KEYS[1], 'publicId', ARGV[1])
			redis.call('EXPIRE', KEYS[1], ARGV[3])
			redis.call('ZREMRANGEBYSCORE', KEYS[2], '-inf', now)
			redis.call('ZADD', KEYS[2], now + tonumber(ARGV[3]), ARGV[2])
			redis.call('EXPIRE', KEYS[2], ARGV[3])
			return 1
			""", Long.class);

	private final StringRedisTemplate redis;

	/** 새 토큰을 저장하고 원문을 돌려줌. 원문은 쿠키로만 내려보냄 */
	public String issue(String publicId) {
		byte[] bytes = new byte[TOKEN_BYTES];
		RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		String hash = Sha256.hex(token);
		redis.execute(SAVE, List.of("refresh:token:" + hash, "refresh:user:" + publicId),
				publicId, hash, String.valueOf(LIFETIME.toSeconds()));
		return token;
	}
}
