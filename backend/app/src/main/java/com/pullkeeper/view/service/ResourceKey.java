package com.pullkeeper.view.service;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 요청 주소가 가리키는 데이터의 종류와 번호 (3.6.6, 4.4.5).
 * 엔진의 Guard.Owned.chain, Owners.add와 같은 규칙이어야 resource_owners에서 찾을 수 있음
 *
 * @param key 바로 위 데이터까지 적은 번호. /orders/1024/items/1은 order/1024/1, 위가 없으면 3
 */
record ResourceKey(String type, String key) {

	/** 번호 앞에 있어도 데이터 종류가 아닌 동작 이름. 예: /documents/update/3 */
	private static final Pattern ACTION = Pattern.compile("(?i)create|new|add|register|save|write|insert|upload|update|edit"
			+ "|delete|remove|destroy|purge|erase|bulk|batch|import");

	/** 주소의 마지막 번호. 번호가 없으면 빈 값 */
	static Optional<ResourceKey> last(String url) {
		List<String> path = Arrays.stream(url.replaceFirst("[?#].*$", "").replaceFirst("^[a-zA-Z]+://[^/]*", "").split("/"))
				.filter(segment -> !segment.isEmpty()).map(ResourceKey::decode).toList();
		ResourceKey last = null;
		for (int i = 1; i < path.size(); i++) {
			if (PathTemplates.isId(path.get(i))) {
				String key = path.get(i);
				last = new ResourceKey(typeBefore(path, i), last == null ? key : last.type + "/" + last.number() + "/" + key);
			}
		}
		return Optional.ofNullable(last);
	}

	private static String typeBefore(List<String> path, int index) {
		int i = index - 1;
		while (i > 0 && (ACTION.matcher(path.get(i)).matches() || PathTemplates.isId(path.get(i)))) {
			i--;
		}
		// 소문자로 바꾸고 복수형 제거. 예: Categories는 category
		return path.get(i).toLowerCase(Locale.ROOT).replaceFirst("ies$", "y").replaceFirst("s$", "")
				.replaceAll("[^a-z0-9가-힣]", "");
	}

	String number() {
		return key.substring(key.lastIndexOf('/') + 1);
	}

	/** 종류와 마지막 번호가 같고 한쪽에만 위 번호가 있는지. 예: comment의 post/1/9와 9 */
	boolean isSameExceptParent(ResourceKey other) {
		return type.equals(other.type) && number().equals(other.number()) && key.contains("/") != other.key.contains("/");
	}

	private static String decode(String segment) {
		try {
			return URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return segment;
		}
	}
}
