package com.pullkeeper.auth.service;

import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/** 같은 이메일로 1분에 한 번, 하루에 10번까지만 보냄 (1.1.4, 1.1.5). 가입하지 않은 이메일도 똑같이 셈 */
@Service
@RequiredArgsConstructor
public class MailLimitService {

	private static final Duration INTERVAL = Duration.ofMinutes(1);
	/** 첫 메일부터 24시간 */
	private static final Duration DAY = Duration.ofDays(1);
	private static final int MAX_PER_DAY = 10;

	/** 보내도 되면 횟수를 1 올리고 1. 1분이 안 지났거나 하루치를 다 썼으면 0 */
	private static final RedisScript<Long> TRY_ACQUIRE = RedisScript.of("""
			if redis.call('EXISTS', KEYS[1]) == 1
					or tonumber(redis.call('GET', KEYS[2]) or '0') >= tonumber(ARGV[3]) then
				return 0
			end
			redis.call('SET', KEYS[1], '1', 'EX', ARGV[1])
			if redis.call('INCR', KEYS[2]) == 1 then
				redis.call('EXPIRE', KEYS[2], ARGV[2])
			end
			return 1
			""", Long.class);

	private final StringRedisTemplate redis;

	/** 용도마다 따로 셈. 함께 세면 아이디를 찾은 직후의 비밀번호 찾기 메일이 말없이 가지 않음 */
	public enum Purpose {
		FIND_ID
	}

	public boolean tryAcquire(Purpose purpose, String email) {
		String key = purpose + ":" + Sha256.hex(email);
		return redis.execute(TRY_ACQUIRE, List.of("mail:interval:" + key, "mail:day:" + key),
				String.valueOf(INTERVAL.toSeconds()), String.valueOf(DAY.toSeconds()), String.valueOf(MAX_PER_DAY)) == 1;
	}
}
