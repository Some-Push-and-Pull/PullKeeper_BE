package com.pullkeeper.view.dto;

import com.pullkeeper.view.entity.Endpoint;
import java.util.List;

/** VIEW-013 응답. 앞 실행이 없으면 baseRunId가 null, 대상 URL이 바뀌었으면 isTargetChanged가 true이고 목록은 모두 빈 배열 */
public record RunDiffResponse(Long baseRunId, boolean isTargetChanged, boolean isModeChanged, List<String> addedScreens,
		List<String> removedScreens, List<ChangedEndpoint> addedEndpoints, List<ChangedEndpoint> removedEndpoints) {

	/** 세 값이 모두 같으면 같은 API. 대소문자 구분 */
	public record ChangedEndpoint(String method, String host, String pathTemplate) {

		public static ChangedEndpoint of(Endpoint endpoint) {
			return new ChangedEndpoint(endpoint.getMethod(), endpoint.getHost(), endpoint.getPathTemplate());
		}
	}

	/** 비교하지 않은 응답 */
	public static RunDiffResponse notCompared(Long baseRunId, boolean isTargetChanged, boolean isModeChanged) {
		return new RunDiffResponse(baseRunId, isTargetChanged, isModeChanged, List.of(), List.of(), List.of(), List.of());
	}
}
