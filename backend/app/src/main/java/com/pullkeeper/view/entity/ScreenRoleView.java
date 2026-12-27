package com.pullkeeper.view.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 화면별 역할 진입 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "screen_role_views")
public class ScreenRoleView {

	/** 화면별 역할 진입 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 화면 ID (screens.id) */
	@Column(nullable = false)
	private Long screenId;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 진입 결과 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ScreenAccess access;

	/** 추정 여부 */
	@Column(name = "is_estimated", nullable = false)
	private boolean estimated;

	/** 미확인 이유 */
	@Column(length = 200)
	private String unknownReason;

	/** 리다이렉트 주소 */
	@Column(length = 500)
	private String redirectTo;

	/** 실제 주소 */
	@Column(length = 1000)
	private String rawUrl;

	/** 막힌 주소 목록 */
	@JdbcTypeCode(SqlTypes.JSON)
	private List<String> blockedUrlsJson;

	/** 캡처 경로 */
	@Column(length = 500)
	private String captureFileKey;

	/** 캡처 시각 */
	@Column(secondPrecision = 0)
	private LocalDateTime capturedAt;
}
