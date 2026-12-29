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

/** 대상 웹 역할 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "target_roles")
public class TargetRole {

	/** 대상 웹 역할 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트 ID (projects.id) */
	@Column(nullable = false)
	private Long projectId;

	/** 역할 키 */
	@Column(length = 50, nullable = false)
	private String roleKey;

	/** 표시 이름 */
	@Column(length = 50, nullable = false)
	private String displayName;

	/** 비로그인 여부 */
	@Column(name = "is_anonymous", nullable = false)
	private boolean anonymous;

	/** 직급 순서 (1이 가장 높음) */
	private Integer rankLevel;

	/** 숨김 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime hiddenAt;

	/** 역할 키는 이름과 순서가 바뀌어도 그대로 둠 */
	public void change(String displayName, int rankLevel) {
		this.displayName = displayName;
		this.rankLevel = rankLevel;
	}

	public void hide() {
		hiddenAt = LocalDateTime.now();
	}
}
