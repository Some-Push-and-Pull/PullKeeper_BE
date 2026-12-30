package com.pullkeeper.auth.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** refresh token 저장소 (1.1.3). Redis에는 해시만 두고 원문은 저장하지 않음 */
@Component
@RequiredArgsConstructor
public class RefreshTokenStore {

	public static final Duration LIFETIME = Duration.ofDays(14);

	/** 회원의 토큰을 모두 지움 */
	private static final String DELETE_ALL = """
			local list = 'refresh:user:' .. owner
			for _, hash in ipairs(redis.call('ZRANGE', list, 0, -1)) do
				redis.call('DEL', 'refresh:token:' .. hash)
			end
			redis.call('DEL', list)
			""";

	/** 토큰에 쓴 표시를 함. 없는 토큰이면 끝내고, 이미 쓴 토큰이면 훔친 것으로 보고 회원의 토큰을 모두 지움 */
	private static final String USE = """
			local owner = redis.call('HGET', KEYS[1], 'publicId')
			if not owner then
				return nil
			end
			if redis.call('HSETNX', KEYS[1], 'used', '1') == 0 then
			""" + DELETE_ALL + """
				return nil
			end
			""";

	/** 새 토큰과 회원별 토큰 목록을 저장. 목록은 회원의 토큰을 모두 지울 때 쓰고, 만료된 것은 이때 정리 */
	private static final String SAVE = """
			local now = tonumber(redis.call('TIME')[1])
			local token = 'refresh:token:' .. ARGV[1]
			local tokens = 'refresh:user:' .. owner
			redis.call('HSET', token, 'publicId', owner)
			redis.call('EXPIRE', token, ARGV[2])
			redis.call('ZREMRANGEBYSCORE', tokens, '-inf', now)
			redis.call('ZADD', tokens, now + tonumber(ARGV[2]), ARGV[1])
			redis.call('EXPIRE', tokens, ARGV[2])
			""";

	private static final String RETURN_OWNER = "return owner\n";

	private static final RedisScript<String> ISSUE_SCRIPT =
			RedisScript.of("local owner = ARGV[3]\n" + SAVE + RETURN_OWNER, String.class);
	/** 쓴 표시와 새 토큰 저장을 한 번에 처리. 나누면 그 사이 모두 폐기돼도 새 토큰이 살아남음 */
	private static final RedisScript<String> ROTATE_SCRIPT = RedisScript.of(USE + SAVE + RETURN_OWNER, String.class);
	private static final RedisScript<String> REVOKE_SCRIPT = RedisScript.of(USE + RETURN_OWNER, String.class);
	private static final RedisScript<String> REVOKE_ALL_SCRIPT =
			RedisScript.of("local owner = ARGV[1]\n" + DELETE_ALL + RETURN_OWNER, String.class);

	private final StringRedisTemplate redis;

	/** 토큰의 주인과 새 토큰의 원문. 원문은 쿠키로만 내려보냄 */
	public record Rotated(String publicId, String token) {
	}

	/** 새 토큰을 저장하고 원문을 돌려줌. 원문은 쿠키로만 내려보냄 */
	public String issue(String publicId) {
		String token = RandomToken.create();
		redis.execute(ISSUE_SCRIPT, List.of(), Sha256.hex(token), lifetimeSeconds(), publicId);
		return token;
	}

	/** 쓴 토큰을 새 토큰으로 바꿈. 없거나, 만료됐거나, 이미 쓴 토큰이면 빈 값 */
	public Optional<Rotated> rotate(String usedToken) {
		String token = RandomToken.create();
		String publicId = redis.execute(ROTATE_SCRIPT, List.of(tokenKey(usedToken)), Sha256.hex(token),
				lifetimeSeconds());
		return Optional.ofNullable(publicId).map(owner -> new Rotated(owner, token));
	}

	/** 로그아웃한 토큰은 지우지 않고 쓴 표시만 남김. 나중에 다시 오면 훔친 것으로 알아보기 위함 */
	public void revoke(String token) {
		redis.execute(REVOKE_SCRIPT, List.of(tokenKey(token)));
	}

	/** 모든 기기의 로그인을 끝냄. 이미 나간 access token은 만료될 때까지 쓸 수 있음 */
	public void revokeAll(String publicId) {
		redis.execute(REVOKE_ALL_SCRIPT, List.of(), publicId);
	}

	private static String tokenKey(String token) {
		return "refresh:token:" + Sha256.hex(token);
	}

	private static String lifetimeSeconds() {
		return String.valueOf(LIFETIME.toSeconds());
	}
}
