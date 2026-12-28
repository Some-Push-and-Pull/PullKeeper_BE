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

	/** UUID */
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(length = 36, nullable = false)
	private String publicId;

	/** 아이디. 로그인할 때 쓰고 화면에 이름으로도 보여 준다 */
	@Column(length = 20, nullable = false)
	private String loginId;

	/** 이메일. 아이디와 비밀번호 찾기에만 쓴다. 소문자로 바꿔 저장한다 */
	@Column(length = 255, nullable = false)
	private String email;

	/** 비밀번호 해시 */
	@Column(length = 255, nullable = false)
	private String passwordHash;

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
