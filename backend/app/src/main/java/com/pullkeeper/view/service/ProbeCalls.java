package com.pullkeeper.view.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 탐침이 찾은 API 중 JSON 응답으로 확인된 것과 그 요청 고르기 (3.7.1) */
final class ProbeCalls {

	private static final Pattern PROOF = Pattern.compile("ALLOW|DENY_403|DENY_BODY|CLIENT_\\d+");

	private ProbeCalls() {
	}

	/** 역할별 칸에 주소가 따로 있으면 그 주소를 사용 */
	static String url(EngineResult.Probe probe, EngineResult.Cell cell) {
		return cell.url() == null ? probe.url() : cell.url();
	}

	/** 화면에서 찾은 API와 합쳐지도록 실제 주소로 키 생성. 탐침은 GET만 보냄 */
	static String key(String url) {
		return "GET " + PathTemplates.fromUrl(url);
	}

	/** 확인된 API의 키와 요청 목록. 존재를 확인해 준 응답이 앞에 오고, 저장하지 않는 계정의 요청은 제외 */
	static Map<String, List<EngineResult.Call>> confirmed(EngineResult result, RunRoles roles, Set<String> failedNames) {
		Map<String, List<EngineResult.Call>> calls = new LinkedHashMap<>();
		for (EngineResult.Call call : result.probeCalls()) {
			if (!failedNames.contains(call.role()) && roles.find(call.role()).isPresent()) {
				calls.computeIfAbsent(key(call.url()), k -> new ArrayList<>()).add(call);
			}
		}
		Set<EngineResult.Call> proofs = new HashSet<>();
		Map<String, List<EngineResult.Call>> confirmed = new LinkedHashMap<>();
		for (EngineResult.Probe probe : result.replay().probes()) {
			if (!Boolean.TRUE.equals(probe.exists())) {
				continue;
			}
			probe.roles().forEach((name, cell) -> {
				String key = key(url(probe, cell));
				List<EngineResult.Call> same = calls.getOrDefault(key, List.of());
				List<EngineResult.Call> found = same.stream().filter(call -> proves(name, cell, call)).toList();
				if (!found.isEmpty()) {
					proofs.addAll(found);
					confirmed.put(key, same);
				}
			});
		}
		confirmed.values().forEach(list -> list.sort(Comparator.comparing(call -> !proofs.contains(call))));
		return confirmed;
	}

	/** 401, 404, 405, 500번대는 근거가 아님 (C.6). differs가 거짓이면 없는 주소와 같은 응답 */
	private static boolean proves(String name, EngineResult.Cell cell, EngineResult.Call call) {
		return PROOF.matcher(String.valueOf(cell.result())).matches() && !Boolean.FALSE.equals(cell.differs())
				&& name.equals(call.role()) && call.status() != null && call.status().equals(cell.status()) && isJson(call);
	}

	private static boolean isJson(EngineResult.Call call) {
		return call.resHeaders().entrySet().stream().anyMatch(e -> e.getKey().equalsIgnoreCase("content-type")
				&& e.getValue().toLowerCase(Locale.ROOT).contains("json"));
	}
}
