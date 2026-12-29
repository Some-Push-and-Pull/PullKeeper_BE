package com.pullkeeper.auth.service;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.auth.dto.PasswordResetConfirmRequest;
import com.pullkeeper.auth.dto.PasswordResetRequest;
import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.mail.BackgroundMailer;
import com.pullkeeper.common.mail.BackgroundMailer.Mail;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** 비밀번호 찾기 (1.1.5) */
@Service
public class PasswordResetService {

	private final UserRepository users;
	private final MailLimitService mailLimit;
	private final BackgroundMailer mailer;
	private final PasswordResetTokenStore resetTokens;
	private final RefreshTokenStore refreshTokens;
	private final LoginAttemptService loginAttempts;
	private final PasswordEncoder passwordEncoder;
	/** 토큰은 # 뒤에 붙임. 브라우저가 서버로 보내지 않아 접속 기록에 남지 않음 */
	private final String linkPrefix;

	public PasswordResetService(UserRepository users, MailLimitService mailLimit, BackgroundMailer mailer,
			PasswordResetTokenStore resetTokens, RefreshTokenStore refreshTokens, LoginAttemptService loginAttempts,
			PasswordEncoder passwordEncoder, @Value("${app.base-url}") String baseUrl) {
		this.users = users;
		this.mailLimit = mailLimit;
		this.mailer = mailer;
		this.resetTokens = resetTokens;
		this.refreshTokens = refreshTokens;
		this.loginAttempts = loginAttempts;
		this.passwordEncoder = passwordEncoder;
		this.linkPrefix = baseUrl.replaceAll("/+$", "") + "/reset-password#token=";
	}

	/** 아이디와 이메일이 맞는지 드러나지 않게 모두 응답한 뒤에 처리 */
	public void sendLink(PasswordResetRequest request) {
		// 둘이 맞을 때만 횟수를 셈. 틀린 요청도 세면 남이 이메일만 알아도 하루치를 다 써서 막을 수 있음
		mailer.send(request.email(), () -> users.findByLoginId(request.loginId())
				.filter(user -> user.getEmail().equals(request.email()))
				.filter(user -> mailLimit.tryAcquire(MailLimitService.Purpose.PASSWORD_RESET, user.getEmail()))
				.map(user -> linkMail(resetTokens.issue(user.getPublicId()))));
	}

	/** 비밀번호를 먼저 바꾸고 로그인을 끝냄. 순서가 바뀌면 그 사이에 예전 비밀번호로 다시 로그인할 수 있음 */
	public void changePassword(PasswordResetConfirmRequest request) {
		User user = resetTokens.take(request.token()).flatMap(users::findByPublicId)
				.orElseThrow(() -> new BusinessException(AuthErrorCode.INVALID_TOKEN));
		users.updatePasswordHash(user.getId(), passwordEncoder.encode(request.newPassword()), LocalDateTime.now());
		refreshTokens.revokeAll(user.getPublicId());
		loginAttempts.reset(user.getLoginId());
	}

	private Mail linkMail(String token) {
		return new Mail("[PullKeeper] 비밀번호 재설정 안내", "아래 링크에서 새 비밀번호를 정하세요. 30분 동안 한 번만 쓸 수 있습니다.\n\n"
				+ linkPrefix + token + "\n\n직접 요청하지 않았다면 이 메일을 무시하세요. 비밀번호는 바뀌지 않습니다.");
	}
}
