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
import java.util.Map;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 수동 전송 기록 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "manual_sends")
public class ManualSend {

	/** 수동 전송 기록 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 프로젝트 ID (projects.id) */
	@Column(nullable = false)
	private Long projectId;

	/** 담은 API ID (manual_requests.id) */
	@Column(nullable = false)
	private Long manualRequestId;

	/** 회원 ID (users.id) */
	@Column(nullable = false)
	private Long userId;

	/** 메서드 */
	@Column(length = 10, nullable = false)
	private String method;

	/** 경로 틀 */
	@Column(length = 500, nullable = false)
	private String pathTemplate;

	/** API ID (endpoints.id) */
	private Long endpointId;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 테스트 계정 ID (target_accounts.id) */
	private Long targetAccountId;

	/** 고침 여부 */
	@Column(name = "is_modified", nullable = false)
	private boolean modified;

	/** 요청 주소 */
	@Column(length = 2000, nullable = false)
	private String url;

	/** 요청 헤더 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false)
	private Map<String, String> reqHeadersJson;

	/** 요청 본문 형식 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private BodyType reqBodyType;

	/** 요청 본문 경로 */
	@Column(length = 500)
	private String reqBodyFileKey;

	/** 상태 코드 */
	private Integer statusCode;

	/** 응답 헤더 */
	@JdbcTypeCode(SqlTypes.JSON)
	private Map<String, String> resHeadersJson;

	/** 응답 형식 */
	@Column(length = 100)
	private String resContentType;

	/** 응답 크기 */
	private Integer resSizeBytes;

	/** 응답 잘림 여부 */
	@Column(nullable = false)
	private boolean resTruncated;

	/** 응답 본문 경로 */
	@Column(length = 500)
	private String resBodyFileKey;

	/** 응답 시간 */
	private Integer timeMs;

	/** 오류 메시지 */
	@Column(length = 1000)
	private String errorMessage;

	/** 바꾸기 전 본문 경로 */
	@Column(length = 500)
	private String beforeBodyFileKey;

	/** 정리 상태. 데이터를 바꾼 요청이 아니면 비워 둔다 */
	@Enumerated(EnumType.STRING)
	private CleanupStatus cleanupStatus;

	/** 변경 내역에서 뺀 일시 */
	@Column(secondPrecision = 0)
	private LocalDateTime changeRemovedAt;

	/** 전송 일시 */
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime sentAt;
}
