package com.pullkeeper.common.mail;

import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** 메일 서버 연결 (1.1.4). 계정을 적지 않으면 로컬 메일 확인 도구(Mailpit)에 로그인 없이 보냄 */
@Configuration
public class MailConfig {

	/** 메일 서버가 답하지 않을 때 기다리는 시간. 기본값은 끝없이 기다림 */
	private static final String TIMEOUT_MILLIS = "5000";

	@Bean
	JavaMailSender mailSender(@Value("${app.mail.host}") String host, @Value("${app.mail.port}") int port,
			@Value("${app.mail.username}") String username, @Value("${app.mail.password}") String password) {
		JavaMailSenderImpl sender = new JavaMailSenderImpl();
		sender.setHost(host);
		sender.setPort(port);
		sender.setDefaultEncoding("UTF-8");
		Properties smtp = sender.getJavaMailProperties();
		smtp.setProperty("mail.smtp.connectiontimeout", TIMEOUT_MILLIS);
		smtp.setProperty("mail.smtp.timeout", TIMEOUT_MILLIS);
		smtp.setProperty("mail.smtp.writetimeout", TIMEOUT_MILLIS);
		if (!username.isBlank()) {
			sender.setUsername(username);
			sender.setPassword(password);
			// 암호화되지 않은 연결로 메일 계정의 비밀번호가 나가는 것을 막음
			smtp.setProperty("mail.smtp.starttls.enable", "true");
			smtp.setProperty("mail.smtp.starttls.required", "true");
			smtp.setProperty("mail.smtp.ssl.checkserveridentity", "true");
		}
		return sender;
	}
}
