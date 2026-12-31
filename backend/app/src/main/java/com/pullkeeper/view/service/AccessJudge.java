package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.UnknownReason;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** 엔진의 권한 결과를 역할별 판정으로 변환 (3.7.3, C.6의 표) */
final class AccessJudge {

	record Access(AccessResult result, UnknownReason reason) {
	}

	/** 같은 역할의 계정이 둘일 때 앞에 있는 판정을 선택 */
	private static final List<AccessResult> PRIORITY = List.of(
			AccessResult.ALLOWED, AccessResult.FORBIDDEN, AccessResult.UNAUTHORIZED, AccessResult.UNKNOWN);

	private AccessJudge() {
	}

	/** api는 변환하지 못했을 때 어떤 API인지 알리는 용도 (3.6.1) */
	static Access convert(String api, String engineResult) {
		return switch (String.valueOf(engineResult)) {
			case "ALLOW" -> new Access(AccessResult.ALLOWED, null);
			case "DENY_401", "DENY_REDIRECT" -> new Access(AccessResult.UNAUTHORIZED, null);
			case "DENY_403", "DENY_BODY" -> new Access(AccessResult.FORBIDDEN, null);
			case "NOT_FOUND" -> unknown(UnknownReason.NOT_FOUND);
			case "METHOD_NA", "REDIRECT" -> unknown(UnknownReason.BAD_VALUE);
			case "ERROR_5XX", "ERROR" -> unknown(UnknownReason.SERVER_ERROR);
			case "SKIPPED_UNSAFE", "SKIPPED_HELD" -> unknown(UnknownReason.NOT_SENT);
			default -> {
				if (engineResult != null && engineResult.startsWith("CLIENT_")) {
					yield unknown(UnknownReason.BAD_VALUE);
				}
				throw new ResultSaveException("모르는 권한 결과: " + engineResult + " (" + api + ")");
			}
		};
	}

	/** 로그인 실패, 크롤 때의 성공, 나머지 결과 순서로 판정. 200번대로 온 거부는 성공이 하나도 없을 때만 금지 (3.7.3) */
	static Access judge(boolean loginFailed, boolean succeededInCrawl, boolean deniedInCrawl, List<Access> replayed) {
		if (loginFailed) {
			return unknown(UnknownReason.LOGIN_FAILED);
		}
		if (succeededInCrawl) {
			return new Access(AccessResult.ALLOWED, null);
		}
		List<Access> results = new ArrayList<>(replayed);
		if (deniedInCrawl) {
			results.add(new Access(AccessResult.FORBIDDEN, null));
		}
		return PRIORITY.stream()
				.flatMap(result -> results.stream().filter(access -> access.result() == result))
				.findFirst().orElse(unknown(UnknownReason.NOT_SENT));
	}

	/** 더 높은 역할의 화면에만 나온 API를 쓸 수 있으면 의심. 부른 역할이 없으면 의심하지 않음 */
	static boolean isSuspect(RunRoles.Role role, Access access, Collection<RunRoles.Role> callers) {
		return access.result() == AccessResult.ALLOWED && !callers.isEmpty()
				&& callers.stream().allMatch(caller -> caller.level() < role.level());
	}

	private static Access unknown(UnknownReason reason) {
		return new Access(AccessResult.UNKNOWN, reason);
	}
}
