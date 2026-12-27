package com.pullkeeper.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/** 진단웹 회원 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "users")
public class User {

	/** 진단웹 회원 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 공개 식별자 */
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(length = 36, nullable = false)
	private String publicId;

	/** 이메일 */
	@Column(length = 255, nullable = false)
	private String email;

	/** 이름(자동 발급) */
	@Column(length = 50, nullable = false)
	private String name;

	/** 비밀번호 해시 */
	@Column(length = 255, nullable = false)
	private String passwordHash;

	/** 로그인 실패 횟수 */
	@Column(nullable = false)
	private int failedLoginCount;

	/** 잠금 해제 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime lockedUntil;

	/** 마지막 로그인 */
	@Column(secondPrecision = 0)
	private LocalDateTime lastLoginAt;

	/** 생성 일시 */
	@CreationTimestamp
	@Column(secondPrecision = 0, nullable = false, updatable = false)
	private LocalDateTime createdAt;

	/** 수정 일시 */
	@UpdateTimestamp
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime updatedAt;

	/** 로그인 실패 횟수와 잠금은 이 테이블이 아니라 Redis에 둔다 (1.1.2) */
	public void recordLogin() {
		lastLoginAt = LocalDateTime.now();
	}
}
