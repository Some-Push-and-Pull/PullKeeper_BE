package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.AccessResult;
import com.pullkeeper.view.entity.UnknownReason;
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

	static Access convert(String engineResult) {
		return switch (engineResult) {
			case "ALLOW" -> new Access(AccessResult.ALLOWED, null);
			case "DENY_401", "DENY_REDIRECT" -> new Access(AccessResult.UNAUTHORIZED, null);
			case "DENY_403", "DENY_BODY" -> new Access(AccessResult.FORBIDDEN, null);
			case "NOT_FOUND" -> unknown(UnknownReason.NOT_FOUND);
			case "METHOD_NA", "REDIRECT" -> unknown(UnknownReason.BAD_VALUE);
			case "ERROR_5XX", "ERROR" -> unknown(UnknownReason.SERVER_ERROR);
			case "SKIPPED_UNSAFE", "SKIPPED_HELD" -> unknown(UnknownReason.NOT_SENT);
			default -> {
				if (engineResult.startsWith("CLIENT_")) {
					yield unknown(UnknownReason.BAD_VALUE);
				}
				throw new IllegalStateException("모르는 권한 결과: " + engineResult);
			}
		};
	}

	/** 로그인 실패, 크롤 때의 성공, 다시 부른 결과 순서로 판정. 결과가 없으면 NOT_SENT */
	static Access judge(boolean loginFailed, boolean succeededInCrawl, List<Access> replayed) {
		if (loginFailed) {
			return unknown(UnknownReason.LOGIN_FAILED);
		}
		if (succeededInCrawl) {
			return new Access(AccessResult.ALLOWED, null);
		}
		return PRIORITY.stream()
				.flatMap(result -> replayed.stream().filter(access -> access.result() == result))
				.findFirst().orElse(unknown(UnknownReason.NOT_SENT));
	}

	/** 화면에서 부른 적 없는 역할이 더 높은 역할의 API를 쓸 수 있으면 의심 */
	static boolean isSuspect(RunRoles.Role role, Access access, Collection<RunRoles.Role> callers) {
		return access.result() == AccessResult.ALLOWED && !callers.contains(role)
				&& callers.stream().anyMatch(caller -> caller.level() < role.level());
	}

	private static Access unknown(UnknownReason reason) {
		return new Access(AccessResult.UNKNOWN, reason);
	}
}
