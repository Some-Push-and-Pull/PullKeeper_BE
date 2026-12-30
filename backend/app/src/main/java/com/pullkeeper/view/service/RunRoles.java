package com.pullkeeper.view.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 엔진의 역할 이름("역할 키#계정 번호")을 역할로 변환. 실행 중에 역할을 고쳐도 되도록 실행 당시 설정을 사용 */
final class RunRoles {

	/** level은 작을수록 높은 직급. 비로그인이 가장 낮음 */
	record Role(long id, int level) {
	}

	private final List<Role> all = new ArrayList<>();
	private final Map<String, Role> byAccount = new HashMap<>();
	private final Map<Role, String> names = new HashMap<>();
	private final Map<Long, String> aliases = new HashMap<>();
	private Role anonymous;

	RunRoles(Map<String, Object> configSnapshot) {
		for (Object item : (List<?>) configSnapshot.get("roles")) {
			Map<?, ?> role = (Map<?, ?>) item;
			boolean isAnonymous = Boolean.TRUE.equals(role.get("isAnonymous"));
			Role converted = new Role(number(role.get("roleId")),
					isAnonymous ? Integer.MAX_VALUE : (int) number(role.get("rankLevel")));
			all.add(converted);
			names.put(converted, (String) role.get("displayName"));
			if (isAnonymous) {
				anonymous = converted;
			}
			for (Object account : (List<?>) role.get("accounts")) {
				Map<?, ?> values = (Map<?, ?>) account;
				byAccount.put(String.valueOf(values.get("accountId")), converted);
				aliases.put(number(values.get("accountId")), (String) values.get("alias"));
			}
		}
	}

	List<Role> all() {
		return all;
	}

	/** 실행 당시의 역할 이름 */
	String displayName(Role role) {
		return names.get(role);
	}

	/** 실행 당시의 계정 별칭. 비로그인은 계정이 없어 null */
	String alias(Long accountId) {
		return aliases.get(accountId);
	}

	/** 실행 당시 등록한 계정 수 */
	int accountCount() {
		return aliases.size();
	}

	/** 엔진이 스스로 가입한 일회용 계정(disposable)과 실행 당시 없던 계정은 빈 값 */
	Optional<Role> find(String engineName) {
		if ("disposable".equals(engineName)) {
			return Optional.empty();
		}
		int mark = engineName.lastIndexOf('#');
		return Optional.ofNullable(mark < 0 ? anonymous : byAccount.get(engineName.substring(mark + 1)));
	}

	/** 보낸 계정 번호. 비로그인은 빈 값 */
	Long accountId(String engineName) {
		int mark = engineName.lastIndexOf('#');
		return mark < 0 ? null : Long.valueOf(engineName.substring(mark + 1));
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}
}
