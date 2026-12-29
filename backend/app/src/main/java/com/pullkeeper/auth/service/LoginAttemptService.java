package com.pullkeeper.auth.service;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.common.exception.BusinessException;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/** 로그인 실패 횟수와 잠금 (1.1.2). 가입하지 않은 아이디도 똑같이 세야 해서 users가 아니라 Redis에 저장 */
@Service
@RequiredArgsConstructor
public class LoginAttemptService {

	private static final int MAX_FAILURES = 5;
	private static final Duration LOCK_TIME = Duration.ofMinutes(15);

	/** 이미 잠겼으면 0. 아니면 횟수를 1 올리고, 5번째면 횟수를 지우고 잠근 뒤 1 */
	private static final RedisScript<Long> RECORD_FAILURE = RedisScript.of("""
			if redis.call('EXISTS', KEYS[2]) == 1 then
				return 0
			end
			if redis.call('INCR', KEYS[1]) < tonumber(ARGV[1]) then
				redis.call('EXPIRE', KEYS[1], ARGV[2])
			else
				redis.call('DEL', KEYS[1])
				redis.call('SET', KEYS[2], '1', 'EX', ARGV[2])
			end
			return 1
			""", Long.class);

	private final StringRedisTemplate redis;

	public void checkLocked(String loginId) {
		if (redis.hasKey(lockKey(loginId))) {
			throw new BusinessException(AuthErrorCode.ACCOUNT_LOCKED);
		}
	}

	/** 한꺼번에 여러 번 시도해도 결과를 5번까지만 알 수 있게, 대조하는 동안 잠겼으면 423 */
	public void recordFailure(String loginId) {
		Long recorded = redis.execute(RECORD_FAILURE, List.of(failureKey(loginId), lockKey(loginId)),
				String.valueOf(MAX_FAILURES), String.valueOf(LOCK_TIME.toSeconds()));
		if (recorded == 0) {
			throw new BusinessException(AuthErrorCode.ACCOUNT_LOCKED);
		}
	}

	/** 비밀번호가 맞아도 대조하는 동안 잠겼으면 423 */
	public void recordSuccess(String loginId) {
		checkLocked(loginId);
		redis.delete(failureKey(loginId));
	}

	/** 비밀번호를 새로 정하면 실패 횟수와 잠금을 모두 지움 (1.1.5) */
	public void reset(String loginId) {
		redis.delete(List.of(failureKey(loginId), lockKey(loginId)));
	}

	private static String failureKey(String loginId) {
		return "login:failure:" + Sha256.hex(loginId);
	}

	private static String lockKey(String loginId) {
		return "login:lock:" + Sha256.hex(loginId);
	}
}
