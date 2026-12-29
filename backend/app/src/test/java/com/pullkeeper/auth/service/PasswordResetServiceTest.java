package com.pullkeeper.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.auth.dto.PasswordResetConfirmRequest;
import com.pullkeeper.auth.dto.PasswordResetRequest;
import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.mail.BackgroundMailer;
import com.pullkeeper.common.mail.BackgroundMailer.Mail;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 메일 서버, DB, Redis 없이 링크를 보내는 조건과 비밀번호를 바꾸는 순서를 확인 (1.1.5) */
class PasswordResetServiceTest {

	private static final String EMAIL = "tester@example.com";
	private static final PasswordResetConfirmRequest CONFIRM = new PasswordResetConfirmRequest("dummy-token", "New-pass-02");

	private final UserRepository users = mock(UserRepository.class);
	private final MailLimitService limit = mock(MailLimitService.class);
	private final BackgroundMailer mailer = mock(BackgroundMailer.class);
	private final PasswordResetTokenStore resetTokens = mock(PasswordResetTokenStore.class);
	private final RefreshTokenStore refreshTokens = mock(RefreshTokenStore.class);
	private final LoginAttemptService attempts = mock(LoginAttemptService.class);
	private final PasswordEncoder encoder = mock(PasswordEncoder.class);
	private final PasswordResetService service = new PasswordResetService(users, limit, mailer, resetTokens,
			refreshTokens, attempts, encoder, "https://pullkeeper.example/");

	@BeforeEach
	void savedUser() {
		Optional<User> user = Optional.of(User.builder().id(7L).publicId("public-1").loginId("tester01").email(EMAIL).build());
		when(users.findByLoginId("tester01")).thenReturn(user);
		when(users.findByPublicId("public-1")).thenReturn(user);
		when(limit.tryAcquire(MailLimitService.Purpose.PASSWORD_RESET, EMAIL)).thenReturn(true);
		when(resetTokens.issue("public-1")).thenReturn("dummy-token");
	}

	/** 뒤에서 만드는 메일을 꺼냄. 그 전에는 회원을 찾지 않아야 응답 시간이 같음 */
	@SuppressWarnings("unchecked")
	private Optional<Mail> mailFor(String loginId, String email) {
		service.sendLink(new PasswordResetRequest(loginId, email));
		ArgumentCaptor<Supplier<Optional<Mail>>> mail = ArgumentCaptor.forClass(Supplier.class);
		verify(mailer).send(eq(email), mail.capture());
		verifyNoInteractions(users, limit, resetTokens);
		return mail.getValue().get();
	}

	@Test
	@DisplayName("아이디와 이메일이 맞으면 서버에 정한 주소로 링크를 만든다. 회원은 응답한 뒤에 찾는다")
	void sendsLink() {
		assertThat(mailFor("tester01", EMAIL)).hasValueSatisfying(mail -> {
			assertThat(mail.subject()).isEqualTo("[PullKeeper] 비밀번호 재설정 안내");
			assertThat(mail.text()).contains("\n\nhttps://pullkeeper.example/reset-password#token=dummy-token\n\n", "30분");
		});
	}

	@Test
	@DisplayName("이메일이 다른 회원의 것이면 메일도 토큰도 만들지 않고 횟수도 세지 않는다")
	void ignoresWrongEmail() {
		assertThat(mailFor("tester01", "other@example.com")).isEmpty();
		verifyNoInteractions(limit, resetTokens);
	}

	@Test
	@DisplayName("없는 아이디면 메일도 토큰도 만들지 않는다")
	void ignoresUnknownId() {
		assertThat(mailFor("nobody", EMAIL)).isEmpty();
		verifyNoInteractions(limit, resetTokens);
	}

	@Test
	@DisplayName("횟수를 넘으면 메일을 보내지 않고, 앞서 보낸 링크도 그대로 둔다")
	void keepsOldLinkOverLimit() {
		when(limit.tryAcquire(MailLimitService.Purpose.PASSWORD_RESET, EMAIL)).thenReturn(false);
		assertThat(mailFor("tester01", EMAIL)).isEmpty();
		verifyNoInteractions(resetTokens);
	}

	@Test
	@DisplayName("비밀번호를 해시로 바꾼 다음 로그인을 모두 끝내고 잠금을 푼다")
	void changesPassword() {
		when(resetTokens.take("dummy-token")).thenReturn(Optional.of("public-1"));
		when(encoder.encode("New-pass-02")).thenReturn("new-hash");

		service.changePassword(CONFIRM);
		InOrder order = inOrder(users, refreshTokens, attempts);
		order.verify(users).updatePasswordHash(eq(7L), eq("new-hash"), any());
		order.verify(refreshTokens).revokeAll("public-1");
		order.verify(attempts).reset("tester01");
	}

	@Test
	@DisplayName("만료됐거나 이미 쓴 토큰이면 INVALID_TOKEN이고 아무것도 바꾸지 않는다")
	void rejectsUsedToken() {
		when(resetTokens.take("dummy-token")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.changePassword(CONFIRM)).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(AuthErrorCode.INVALID_TOKEN);
		verifyNoInteractions(users, refreshTokens, attempts, encoder);
	}

	@Test
	@DisplayName("요청이 로그에 찍혀도 토큰, 비밀번호, 이메일이 보이지 않는다")
	void hidesSecrets() {
		assertThat(CONFIRM.toString()).doesNotContain("dummy-token", "New-pass-02");
		assertThat(new PasswordResetRequest("tester01", EMAIL).toString()).doesNotContain(EMAIL);
	}
}
