package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.mail.BackgroundMailer;
import com.pullkeeper.common.mail.BackgroundMailer.Mail;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 메일 서버와 Redis 없이, 누구에게 무엇을 보내는지만 확인 (1.1.4) */
class AccountRecoveryServiceTest {

	private static final String EMAIL = "tester@example.com";

	private final UserRepository users = mock(UserRepository.class);
	private final MailLimitService limit = mock(MailLimitService.class);
	private final BackgroundMailer mailer = mock(BackgroundMailer.class);
	private final AccountRecoveryService service = new AccountRecoveryService(users, limit, mailer);

	/** 뒤에서 할 일을 꺼냄. 이때까지 회원을 찾지 않아야 응답 시간이 같음 */
	@SuppressWarnings("unchecked")
	private Supplier<Optional<Mail>> requested() {
		when(limit.tryAcquire(MailLimitService.Purpose.FIND_ID, EMAIL)).thenReturn(true);
		service.sendLoginId(EMAIL);
		ArgumentCaptor<Supplier<Optional<Mail>>> mail = ArgumentCaptor.forClass(Supplier.class);
		verify(mailer).send(eq(EMAIL), mail.capture());
		verifyNoInteractions(users);
		return mail.getValue();
	}

	@Test
	@DisplayName("가입한 이메일이면 아이디가 적힌 메일을 만든다. 회원은 응답한 뒤에 찾는다")
	void sendsLoginId() {
		Supplier<Optional<Mail>> mail = requested();
		when(users.findByEmail(EMAIL)).thenReturn(Optional.of(User.builder().loginId("tester01").email(EMAIL).build()));

		assertThat(mail.get()).hasValueSatisfying(m -> {
			assertThat(m.subject()).isEqualTo("[PullKeeper] 아이디 안내");
			assertThat(m.text()).contains("tester01");
		});
	}

	@Test
	@DisplayName("가입하지 않은 이메일도 똑같이 처리하지만 보낼 메일이 없다")
	void sendsNothingToUnknownEmail() {
		Supplier<Optional<Mail>> mail = requested();
		when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());

		assertThat(mail.get()).isEmpty();
	}

	@Test
	@DisplayName("안 보이는 글자를 끼운 이메일로 회원이 찾아져도, 가입한 주소와 다르면 보내지 않는다")
	void sendsOnlyToExactEmail() {
		Supplier<Optional<Mail>> mail = requested();
		when(users.findByEmail(EMAIL)).thenReturn(
				Optional.of(User.builder().loginId("tester01").email("tes\u200bter@example.com").build()));

		assertThat(mail.get()).isEmpty();
	}

	@Test
	@DisplayName("횟수를 넘으면 오류 없이 끝나고 메일을 보내지 않는다")
	void stopsOverLimit() {
		when(limit.tryAcquire(MailLimitService.Purpose.FIND_ID, EMAIL)).thenReturn(false);

		service.sendLoginId(EMAIL);
		verify(mailer, never()).send(anyString(), any());
		verifyNoInteractions(users);
	}
}
