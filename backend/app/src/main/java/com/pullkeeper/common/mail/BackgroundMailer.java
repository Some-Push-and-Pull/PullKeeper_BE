package com.pullkeeper.common.mail;

import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** 응답과 따로 메일을 보냄 (1.1.4, 1.1.5). 기다리면 걸리는 시간으로 가입 여부가 드러남 */
@Slf4j
@Component
public class BackgroundMailer {

	private static final String LOCAL_SENDER = "no-reply@pullkeeper.local";

	private final JavaMailSender sender;
	private final Executor executor;
	private final String from;

	public BackgroundMailer(JavaMailSender sender, @Qualifier("applicationTaskExecutor") Executor executor,
			@Value("${app.mail.username}") String username) {
		this.sender = sender;
		this.executor = executor;
		this.from = username.isBlank() ? LOCAL_SENDER : username;
	}

	/** 본문은 로그에 남기지 않음 */
	public record Mail(String subject, String text) {
	}

	/** 보낼 메일을 만드는 일(회원 찾기)까지 뒤에서 함. 빈 값이면 보내지 않음 */
	public void send(String to, Supplier<Optional<Mail>> mail) {
		executor.execute(() -> {
			try {
				mail.get().ifPresent(m -> sender.send(message(to, m)));
			} catch (RuntimeException e) {
				log.warn("메일을 보내지 못했습니다. to={}, reason={}: {}", mask(to), e.getClass().getSimpleName(),
						hideAddress(e.getMessage(), to));
			}
		});
	}

	private SimpleMailMessage message(String to, Mail mail) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(from);
		message.setTo(to);
		message.setSubject(mail.subject());
		message.setText(mail.text());
		return message;
	}

	/** tester@example.com은 te***@example.com. 앞부분이 짧으면 모두 가림 */
	private static String mask(String email) {
		int at = email.lastIndexOf('@');
		return email.substring(0, at > 2 ? 2 : 0) + "***" + email.substring(at);
	}

	/** 메일 서버의 오류 문구에는 받는 주소가 그대로 들어 있을 수 있음 */
	private static String hideAddress(String reason, String email) {
		return Pattern.compile(Pattern.quote(email), Pattern.CASE_INSENSITIVE).matcher(String.valueOf(reason))
				.replaceAll("***").replaceAll("\\R", " ");
	}
}
