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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** 권한 값이 있는 칸 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "target_privilege_fields")
public class TargetPrivilegeField {

	/** 권한 값 칸 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트 ID (projects.id) */
	@Column(nullable = false)
	private Long projectId;

	/** 찾은 곳 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PrivilegeSource source;

	/** 호스트 */
	@Column(length = 255, nullable = false)
	private String host;

	/** 메서드 */
	@Column(length = 10, nullable = false)
	private String method;

	/** 경로 틀 */
	@Column(length = 500, nullable = false)
	private String pathTemplate;

	/** 칸 이름 */
	@Column(length = 200, nullable = false)
	private String fieldName;

	/** 상태 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PrivilegeStatus status;

	/** 추정 여부 */
	@Column(name = "is_estimated", nullable = false)
	private boolean estimated;

	/** 직접 추가 여부 */
	@Column(name = "is_manual", nullable = false)
	private boolean manual;

	/** 생성 일시 */
	@CreationTimestamp
	@Column(secondPrecision = 0, nullable = false, updatable = false)
	private LocalDateTime createdAt;

	/** 수정 일시 */
	@UpdateTimestamp
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime updatedAt;
}
