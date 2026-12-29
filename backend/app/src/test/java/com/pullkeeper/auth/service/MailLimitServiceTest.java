package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.service.MailLimitService.Purpose;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Redis 없이, 넘기는 키와 제한 값만 확인. 횟수를 세는 스크립트는 Redis가 있어야 확인됨 */
class MailLimitServiceTest {

	private static final String EMAIL = "tester@example.com";

	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	private final MailLimitService service = new MailLimitService(redis);

	@Test
	@DisplayName("1분, 하루, 10번으로 세고 키에는 이메일 원문을 넣지 않는다")
	void countsByHashedEmail() {
		String key = "FIND_ID:" + Sha256.hex(EMAIL);
		when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
				eq(List.of("mail:interval:" + key, "mail:day:" + key)), eq("60"), eq("86400"), eq("10")))
				.thenReturn(1L, 0L);

		assertThat(service.tryAcquire(Purpose.FIND_ID, EMAIL)).isTrue();
		assertThat(service.tryAcquire(Purpose.FIND_ID, EMAIL)).isFalse();
	}
}
