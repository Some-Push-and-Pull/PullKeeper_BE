package com.pullkeeper.auth.service;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.auth.dto.SignupRequest;
import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.exception.BusinessException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

	private static final int MAX_SAVE_ATTEMPTS = 3;

	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;

	/** 회원가입 (1.2.2). 저장 오류를 트랜잭션 밖에서 잡아야 하므로 @Transactional을 붙이지 않음 */
	public void signup(SignupRequest request) {
		rejectUsedLoginId(request.loginId());
		// 걸리는 시간으로 가입 여부가 드러나지 않게, 이미 가입된 이메일이어도 해시 계산
		String passwordHash = passwordEncoder.encode(request.password());
		if (!users.existsByEmail(request.email())) {
			save(request, passwordHash);
		}
	}

	/** 동시에 가입해 UNIQUE에 걸리거나 데드락으로 취소되면, 어느 칸이 겹쳤는지 다시 조회해 처리 */
	private void save(SignupRequest request, String passwordHash) {
		for (int attempt = 1; ; attempt++) {
			try {
				users.saveAndFlush(User.builder()
						.publicId(UUID.randomUUID().toString())
						.loginId(request.loginId())
						.email(request.email())
						.passwordHash(passwordHash)
						.build());
				return;
			} catch (DataIntegrityViolationException | CannotAcquireLockException e) {
				rejectUsedLoginId(request.loginId());
				if (users.existsByEmail(request.email())) {
					return;
				}
				// 아이디와 이메일이 모두 비어 있으면 새 public_id로 다시 저장
				if (attempt == MAX_SAVE_ATTEMPTS) {
					throw e;
				}
			}
		}
	}

	private void rejectUsedLoginId(String loginId) {
		if (users.existsByLoginId(loginId)) {
			throw new BusinessException(AuthErrorCode.LOGIN_ID_DUPLICATED);
		}
	}
}
