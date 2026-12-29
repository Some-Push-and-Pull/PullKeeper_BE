package com.pullkeeper.view.service;

import java.util.List;
import java.util.Map;

/**
 * 엔진 결과 파일에서 저장에 쓰는 칸만 옮긴 모양 (C.6). 엔진은 값이 null이면 칸을 빼므로 빈 묶음으로 채움.
 * probeCalls는 04-probe-exchanges.json의 탐침 요청
 */
record EngineResult(List<Api> apis, List<Crawl> crawls, Replay replay, List<Call> calls, List<Call> probeCalls) {

	/** inventory.json 한 줄. key는 "GET /api/documents/{id}" 모양 */
	record Api(String key, String method, String origin, String template, List<String> query, List<String> body,
			List<String> headers, Boolean probed, Map<String, ByRole> byRole, List<Call> samples) {
		Api {
			query = orEmpty(query);
			body = orEmpty(body);
			headers = orEmpty(headers);
			byRole = orEmpty(byRole);
			samples = orEmpty(samples);
		}
	}

	/** statuses는 상태 코드별 횟수. 막은 요청은 "0" */
	record ByRole(Map<String, Integer> statuses) {
		ByRole {
			statuses = orEmpty(statuses);
		}
	}

	/**
	 * 요청 하나. 03-exchanges.json의 한 줄이고 inventory.json의 samples도 같은 모양.
	 * samples에는 ts가 없고 토큰이 잘려 있음. timeMs, resSizeBytes, resTruncated는 엔진이 T93에서 추가
	 */
	record Call(String role, String page, String action, String method, String url, Map<String, String> reqHeaders,
			String postData, Integer status, Map<String, String> resHeaders, String resBody, String blockReason, Long ts,
			Integer timeMs, Integer resSizeBytes, Boolean resTruncated) {
		Call {
			reqHeaders = orEmpty(reqHeaders);
			resHeaders = orEmpty(resHeaders);
		}
	}

	/** 03-crawls.json 한 줄. pagesVisited는 열어 보려고 한 화면, screens는 실제로 도착해 찍은 화면 */
	record Crawl(String role, Boolean ok, List<String> pagesVisited, Map<String, String> screens) {
		Crawl {
			pagesVisited = orEmpty(pagesVisited);
			screens = orEmpty(screens);
		}
	}

	/** 04-replay.json */
	record Replay(List<Row> results, List<Probe> probes) {
		Replay {
			results = orEmpty(results);
			probes = orEmpty(probes);
		}
	}

	record Row(String key, String sampleUrl, Map<String, Cell> roles) {
		Row {
			roles = orEmpty(roles);
		}
	}

	record Probe(String template, String url, Boolean exists, Map<String, Cell> roles) {
		Probe {
			roles = orEmpty(roles);
		}
	}

	/** url과 differs는 탐침에만 있음. url은 이 역할만 다른 주소로 확인했을 때, differs는 없는 주소의 응답과 다른지 */
	record Cell(String result, Integer status, String url, Boolean differs) {
	}

	private static <T> List<T> orEmpty(List<T> list) {
		return list == null ? List.of() : list;
	}

	private static <V> Map<String, V> orEmpty(Map<String, V> map) {
		return map == null ? Map.of() : map;
	}
}
