package com.pullkeeper.project.entity;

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
import org.hibernate.annotations.UpdateTimestamp;

/** 진단원이 고른 답 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "access_expectations")
public class AccessExpectation {

	/** 진단원이 고른 답 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트 ID (projects.id) */
	@Column(nullable = false)
	private Long projectId;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 호스트 */
	@Column(length = 255, nullable = false)
	private String host;

	/** 메서드 */
	@Column(length = 10, nullable = false)
	private String method;

	/** 경로 틀 */
	@Column(length = 500, nullable = false)
	private String pathTemplate;

	/** 맞는 결과 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ExpectedAccess expected;

	/** 수정 회원 ID (users.id) */
	@Column(nullable = false)
	private Long updatedBy;

	/** 수정 일시 */
	@UpdateTimestamp
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime updatedAt;
}
