package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.ScreenAccess;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 엔진 결과 파일에서 저장에 쓰는 칸만 옮긴 모양 (C.6). 엔진은 값이 null이면 칸을 빼므로 빈 묶음으로 채움.
 * entries는 screen-access.json의 화면 진입 판정, probeCalls는 04-probe-exchanges.json의 탐침 요청
 */
record EngineResult(List<Api> apis, List<Crawl> crawls, List<Entry> entries, Replay replay, List<Call> calls,
		List<Call> probeCalls) {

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

	/** 03-crawls.json 한 줄. ok가 거짓이면 로그인 실패 */
	record Crawl(String role, Boolean ok) {
	}

	/** screen-access.json 한 줄. 계정 하나와 화면 하나의 진입 판정. 열어 본 계정 모두에서 404인 화면은 엔진이 뺌 */
	record Entry(String role, String template, String url, ScreenAccess access, Boolean isEstimated, String reason,
			String redirectTo, List<String> blockedUrls, String capture, LocalDateTime capturedAt) {
		Entry {
			blockedUrls = orEmpty(blockedUrls);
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

	/**
	 * 계정 하나의 결과. differs는 탐침에만 있고 없는 주소의 응답과 다른지를 뜻함.
	 * url은 탐침이면 이 계정만 다른 주소로 확인했을 때, 다시 부른 결과면 요청을 보냈을 때 있음. reqHeaders부터는 다시 부른 결과에만 있음
	 */
	record Cell(String result, Integer status, String url, Boolean differs, Map<String, String> reqHeaders, String postData,
			Map<String, String> resHeaders, String resBody, Long ts, Integer timeMs, Integer resSizeBytes,
			Boolean resTruncated) {

		/** 보내고 응답까지 받았는지. 응답이 없는 요청은 03-exchanges.json처럼 저장하지 않음 (3.5.1) */
		boolean answered() {
			return url != null && ts != null && status != null && status > 0;
		}

		/** 요청 기록과 같은 모양으로 변환. 화면이 부른 것이 아니라 화면과 동작은 빈 값 */
		Call toCall(String role, String method) {
			return new Call(role, null, null, method, url, reqHeaders, postData, status, resHeaders, resBody, null, ts, timeMs,
					resSizeBytes, resTruncated);
		}
	}

	private static <T> List<T> orEmpty(List<T> list) {
		return list == null ? List.of() : list;
	}

	private static <V> Map<String, V> orEmpty(Map<String, V> map) {
		return map == null ? Map.of() : map;
	}
}
