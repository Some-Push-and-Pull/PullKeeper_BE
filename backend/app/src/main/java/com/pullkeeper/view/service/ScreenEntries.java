package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.ScreenAccess;
import com.pullkeeper.view.entity.ScreenRoleView;
import java.util.Comparator;
import java.util.List;

/** 엔진의 화면 진입 판정을 역할과 화면마다 한 줄로 변환 (3.7.4) */
final class ScreenEntries {

	/** 같은 역할의 계정이 여럿일 때 앞에 있는 판정을 선택. 하나라도 열렸으면 진입 */
	private static final List<ScreenAccess> PRIORITY = List.of(
			ScreenAccess.ENTERED, ScreenAccess.DENIED, ScreenAccess.LOGIN_REDIRECT, ScreenAccess.UNKNOWN);

	/** 판정이 같으면 추정이 아닌 것, 사진이 있는 것 순서 */
	private static final Comparator<EngineResult.Entry> ORDER = Comparator
			.comparingInt((EngineResult.Entry entry) -> PRIORITY.indexOf(access(entry)))
			.thenComparing(entry -> Boolean.TRUE.equals(entry.isEstimated()))
			.thenComparing(entry -> entry.capture() == null);

	private ScreenEntries() {
	}

	static EngineResult.Entry better(EngineResult.Entry a, EngineResult.Entry b) {
		return ORDER.compare(a, b) <= 0 ? a : b;
	}

	/** entry가 null이면 로그인에 실패했거나 엔진이 이 역할의 결과를 남기지 않은 것 */
	static ScreenRoleView toView(Long screenId, RunRoles.Role role, EngineResult.Entry entry, boolean loginFailed) {
		ScreenRoleView.ScreenRoleViewBuilder view = ScreenRoleView.builder().screenId(screenId).targetRoleId(role.id());
		if (entry == null) {
			return view.access(ScreenAccess.UNKNOWN).unknownReason(loginFailed ? "로그인 실패" : "이 역할로 열지 않음").build();
		}
		boolean unknown = access(entry) == ScreenAccess.UNKNOWN;
		return view.access(access(entry))
				.estimated(Boolean.TRUE.equals(entry.isEstimated()))
				.unknownReason(!unknown ? null : entry.reason() == null ? "엔진이 이유를 남기지 않음" : limit(entry.reason(), 200))
				.redirectTo(limit(entry.redirectTo(), 500))
				.rawUrl(limit(entry.url(), 1000))
				.blockedUrlsJson(entry.blockedUrls())
				.captureFileKey(entry.capture() == null ? null : checkInside(entry.capture()))
				.capturedAt(entry.capturedAt())
				.build();
	}

	private static ScreenAccess access(EngineResult.Entry entry) {
		return entry.access() == null ? ScreenAccess.UNKNOWN : entry.access();
	}

	/** 캡처 경로는 결과 폴더 안의 상대 경로만 저장. 나중에 파일을 내려줄 때 폴더 밖을 열지 못하게 함 */
	private static String checkInside(String file) {
		if (file.startsWith("/") || file.contains("\\") || file.contains(":") || List.of(file.split("/")).contains("..")) {
			throw new ResultSaveException("결과 폴더 밖의 캡처 경로");
		}
		return file;
	}

	private static String limit(String value, int length) {
		return value == null || value.length() <= length ? value : value.substring(0, length);
	}
}
