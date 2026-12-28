package com.pullkeeper.auth.service;

import com.pullkeeper.auth.AuthErrorCode;
import com.pullkeeper.auth.dto.LoginRequest;
import com.pullkeeper.auth.dto.SignupRequest;
import com.pullkeeper.auth.dto.TokenResponse;
import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.auth.security.JwtProvider;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

	private static final int MAX_SAVE_ATTEMPTS = 3;
	private static final Pattern LOGIN_ID = Pattern.compile(SignupRequest.LOGIN_ID_PATTERN);

	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;
	private final LoginAttemptService loginAttempts;
	private final RefreshTokenStore refreshTokens;
	private final JwtProvider jwtProvider;
	/** 없는 아이디일 때 대조할 가짜 해시. 실제와 같은 강도로 만들어 걸리는 시간을 맞춤 */
	private final String dummyHash;

	public AuthService(UserRepository users, PasswordEncoder passwordEncoder, LoginAttemptService loginAttempts,
			RefreshTokenStore refreshTokens, JwtProvider jwtProvider) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.loginAttempts = loginAttempts;
		this.refreshTokens = refreshTokens;
		this.jwtProvider = jwtProvider;
		this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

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

	/** 로그인 (1.1.1). 없는 아이디와 틀린 비밀번호는 응답, 잠금, 걸리는 시간이 모두 같아야 함 */
	public IssuedTokens login(LoginRequest request) {
		String loginId = request.loginId();
		loginAttempts.checkLocked(loginId);
		Optional<User> found = findByLoginId(loginId);
		boolean matches = passwordEncoder.matches(request.password(),
				found.map(User::getPasswordHash).orElse(dummyHash));
		if (found.isEmpty() || !matches) {
			loginAttempts.recordFailure(loginId);
			throw new BusinessException(AuthErrorCode.INVALID_CREDENTIALS);
		}
		loginAttempts.recordSuccess(loginId);
		User user = found.get();
		users.updateLastLoginAt(user.getId(), LocalDateTime.now());
		return withAccessToken(user, refreshTokens.issue(user.getPublicId()));
	}

	/** 토큰 다시 받기 (1.1.3). 실패한 이유는 구분하지 않고 모두 401 */
	public IssuedTokens refresh(String refreshToken) {
		RefreshTokenStore.Rotated rotated = Optional.ofNullable(refreshToken).flatMap(refreshTokens::rotate)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
		User user = users.findByPublicId(rotated.publicId())
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
		return withAccessToken(user, rotated.token());
	}

	/** 로그아웃 (1.1.3). 이미 나간 access token은 만료될 때까지 쓸 수 있음 */
	public void logout(String refreshToken) {
		if (refreshToken != null) {
			refreshTokens.revoke(refreshToken);
		}
	}

	private IssuedTokens withAccessToken(User user, String refreshToken) {
		return new IssuedTokens(new TokenResponse(jwtProvider.createAccessToken(user.getPublicId()),
				user.getLoginId()), refreshToken);
	}

	/** MySQL은 안 보이는 글자를 무시하고 같은 아이디로 봄. 잠금을 피하지 못하게 형식에 맞을 때만 조회 */
	private Optional<User> findByLoginId(String loginId) {
		return LOGIN_ID.matcher(loginId).matches() ? users.findByLoginId(loginId) : Optional.empty();
	}
}
