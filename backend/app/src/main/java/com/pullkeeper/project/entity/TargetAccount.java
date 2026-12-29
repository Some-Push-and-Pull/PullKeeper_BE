package com.pullkeeper.project.entity;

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
import org.hibernate.annotations.UpdateTimestamp;

/** 테스트 계정 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "target_accounts")
public class TargetAccount {

	/** 테스트 계정 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 계정 별칭 */
	@Column(length = 50, nullable = false)
	private String alias;

	/** 소속 */
	@Column(length = 100)
	private String groupName;

	/** 일회용 계정 여부 */
	@Column(name = "is_disposable", nullable = false)
	private boolean disposable;

	/** 로그인 ID */
	@Column(length = 255, nullable = false)
	private String loginId;

	/** 암호화 비밀번호 */
	@Column(length = 512, nullable = false)
	private byte[] passwordEnc;

	/** 숨김 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime hiddenAt;

	/** 생성 일시 */
	@CreationTimestamp
	@Column(secondPrecision = 0, nullable = false, updatable = false)
	private LocalDateTime createdAt;

	/** 수정 일시 */
	@UpdateTimestamp
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime updatedAt;

	public void change(String alias, String loginId, boolean disposable) {
		this.alias = alias;
		this.loginId = loginId;
		this.disposable = disposable;
	}

	public void changePassword(byte[] passwordEnc) {
		this.passwordEnc = passwordEnc;
	}

	/** 비밀번호는 남겨 둠. 대기 중인 실행이 이 계정으로 로그인할 수 있음 */
	public void hide() {
		hiddenAt = LocalDateTime.now();
	}
}
