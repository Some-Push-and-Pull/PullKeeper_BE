package com.pullkeeper.crawl.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 대상 웹 세션 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "target_sessions")
public class TargetSession {

	/** 대상 웹 세션 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 테스트 계정 ID (target_accounts.id) */
	@Column(nullable = false)
	private Long targetAccountId;

	/** 인증 방식. 세션 상태 파일만 올렸을 때는 비워 둔다 */
	@Enumerated(EnumType.STRING)
	private AuthType authType;

	/** 암호화 액세스 토큰 */
	@Column(length = 4096)
	private byte[] accessTokenEnc;

	/** 암호화 쿠키 */
	@Column(length = 8192)
	private byte[] cookiesEnc;

	/** 암호화 CSRF 토큰 */
	@Column(length = 1024)
	private byte[] csrfTokenEnc;

	/** 암호화 세션 상태 파일 */
	@Column(length = 16777215)
	private byte[] storageStateEnc;

	/** 획득 일시 */
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime obtainedAt;

	/** 만료 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime expiresAt;
}
