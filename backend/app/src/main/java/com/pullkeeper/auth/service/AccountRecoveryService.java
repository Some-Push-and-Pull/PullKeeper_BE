package com.pullkeeper.auth.service;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.mail.BackgroundMailer;
import com.pullkeeper.common.mail.BackgroundMailer.Mail;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 아이디 찾기 (1.1.4) */
@Service
@RequiredArgsConstructor
public class AccountRecoveryService {

	private final UserRepository users;
	private final MailLimitService mailLimit;
	private final BackgroundMailer mailer;

	/** 가입한 이메일인지, 메일을 보냈는지 알리지 않음. 회원 찾기도 응답한 뒤에 해서 걸리는 시간이 같음 */
	public void sendLoginId(String email) {
		if (mailLimit.tryAcquire(MailLimitService.Purpose.FIND_ID, email)) {
			// MySQL은 안 보이는 글자를 무시하고 같은 이메일로 봄. 가입한 주소와 정확히 같을 때만 보냄
			mailer.send(email, () -> users.findByEmail(email)
					.filter(user -> user.getEmail().equals(email)).map(AccountRecoveryService::loginIdMail));
		}
	}

	private static Mail loginIdMail(User user) {
		return new Mail("[PullKeeper] 아이디 안내", "가입한 아이디는 " + user.getLoginId() + "입니다.\n\n"
				+ "직접 요청하지 않았다면 이 메일을 무시하세요.");
	}
}
