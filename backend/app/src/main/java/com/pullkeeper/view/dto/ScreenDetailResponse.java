package com.pullkeeper.view.dto;

import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.ScreenRoleView;
import com.pullkeeper.view.entity.TriggerKind;
import java.time.LocalDateTime;
import java.util.List;

/** VIEW-004 응답. API의 메서드, 경로, 판정은 VIEW-007에서 번호로 찾는 값이라 제외 */
public record ScreenDetailResponse(Long screenId, String routeTemplate, String name, List<View> views, List<Call> endpoints) {

	/** VIEW-002의 views에 실제로 연 주소, 넘어간 주소, 막힌 주소, 찍은 시각 추가 */
	public record View(Long roleId, ScreenAccess access, boolean isEstimated, String unknownReason, int allowedEndpoints,
			boolean allRequestsFailed, boolean hasCapture, String rawUrl, String redirectTo, List<String> blockedUrls,
			LocalDateTime capturedAt) {

		private static final String ALL_FAILED = "화면을 열 때 보낸 요청이 모두 실패함";

		public static View of(ScreenListResponse.View v, ScreenRoleView row) {
			return new View(v.roleId(), v.access(), v.isEstimated(), reason(v), v.allowedEndpoints(),
					v.allRequestsFailed(), v.hasCapture(), row.getRawUrl(), row.getRedirectTo(),
					row.getBlockedUrlsJson() == null ? List.of() : row.getBlockedUrlsJson(), row.getCapturedAt());
		}

		/** 요청이 모두 실패했으면 그 이유도 표시. 진입 판정의 이유가 이미 있으면 뒤에 붙임 */
		private static String reason(ScreenListResponse.View v) {
			if (!v.allRequestsFailed()) {
				return v.unknownReason();
			}
			return v.unknownReason() == null ? ALL_FAILED : v.unknownReason() + ", " + ALL_FAILED;
		}
	}

	/** 이 화면이 부르는 API. elementKinds는 elementTexts와 같은 순서이고 종류를 모르면 null */
	public record Call(Long endpointId, boolean isCommon, List<TriggerKind> triggers, List<String> elementTexts,
			List<String> elementKinds) {
	}
}
