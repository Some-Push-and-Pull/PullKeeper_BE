package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ScreenEndpoint;
import com.pullkeeper.view.entity.TriggerKind;
import com.pullkeeper.view.repository.EndpointRepository;
import com.pullkeeper.view.repository.ExchangeRepository;
import com.pullkeeper.view.repository.ScreenEndpointRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** API마다 역할별 요청과 응답, 화면이 부른 API 저장 (3.5.1, 3.6.1). CrawlResultSaver의 트랜잭션 안에서 실행 */
@Slf4j
@Component
@RequiredArgsConstructor
class ExchangeSaver {

	/** 본문 파일을 두는 폴더. DB에는 결과 폴더 기준의 상대 경로만 저장 */
	private static final String BODY_DIR = "bodies";
	/** 엔진이 20,000자에서 자르고 뒤에 붙이는 표시. 예: …(+38228). 자른 뒤 비밀번호를 가려 본문은 더 짧을 수 있음 */
	private static final Pattern CUT_MARK = Pattern.compile("…\\(\\+\\d+\\)\\z");
	static final Pattern TEXT_TYPE = Pattern.compile("json|xml|text/|javascript|x-www-form-urlencoded");

	private static final int NO_RESPONSE = 0;
	private static final int COMMON_MIN_SCREENS = 5;
	/** 탐침 요청도 엔진의 견본처럼 API와 계정마다 2개까지 저장 */
	private static final int PROBES_PER_ACCOUNT = 2;

	private final ExchangeRepository exchanges;
	private final ScreenEndpointRepository screenEndpoints;
	private final EndpointRepository endpoints;

	/** 견본과 전체 기록에서 같은 요청을 찾는 기준 */
	private record CallKey(String role, String page, String action, String method, String url, Integer status) {

		CallKey(EngineResult.Call call) {
			this(call.role(), call.page(), call.action(), call.method(), call.url(), call.status());
		}
	}

	private record Link(Long screenId, Long endpointId, Long roleId, TriggerKind trigger) {
	}

	/** 같은 줄로 합친 요청의 대표값. 코드와 연결한 요청은 항상 같은 요청의 것이고, 그 요청을 저장하지 않았으면 연결은 null */
	private record Called(Integer statusCode, Long exchangeId) {

		Called merge(Called other) {
			int difference = priority(other.statusCode) - priority(statusCode);
			// 순서가 같으면 요청과 응답을 저장해 둔 쪽을 선택
			return difference > 0 || difference == 0 && exchangeId == null && other.exchangeId != null ? other : this;
		}

		/** 성공, 401과 403, 나머지 실패, 응답 없음, 보내지 않음 순서 */
		private static int priority(Integer status) {
			if (status == null) {
				return 0;
			}
			if (status == NO_RESPONSE) {
				return 1;
			}
			return status < 400 ? 4 : status == 401 || status == 403 ? 3 : 2;
		}
	}

	/**
	 * screenIds는 경로 틀, endpointIds는 "GET /api/documents/{id}" 모양의 키로 찾는 번호.
	 * 저장한 요청을 돌려줘 역할별 권한의 근거로 이음
	 */
	List<Exchange> save(Path dir, EngineResult result, RunRoles roles, Set<String> failedNames, Map<String, Long> screenIds,
			Map<String, Long> endpointIds) {
		List<EngineResult.Call> picked = new ArrayList<>();
		List<Exchange> rows = new ArrayList<>();
		addCrawled(dir, result, roles, failedNames, endpointIds, picked, rows);
		addProbes(dir, result, roles, failedNames, endpointIds, rows);
		addReplays(dir, result, roles, failedNames, endpointIds, rows);
		List<Exchange> saved = exchanges.saveAll(rows);
		Map<EngineResult.Call, Long> savedIds = new IdentityHashMap<>();
		// 뒤에 붙은 탐침과 다시 부른 요청은 화면이 부른 것이 아니라 화면과 잇지 않음
		for (int i = 0; i < picked.size(); i++) {
			savedIds.put(picked.get(i), saved.get(i).getId());
		}
		saveScreenEndpoints(result, roles, failedNames, screenIds, endpointIds, savedIds);
		return saved;
	}

	/** 견본의 헤더는 엔진이 토큰을 잘라 두므로, 전체 기록에서 같은 요청을 찾아 저장 */
	private static void addCrawled(Path dir, EngineResult result, RunRoles roles, Set<String> failedNames,
			Map<String, Long> endpointIds, List<EngineResult.Call> picked, List<Exchange> rows) {
		Map<CallKey, Deque<EngineResult.Call>> recorded = new HashMap<>();
		result.calls().forEach(call -> recorded.computeIfAbsent(new CallKey(call), k -> new ArrayDeque<>()).add(call));
		for (EngineResult.Api api : result.apis()) {
			// 탐침의 요청과 응답은 다른 파일에 있어 addProbes에서 저장
			if (Boolean.TRUE.equals(api.probed())) {
				continue;
			}
			for (EngineResult.Call sample : api.samples()) {
				RunRoles.Role role = roles.find(sample.role()).orElse(null);
				if (role == null || failedNames.contains(sample.role())) {
					continue;
				}
				Deque<EngineResult.Call> same = recorded.get(new CallKey(sample));
				if (same == null || same.isEmpty()) {
					throw new ResultSaveException("요청 기록에 없는 견본: " + api.key());
				}
				EngineResult.Call call = same.poll();
				picked.add(call);
				rows.add(toExchange(dir, rows.size() + 1, call, ExchangeKind.CRAWLED, endpointIds.get(api.key()), role.id(),
						roles.accountId(sample.role())));
			}
		}
	}

	private static void addProbes(Path dir, EngineResult result, RunRoles roles, Set<String> failedNames,
			Map<String, Long> endpointIds, List<Exchange> rows) {
		ProbeCalls.confirmed(result, roles, failedNames).forEach((key, calls) -> {
			Map<String, Integer> counts = new HashMap<>();
			for (EngineResult.Call call : calls) {
				if (counts.merge(call.role(), 1, Integer::sum) <= PROBES_PER_ACCOUNT) {
					roles.find(call.role()).ifPresent(role -> rows.add(toExchange(dir, rows.size() + 1, call, ExchangeKind.PROBE,
							endpointIds.get(key), role.id(), roles.accountId(call.role()))));
				}
			}
		});
	}

	/** 역할을 바꿔 다시 부른 요청과 응답 (3.7.2). 보내지 않은 칸, 목록에 없는 API, 로그인에 실패한 계정은 제외 */
	private static void addReplays(Path dir, EngineResult result, RunRoles roles, Set<String> failedNames,
			Map<String, Long> endpointIds, List<Exchange> rows) {
		for (EngineResult.Row row : result.replay().results()) {
			Long endpointId = endpointIds.get(row.key());
			if (endpointId == null) {
				continue;
			}
			row.roles().forEach((name, cell) -> {
				if (cell.answered() && !failedNames.contains(name)) {
					roles.find(name).ifPresent(role -> rows.add(toExchange(dir, rows.size() + 1,
							cell.toCall(name, row.key().split(" ", 2)[0]), ExchangeKind.CROSS_REPLAY, endpointId, role.id(),
							roles.accountId(name))));
				}
			});
		}
	}

	private static Exchange toExchange(Path dir, int number, EngineResult.Call call, ExchangeKind kind, Long endpointId, Long roleId,
			Long accountId) {
		boolean sent = call.status() != null && call.status() > 0;
		String contentType = header(call.resHeaders(), "content-type");
		boolean text = contentType == null || TEXT_TYPE.matcher(contentType.toLowerCase(Locale.ROOT)).find();
		return Exchange.builder()
				.endpointId(endpointId)
				.targetRoleId(roleId)
				.targetAccountId(accountId)
				.kind(kind)
				.pageUrl(limit(call.page(), 1000))
				.url(limit(call.url(), 2000))
				.reqHeadersJson(call.reqHeaders())
				.reqBodyType(bodyType(call))
				// 요청에는 잘림 칸이 없어 엔진의 표시를 본문에 남김
				.reqBodyFileKey(writeBody(dir, number + "-req.txt", call.postData()))
				.blockReason(call.blockReason() == null ? null : BlockReason.valueOf(call.blockReason()))
				.statusCode(sent ? call.status() : null)
				.resHeadersJson(sent ? call.resHeaders() : null)
				.resContentType(limit(contentType, 100))
				.resSizeBytes(call.resSizeBytes())
				.resTruncated(Boolean.TRUE.equals(call.resTruncated()) || isCut(call.resBody()))
				// 바이너리는 글자로 읽으면서 깨진 값이라 저장하지 않음
				.resBodyFileKey(text ? writeBody(dir, number + "-res.txt", withoutMark(call.resBody())) : null)
				.timeMs(call.timeMs())
				.recordedAt(recordedAt(call))
				.build();
	}

	/** 권한 판정에서 같은 요청을 찾을 때도 쓰는 시각 */
	static LocalDateTime recordedAt(EngineResult.Call call) {
		return LocalDateTime.ofInstant(Instant.ofEpochMilli(call.ts()), ZoneId.systemDefault());
	}

	private void saveScreenEndpoints(EngineResult result, RunRoles roles, Set<String> failedNames, Map<String, Long> screenIds,
			Map<String, Long> endpointIds, Map<EngineResult.Call, Long> savedIds) {
		Map<Link, Called> links = new LinkedHashMap<>();
		int noScreen = 0;
		int noEndpoint = 0;
		for (EngineResult.Call call : result.calls()) {
			RunRoles.Role role = roles.find(call.role()).orElse(null);
			if (role == null || failedNames.contains(call.role())) {
				continue;
			}
			// 엔진이 가짜 화면의 API로 보고 목록에서 뺀 요청은 API가 없음
			Long endpointId = endpointIds.get(call.method().toUpperCase(Locale.ROOT) + " " + PathTemplates.fromUrl(call.url()));
			Long screenId = call.page() == null ? null : screenIds.get(PathTemplates.screen(call.page()));
			if (endpointId == null) {
				noEndpoint++;
			} else if (screenId == null) {
				noScreen++;
			} else {
				Link link = new Link(screenId, endpointId, role.id(), trigger(call.action()));
				links.merge(link, new Called(statusCode(call), savedIds.get(call)), Called::merge);
			}
		}
		screenEndpoints.saveAll(links.entrySet().stream().map(e -> ScreenEndpoint.builder()
				.screenId(e.getKey().screenId())
				.endpointId(e.getKey().endpointId())
				.targetRoleId(e.getKey().roleId())
				.triggerKind(e.getKey().trigger())
				.statusCode(e.getValue().statusCode())
				.exchangeId(e.getValue().exchangeId())
				.build()).toList());
		Set<Long> common = commonEndpoints(links.keySet());
		if (!common.isEmpty()) {
			endpoints.markCommon(common);
		}
		log.info("요청 저장 견본={} 화면과 API 연결={} 공통 요청={} 화면을 못 찾은 요청={} API를 못 찾은 요청={}", savedIds.size(), links.size(),
				common.size(), noScreen, noEndpoint);
	}

	/** 막은 요청은 null. 보냈는데 응답이 없으면 0 */
	private static Integer statusCode(EngineResult.Call call) {
		if (call.status() != null && call.status() > 0) {
			return call.status();
		}
		return call.blockReason() == null ? NO_RESPONSE : null;
	}

	/** API를 부른 화면의 절반 이상, 최소 5개 화면에서 부르는 API. 엔진 리포트(Report.java)와 같은 기준 */
	private static Set<Long> commonEndpoints(Set<Link> links) {
		long screens = links.stream().map(Link::screenId).distinct().count();
		Map<Long, Set<Long>> screensByEndpoint = links.stream().collect(Collectors.groupingBy(Link::endpointId,
				Collectors.mapping(Link::screenId, Collectors.toSet())));
		return screensByEndpoint.entrySet().stream()
				.filter(e -> e.getValue().size() >= COMMON_MIN_SCREENS && e.getValue().size() * 2 >= screens)
				.map(Map.Entry::getKey).collect(Collectors.toSet());
	}

	private static TriggerKind trigger(String action) {
		String kind = action == null ? "" : action.split(":", 2)[0];
		return switch (kind) {
			case "load" -> TriggerKind.ENTRY;
			case "submit" -> TriggerKind.SUBMIT;
			case "login" -> TriggerKind.LOGIN;
			default -> TriggerKind.CLICK;
		};
	}

	private static BodyType bodyType(EngineResult.Call call) {
		String body = call.postData();
		if (body == null || body.isEmpty()) {
			return BodyType.NONE;
		}
		String header = header(call.reqHeaders(), "content-type");
		String type = header == null ? "" : header.toLowerCase(Locale.ROOT);
		if (type.contains("multipart")) {
			return BodyType.MULTIPART;
		}
		if (type.contains("x-www-form-urlencoded")) {
			return BodyType.FORM;
		}
		if (type.contains("json") || type.isEmpty() && body.strip().matches("(?s)[{\\[].*")) {
			return BodyType.JSON;
		}
		return type.isEmpty() || TEXT_TYPE.matcher(type).find() ? BodyType.TEXT : BodyType.BINARY;
	}

	private static String header(Map<String, String> headers, String name) {
		return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name)).map(Map.Entry::getValue)
				.findFirst().orElse(null);
	}

	private static boolean isCut(String body) {
		return body != null && CUT_MARK.matcher(body).find();
	}

	private static String withoutMark(String body) {
		return isCut(body) ? CUT_MARK.matcher(body).replaceFirst("") : body;
	}

	private static String writeBody(Path dir, String name, String body) {
		if (body == null || body.isEmpty()) {
			return null;
		}
		try {
			Files.createDirectories(dir.resolve(BODY_DIR));
			// 이모지 중간에서 잘린 글자가 있어도 실패하지 않도록 바이트로 저장
			Files.write(dir.resolve(BODY_DIR).resolve(name), body.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new ResultSaveException("본문 파일을 저장할 수 없음: " + name, e);
		}
		return BODY_DIR + "/" + name;
	}

	private static String limit(String value, int length) {
		return value == null || value.length() <= length ? value : value.substring(0, length);
	}
}
