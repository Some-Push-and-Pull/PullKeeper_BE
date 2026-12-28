package com.pullkeeper.diagnosis.entity;

import com.pullkeeper.view.entity.BodyType;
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
import java.util.Map;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 수동 진단에 담은 API */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "manual_requests")
public class ManualRequest {

	/** 담은 API ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트 ID (projects.id) */
	@Column(nullable = false)
	private Long projectId;

	/** 담은 회원 ID (users.id) */
	@Column(nullable = false)
	private Long createdBy;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 직접 만든 요청 여부 */
	@Column(name = "is_custom", nullable = false)
	private boolean custom;

	/** 메서드 */
	@Column(length = 10, nullable = false)
	private String method;

	/** 호스트 */
	@Column(length = 255, nullable = false)
	private String host;

	/** 경로 틀 */
	@Column(length = 500, nullable = false)
	private String pathTemplate;

	/** 파라미터 이름 목록 */
	@JdbcTypeCode(SqlTypes.JSON)
	private List<String> paramNamesJson;

	/** 원본 요청 주소 */
	@Column(length = 2000)
	private String url;

	/** 원본 요청 헤더 */
	@JdbcTypeCode(SqlTypes.JSON)
	private Map<String, String> reqHeadersJson;

	/** 원본 요청 본문 형식 */
	@Enumerated(EnumType.STRING)
	private BodyType reqBodyType;

	/** 원본 요청 본문 경로 */
	@Column(length = 500)
	private String reqBodyFileKey;

	/** 원본 상태 코드 */
	private Integer statusCode;

	/** 원본 응답 헤더 */
	@JdbcTypeCode(SqlTypes.JSON)
	private Map<String, String> resHeadersJson;

	/** 원본 응답 형식 */
	@Column(length = 100)
	private String resContentType;

	/** 원본 응답 크기 */
	private Integer resSizeBytes;

	/** 원본 응답 잘림 여부 */
	private Boolean resTruncated;

	/** 원본 응답 본문 경로 */
	@Column(length = 500)
	private String resBodyFileKey;

	/** 원본 응답 시간 */
	private Integer timeMs;

	/** 판정 */
	@Enumerated(EnumType.STRING)
	private Verdict verdict;

	/** 점검 항목 번호 */
	@Column(length = 10)
	private String checkItem;

	/** 목록에서 뺀 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime removedAt;

	/** 담은 일시 */
	@CreationTimestamp
	@Column(secondPrecision = 0, nullable = false, updatable = false)
	private LocalDateTime createdAt;
}
