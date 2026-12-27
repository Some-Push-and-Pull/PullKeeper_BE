package com.pullkeeper.view.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** API 파라미터 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "endpoint_params")
public class EndpointParam {

	/** API 파라미터 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** API ID (endpoints.id) */
	@Column(nullable = false)
	private Long endpointId;

	/** 위치 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ParamLocation location;

	/** 파라미터명 */
	@Column(length = 200, nullable = false)
	private String name;

	/** 값 형식 */
	@Column(length = 30)
	private String valueType;

	/** 필수 여부 */
	@Column(name = "is_required")
	private Boolean required;

	/** 예시 값 */
	@Column(length = 1000)
	private String exampleValue;
}
