package com.pullkeeper.view.service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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

	/** 요청 주소를 경로 틀로 변환. 엔진의 Util.templatePath와 같은 규칙이어야 API를 찾을 수 있음 */
	static String fromUrl(String url) {
		String path = url.replaceFirst("[?#].*$", "").replaceFirst("^[a-zA-Z]+://[^/]*", "");
		return path.isEmpty() ? "/" : Arrays.stream(path.split("/", -1)).map(PathTemplates::toVariable)
				.collect(Collectors.joining("/"));
	}

	private static String toVariable(String segment) {
		if (segment.matches("[0-9]+")) {
			return "{id}";
		}
		if (segment.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
			return "{uuid}";
		}
		if (segment.matches("(?i)[0-9a-f]{16,}")) {
			return "{hash}";
		}
		if (segment.matches("\\d{4}-\\d{2}-\\d{2}.*")) {
			return "{date}";
		}
		boolean token = segment.length() >= 20 && segment.matches(".*[0-9].*") && segment.matches(".*[A-Za-z].*")
				&& !segment.contains(".");
		return token ? "{token}" : segment;
	}

	/** 번호처럼 생긴 조각인지. 예: 3, UUID, 날짜, 긴 토큰 */
	static boolean isId(String segment) {
		return !toVariable(segment).equals(segment);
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
	static String endpointSortKey(String template, List<String> prefix, String method) {
		int order = METHOD_ORDER.indexOf(method);
		return sortKey(withoutPrefix(template, prefix)) + "#" + (order < 0 ? METHOD_ORDER.size() + 1 : order + 1);
	}

	/** 공통 앞부분 다음 조각. 예: /api/documents/{id}는 /documents */
	static String folderPath(String template, List<String> prefix) {
		List<String> rest = withoutPrefix(template, prefix);
		return rest.isEmpty() ? "/" : "/" + rest.get(0);
	}

	/**
	 * API의 90% 이상에 있는 앞부분. 예: [api]
	 * 막은 화면 주소가 API로 하나만 섞여도 모두 한 폴더로 묶이지 않도록 전부가 아니라 비율로 판단
	 */
	static List<String> commonPrefix(List<String> templates) {
		List<List<String>> all = templates.stream().map(PathTemplates::segments).toList();
		List<String> prefix = List.of();
		while (true) {
			int length = prefix.size();
			Map<List<String>, Long> next = all.stream()
					.filter(s -> s.size() > length + 1 && !isVariable(s.get(length)))
					.collect(Collectors.groupingBy(s -> s.subList(0, length + 1), Collectors.counting()));
			var most = next.entrySet().stream().max(Map.Entry.comparingByValue());
			if (most.isEmpty() || most.get().getValue() < all.size() * 0.9) {
				return prefix;
			}
			prefix = most.get().getKey();
		}
	}

	private static List<String> withoutPrefix(String template, List<String> prefix) {
		List<String> segments = segments(template);
		boolean has = segments.size() > prefix.size() && segments.subList(0, prefix.size()).equals(prefix);
		return has ? segments.subList(prefix.size(), segments.size()) : segments;
	}
}
