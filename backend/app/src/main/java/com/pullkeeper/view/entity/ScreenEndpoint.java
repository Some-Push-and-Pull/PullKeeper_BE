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

/** 화면 API 연결 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "screen_endpoints")
public class ScreenEndpoint {

	/** 화면 API 연결 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 화면 ID (screens.id) */
	@Column(nullable = false)
	private Long screenId;

	/** API ID (endpoints.id) */
	@Column(nullable = false)
	private Long endpointId;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 호출 계기 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private TriggerKind triggerKind;

	/** 이 화면에서 받은 응답 코드. 0은 응답 없음, null은 보내지 않음 */
	private Integer statusCode;

	/** 요소 ID (ui_elements.id) */
	private Long uiElementId;

	/** 요청 응답 ID (exchanges.id) */
	private Long exchangeId;
}
