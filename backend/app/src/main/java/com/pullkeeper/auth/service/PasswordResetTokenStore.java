package com.pullkeeper.auth.service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** 비밀번호 재설정 토큰 (1.1.5). 원문은 메일에만 있고 Redis에는 해시만 둠 */
@Component
@RequiredArgsConstructor
public class PasswordResetTokenStore {

	private static final Duration LIFETIME = Duration.ofMinutes(30);

	/** 앞서 보낸 토큰을 지우고 새 토큰을 저장. 회원마다 쓸 수 있는 토큰은 하나 */
	private static final RedisScript<Long> ISSUE_SCRIPT = RedisScript.of("""
			local latest = 'password-reset:user:' .. ARGV[2]
			local old = redis.call('GET', latest)
			if old then
				redis.call('DEL', 'password-reset:token:' .. old)
			end
			redis.call('SET', 'password-reset:token:' .. ARGV[1], ARGV[2], 'EX', ARGV[3])
			redis.call('SET', latest, ARGV[1], 'EX', ARGV[3])
			return 1
			""", Long.class);

	private final StringRedisTemplate redis;

	/** 원문을 돌려줌. 메일로만 보내고 로그에 남기지 않음 */
	public String issue(String publicId) {
		String token = RandomToken.create();
		redis.execute(ISSUE_SCRIPT, List.of(), Sha256.hex(token), publicId, String.valueOf(LIFETIME.toSeconds()));
		return token;
	}

	/** 토큰의 주인. 꺼내면서 바로 지우므로 동시에 두 번 써도 한 번만 값이 있음 */
	public Optional<String> take(String token) {
		return Optional.ofNullable(redis.opsForValue().getAndDelete("password-reset:token:" + Sha256.hex(token)));
	}
}
