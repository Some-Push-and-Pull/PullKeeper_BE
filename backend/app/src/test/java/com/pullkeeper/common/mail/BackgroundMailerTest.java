package com.pullkeeper.common.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.pullkeeper.common.mail.BackgroundMailer.Mail;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** 메일 서버 없이, 보내는 때와 실패했을 때의 로그만 확인 (1.1.4) */
class BackgroundMailerTest {

	private static final String TO = "tester@example.com";
	private static final Mail MAIL = new Mail("제목", "가입한 아이디는 tester01입니다.");

	private final JavaMailSender sender = mock(JavaMailSender.class);
	/** 뒤에서 할 일을 바로 하지 않고 모아 둠 */
	private final List<Runnable> tasks = new ArrayList<>();

	private void runTasks() {
		tasks.forEach(Runnable::run);
	}

	@Test
	@DisplayName("보내 달라고 한 순간에는 아무 일도 하지 않고, 뒤에서 메일을 만들어 보낸다")
	void sendsInBackground() {
		new BackgroundMailer(sender, tasks::add, "team@example.com").send(TO, () -> Optional.of(MAIL));
		verifyNoInteractions(sender);

		runTasks();
		ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(sender).send(message.capture());
		assertThat(message.getValue().getFrom()).isEqualTo("team@example.com");
		assertThat(message.getValue().getTo()).containsExactly(TO);
		assertThat(message.getValue().getSubject()).isEqualTo("제목");
		assertThat(message.getValue().getText()).isEqualTo(MAIL.text());
	}

	@Test
	@DisplayName("만들 메일이 없으면 보내지 않는다")
	void skipsEmpty() {
		new BackgroundMailer(sender, tasks::add, "").send(TO, Optional::empty);
		runTasks();
		verify(sender, never()).send(any(SimpleMailMessage.class));
	}

	@Test
	@DisplayName("실패하면 이유만 로그에 남긴다. 이메일은 일부를 가리고 본문은 남기지 않는다")
	void logsFailureWithoutPersonalData() {
		doThrow(new MailSendException("550 no such user <Tester@Example.com>\r\nbye")).when(sender)
				.send(any(SimpleMailMessage.class));
		Logger logger = (Logger) LoggerFactory.getLogger(BackgroundMailer.class);
		ListAppender<ILoggingEvent> logs = new ListAppender<>();
		logs.start();
		logger.addAppender(logs);
		try {
			new BackgroundMailer(sender, tasks::add, "").send(TO, () -> Optional.of(MAIL));
			runTasks();
		} finally {
			logger.detachAppender(logs);
		}

		assertThat(logs.list).singleElement().satisfies(event -> {
			assertThat(event.getFormattedMessage()).contains("te***@example.com", "550 no such user <***> bye")
					.doesNotContainIgnoringCase(TO).doesNotContain("tester01");
			assertThat(event.getThrowableProxy()).isNull();
		});
	}

	@Test
	@DisplayName("메일 계정을 적으면 암호화된 연결로만 보낸다. 적지 않으면 로그인하지 않는다")
	void requiresEncryptionWithAccount() {
		MailConfig config = new MailConfig();
		JavaMailSenderImpl account =
				(JavaMailSenderImpl) config.mailSender("smtp.example.com", 587, "team@example.com", "dummy-password");
		JavaMailSenderImpl local = (JavaMailSenderImpl) config.mailSender("localhost", 1025, "", "");

		assertThat(account.getUsername()).isEqualTo("team@example.com");
		assertThat(account.getJavaMailProperties()).containsEntry("mail.smtp.starttls.required", "true");
		assertThat(local.getUsername()).isNull();
		Properties smtp = local.getJavaMailProperties();
		assertThat(smtp).doesNotContainKey("mail.smtp.starttls.required").containsEntry("mail.smtp.timeout", "5000");
	}
}
