package com.pullkeeper.view.dto;

import java.util.List;

/** VIEW-003 응답. 이동 기록이 없는 실행이면 빈 배열 */
public record ScreenEdgeListResponse(List<Edge> edges) {

	/** roleIds는 이 이동을 기록한 역할. 메뉴 이동과 리다이렉트를 선에서 빼는 것은 프론트 담당 */
	public record Edge(Long fromScreenId, Long toScreenId, List<Long> roleIds, boolean viaGlobalMenu, boolean isRedirect) {
	}
}
