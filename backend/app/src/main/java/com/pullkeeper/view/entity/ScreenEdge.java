package com.pullkeeper.view.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 화면 이동 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "screen_edges")
public class ScreenEdge {

	/** 화면 이동 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 출발 화면 ID (screens.id) */
	@Column(nullable = false)
	private Long fromScreenId;

	/** 도착 화면 ID (screens.id) */
	@Column(nullable = false)
	private Long toScreenId;

	/** 역할 ID (target_roles.id) */
	@Column(nullable = false)
	private Long targetRoleId;

	/** 요소 ID (ui_elements.id) */
	private Long uiElementId;

	/** 왼쪽 메뉴 이동 */
	@Column(nullable = false)
	private boolean viaGlobalMenu;

	/** 리다이렉트 여부 */
	@Column(name = "is_redirect", nullable = false)
	private boolean redirect;
}
