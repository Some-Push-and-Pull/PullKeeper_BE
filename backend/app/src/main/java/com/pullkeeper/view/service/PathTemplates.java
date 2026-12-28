package com.pullkeeper.view.service;

import java.util.Arrays;
import java.util.List;

/** 경로 틀에서 화면과 API 목록에 필요한 값 계산 (4.1.2, 4.4.1). 경로 틀 자체는 엔진이 만듦 */
final class PathTemplates {

	private static final List<String> METHOD_ORDER = List.of("GET", "POST", "PUT", "PATCH", "DELETE");

	private PathTemplates() {
	}

	/** 화면 주소의 물음표 뒤 제거. 해시 주소(/#/login)는 유지 */
	static String screen(String page) {
		String path = page.replaceFirst("\\?[^#]*", "");
		return path.isEmpty() ? "/" : path;
	}

	static List<String> segments(String path) {
		return Arrays.stream(path.split("/")).filter(s -> !s.isEmpty()).toList();
	}

	static boolean isVariable(String segment) {
		return segment.startsWith("{") && segment.endsWith("}");
	}

	static String variableName(String segment) {
		return segment.substring(1, segment.length() - 1);
	}

	/** 변수 앞에 ~를 붙여 고정 조각보다 뒤로 정렬. 예: documents/~id */
	static String sortKey(List<String> segments) {
		return String.join("/", segments.stream().map(s -> isVariable(s) ? "~" + variableName(s) : s).toList());
	}

	/** 예: documents/~id#1. 숫자는 GET, POST, PUT, PATCH, DELETE 순서 */
	static String endpointSortKey(String template, int prefixLength, String method) {
		List<String> segments = segments(template);
		int order = METHOD_ORDER.indexOf(method);
		return sortKey(segments.subList(prefixLength, segments.size())) + "#"
				+ (order < 0 ? METHOD_ORDER.size() + 1 : order + 1);
	}

	/** 공통 앞부분 다음 조각. 예: /api/documents/{id}는 /documents */
	static String folderPath(String template, int prefixLength) {
		List<String> segments = segments(template);
		return segments.size() > prefixLength ? "/" + segments.get(prefixLength) : "/";
	}

	/** 모든 API에 똑같이 있는 앞부분의 조각 수. 폴더 이름이 되도록 한 조각은 남김 */
	static int commonPrefixLength(List<String> templates) {
		List<List<String>> all = templates.stream().map(PathTemplates::segments).toList();
		int limit = all.stream().mapToInt(List::size).min().orElse(0) - 1;
		int length = 0;
		while (length < limit && hasSameSegment(all, length)) {
			length++;
		}
		return length;
	}

	private static boolean hasSameSegment(List<List<String>> all, int index) {
		String first = all.get(0).get(index);
		return !isVariable(first) && all.stream().allMatch(s -> s.get(index).equals(first));
	}
}
