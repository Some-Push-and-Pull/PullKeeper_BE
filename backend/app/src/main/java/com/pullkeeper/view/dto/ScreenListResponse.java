package com.pullkeeper.view.dto;

import com.pullkeeper.view.entity.Screen;
import com.pullkeeper.view.entity.ScreenAccess;
import java.util.List;

/** VIEW-002 응답. 열(세그먼트 수), 정렬 키 순서 */
public record ScreenListResponse(List<Item> screens) {

	/** name은 붙인 이름이 없으면 null. endpointTotal은 역할과 상관없이 이 화면이 부른 API 수 */
	public record Item(Long screenId, String routeTemplate, String name, int segmentCount, String sortKey,
			int endpointTotal, List<View> views) {

		public static Item of(Screen screen, String name, int endpointTotal, List<View> views) {
			return new Item(screen.getId(), screen.getRouteTemplate(), name, screen.getSegmentCount(), screen.getSortKey(),
					endpointTotal, views);
		}
	}

	/** 역할 하나로 본 화면. allRequestsFailed가 true면 화면에 "확인 필요" 표시 */
	public record View(Long roleId, ScreenAccess access, boolean isEstimated, String unknownReason, int allowedEndpoints,
			boolean allRequestsFailed, boolean hasCapture) {
	}
}
