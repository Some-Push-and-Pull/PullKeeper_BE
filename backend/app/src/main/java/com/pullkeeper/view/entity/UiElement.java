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

/** 화면 요소 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Entity
@Table(name = "ui_elements")
public class UiElement {

	/** 화면 요소 ID */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 화면 역할 진입 ID (screen_role_views.id) */
	@Column(nullable = false)
	private Long screenRoleViewId;

	/** 요소 종류. BUTTON, LINK, TAB, MENU, INPUT, SELECT, OTHER. 모르면 비워 둔다 */
	@Column(length = 20)
	private String kind;

	/** 요소 글자 */
	@Column(length = 200)
	private String text;

	/** 요소 X */
	@Column(name = "box_x")
	private Integer boxX;

	/** 요소 Y */
	@Column(name = "box_y")
	private Integer boxY;

	/** 요소 너비 */
	@Column(name = "box_w")
	private Integer boxW;

	/** 요소 높이 */
	@Column(name = "box_h")
	private Integer boxH;
}
