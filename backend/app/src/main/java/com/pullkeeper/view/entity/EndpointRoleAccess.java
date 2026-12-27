package com.pullkeeper.view.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** API 역할별 호출 가능 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@IdClass(EndpointRoleAccess.Key.class)
@Table(name = "endpoint_role_access")
public class EndpointRoleAccess {

	/** API ID (endpoints.id) */
	@Id
	private Long endpointId;

	/** 역할 ID (target_roles.id) */
	@Id
	private Long targetRoleId;

	/** 호출 결과 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private AccessResult result;

	/** 미확인 이유 */
	@Enumerated(EnumType.STRING)
	private UnknownReason unknownReason;

	/** 수직 판정 근거 (exchanges.id) */
	private Long exchangeId;

	/** 권한 의심 */
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Suspicion suspicion;

	/** 수평 판정 */
	@Enumerated(EnumType.STRING)
	private HorizontalResult horizontalResult;

	/** 수평 판정 근거 (exchanges.id) */
	private Long horizontalExchangeId;

	public record Key(Long endpointId, Long targetRoleId) implements Serializable {
	}
}
