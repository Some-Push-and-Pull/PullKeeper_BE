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
import java.util.Map;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 요청 응답 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "exchanges")
public class Exchange {

	/** 요청 응답 예시 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** API ID (endpoints.id) */
	@Column(nullable = false)
	private Long endpointId;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 보낸 계정 ID (target_accounts.id) */
	private Long targetAccountId;

	/** 요청 종류 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ExchangeKind kind;

	/** 부른 화면 주소 */
	@Column(length = 1000)
	private String pageUrl;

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

	/** 막은 이유 */
	@Enumerated(EnumType.STRING)
	private BlockReason blockReason;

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

	/** 기록 일시 */
	@Column(secondPrecision = 0, nullable = false)
	private LocalDateTime recordedAt;
}
