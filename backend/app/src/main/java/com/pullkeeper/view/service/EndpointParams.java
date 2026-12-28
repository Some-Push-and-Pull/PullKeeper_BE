package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.ParamLocation;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/** API 하나의 파라미터를 이름별로 합침. 형식과 예시 값은 실제로 보낸 요청에서 결정 (3.6.4) */
final class EndpointParams {

	private static final Pattern NUMBER = Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?");
	private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}(?:[T ].*)?");
	private static final int NAME_LENGTH = 200;
	private static final int EXAMPLE_LENGTH = 1000;

	record Key(ParamLocation location, String name) {
	}

	record Param(String type, String example) {
	}

	private final Map<Key, Param> params = new LinkedHashMap<>();

	Map<Key, Param> all() {
		return params;
	}

	void addNames(ParamLocation location, List<String> names) {
		names.forEach(name -> put(location, name, null));
	}

	void addUrl(String template, String url) {
		String[] parts = url.replaceFirst("#.*$", "").replaceFirst("^[a-zA-Z]+://[^/?]*", "").split("\\?", 2);
		List<String> names = PathTemplates.segments(template);
		List<String> values = PathTemplates.segments(parts[0]);
		for (int i = 0; i < names.size(); i++) {
			if (PathTemplates.isVariable(names.get(i))) {
				put(ParamLocation.PATH, PathTemplates.variableName(names.get(i)),
						names.size() == values.size() ? decode(values.get(i)) : null);
			}
		}
		if (parts.length > 1) {
			addForm(ParamLocation.QUERY, parts[1]);
		}
	}

	/** JSON과 폼 본문만 읽음. 파일 전송과 잘린 본문은 엔진이 준 이름만 저장 */
	void addBody(String body, JsonMapper json) {
		String text = body == null ? "" : body.strip();
		if (text.startsWith("{")) {
			try {
				((Map<?, ?>) json.readValue(text, Map.class))
						.forEach((name, value) -> put(ParamLocation.BODY, String.valueOf(name), value));
			} catch (Exception e) {
				// 20,000자에서 잘린 본문은 JSON으로 읽을 수 없음
			}
		} else if (text.matches("[^\\s=&<\\[{-][^\\s=&]*=.*")) {
			addForm(ParamLocation.BODY, text);
		}
	}

	private void addForm(ParamLocation location, String text) {
		for (String pair : text.split("&")) {
			String[] parts = pair.split("=", 2);
			put(location, decode(parts[0]), parts.length > 1 ? decode(parts[1]) : "");
		}
	}

	// 예시 값은 처음 본 값을 유지. 형식이 요청마다 다르면 string으로 저장
	private void put(ParamLocation location, String name, Object value) {
		if (name.isEmpty() || name.length() > NAME_LENGTH) {
			return;
		}
		params.merge(new Key(location, name), new Param(typeOf(value), example(value)), (old, now) -> new Param(
				old.type() == null || old.type().equals(now.type()) ? now.type() : now.type() == null ? old.type() : "string",
				old.example() == null ? now.example() : old.example()));
	}

	private static String example(Object value) {
		if (value == null || value instanceof Map || value instanceof Collection) {
			return null;
		}
		String text = value.toString();
		return text.length() > EXAMPLE_LENGTH ? text.substring(0, EXAMPLE_LENGTH) : text;
	}

	private static String typeOf(Object value) {
		if (value == null || value.toString().isEmpty()) {
			return null;
		}
		if (value instanceof Collection) {
			return "array";
		}
		if (value instanceof Map) {
			return "object";
		}
		String text = value.toString();
		if (NUMBER.matcher(text).matches() || value instanceof Number) {
			return "number";
		}
		if (text.equals("true") || text.equals("false")) {
			return "boolean";
		}
		return DATE.matcher(text).matches() ? "date" : "string";
	}

	private static String decode(String value) {
		try {
			return URLDecoder.decode(value, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return value;
		}
	}
}
