package com.pullkeeper.view.service;

import com.pullkeeper.crawl.entity.SiteType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 01-fingerprint.json에서 저장에 쓰는 칸 (3.1.2, C.6). 엔진은 값이 null이면 칸을 뺌 */
record Fingerprint(String type, String server, String poweredBy, Map<String, Boolean> markers, List<Tech> techStack,
		List<VersionLeak> versionLeaks) {

	/** 찾은 기술 하나. kind는 frontend, backend, webServer, buildTool */
	record Tech(String kind, String name, List<String> evidence) {
	}

	/** 버전 번호가 보이는 헤더 */
	record VersionLeak(String header, String value, String where) {
	}

	/** 엔진이 SSR과 HYBRID를 구분하지 못해 SPA가 아니면 모두 UNDETERMINED */
	SiteType siteType() {
		return type != null && type.startsWith("SPA") ? SiteType.SPA : SiteType.UNDETERMINED;
	}

	/** crawl_runs.tech_stack_json 모양. 결과 파일에 없는 칸은 제외 */
	Map<String, Object> toTechStackJson() {
		Map<String, Object> stack = new LinkedHashMap<>();
		stack.put("server", server);
		stack.put("poweredBy", poweredBy);
		stack.put("markers", markers);
		stack.put("techStack", techStack);
		stack.put("versionLeaks", versionLeaks);
		stack.values().removeIf(value -> value == null);
		return stack;
	}
}
