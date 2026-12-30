package com.pullkeeper.view.service;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;

import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.Endpoint;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.Screen;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** Postman Collection v2.1 모양 만들기 (4.5.3). 값은 모두 ExportMask를 거쳐 넣음 */
@RequiredArgsConstructor
final class PostmanCollection {

	private static final String SCHEMA = "https://schema.getpostman.com/json/collection/v2.1.0/collection.json";
	/** Postman이 보낼 때 새로 계산하는 헤더 */
	private static final Set<String> AUTO_HEADERS = Set.of("host", "content-length");
	private static final Pattern PART = Pattern.compile(
			"name=\"([^\"]*)\"(; filename=\"[^\"]*\")?[^\\r\\n]*\\r?\\n(?:[^\\r\\n]+\\r?\\n)*\\r?\\n(.*?)(?=\\r?\\n--|\\z)", Pattern.DOTALL);

	private final ExportMask mask;
	private final RunRoles roles;
	private final String targetBaseUrl;
	private final Function<Exchange, String> requestBodies;
	private final Function<Exchange, String> responseBodies;
	/** 호스트별 변수 이름 */
	private final Map<String, String> hosts = new LinkedHashMap<>();

	/** 모두 정렬해서 받음. API는 폴더 하나에 한 번만 넣어 화면의 API 수와 같게 유지 */
	Map<String, Object> build(String name, List<Endpoint> endpoints, List<Screen> screens, Map<Long, List<Long>> screenIds,
			Map<Long, List<Exchange>> exchanges) {
		List<Map<String, Object>> variables = nameHosts(endpoints, exchanges);
		Map<Long, List<Object>> byScreen = new LinkedHashMap<>();
		screens.forEach(screen -> byScreen.put(screen.getId(), new ArrayList<>()));
		List<Object> common = new ArrayList<>();
		List<Object> noScreen = new ArrayList<>();
		for (Endpoint endpoint : endpoints) {
			List<Long> callers = screenIds.getOrDefault(endpoint.getId(), List.of());
			List<Object> folder = callers.isEmpty() ? noScreen : callers.size() > 1 ? common : byScreen.get(callers.get(0));
			folder.add(item(endpoint, exchanges.getOrDefault(endpoint.getId(), List.of())));
		}
		List<Object> folders = new ArrayList<>();
		screens.forEach(screen -> addFolder(folders, mask.hide(ExportMask.path(screen.getRouteTemplate())), byScreen.get(screen.getId())));
		addFolder(folders, "공통", common);
		addFolder(folders, "화면 없음", noScreen);
		// 토큰, 쿠키, 비밀번호 변수의 값은 비워 둠
		mask.variables().forEach(key -> variables.add(pair(key, "")));
		return map("info", map("name", name, "schema", SCHEMA), "item", folders, "variable", variables);
	}

	private static void addFolder(List<Object> folders, String name, List<Object> items) {
		if (!items.isEmpty()) {
			folders.add(map("name", name, "item", items));
		}
	}

	/** API가 가장 많은 호스트가 baseUrl. http인지 https인지는 실제로 보낸 요청에서 확인 */
	private List<Map<String, Object>> nameHosts(List<Endpoint> endpoints, Map<Long, List<Exchange>> exchanges) {
		Map<String, Long> counts = endpoints.stream().collect(groupingBy(Endpoint::getHost, counting()));
		List<String> sorted = counts.keySet().stream()
				.sorted(Comparator.comparing((String host) -> -counts.get(host)).thenComparing(Comparator.naturalOrder())).toList();
		List<Map<String, Object>> variables = new ArrayList<>();
		for (String host : sorted) {
			hosts.put(host, hosts.isEmpty() ? "baseUrl" : "baseUrl" + (hosts.size() + 1));
			String origin = exchanges.values().stream().flatMap(Collection::stream).map(PostmanCollection::origin)
					.filter(sent -> sent.endsWith("://" + host)).findFirst()
					.orElse(targetBaseUrl.replaceFirst("://.*", "") + "://" + host);
			variables.add(pair(hosts.get(host), origin));
		}
		return variables;
	}

	private static String origin(Exchange exchange) {
		return exchange.getUrl().replaceFirst("^(\\w+://[^/?#]*).*$", "$1");
	}

	private Map<String, Object> item(Endpoint endpoint, List<Exchange> exchanges) {
		// 요청을 모으지 못한 API도 메서드와 주소는 넣음
		Exchange first = exchanges.isEmpty() ? null : exchanges.get(0);
		return map("name", endpoint.getMethod() + " " + ExportMask.path(endpoint.getPathTemplate()),
				"request", request(endpoint, first),
				"response", roles.all().stream().sorted(Comparator.comparingInt(RunRoles.Role::level))
						.flatMap(role -> example(endpoint, role, exchanges)).toList());
	}

	/** 역할마다 첫 번째 응답 하나. 막은 요청과 바이너리 응답은 제외 */
	private Stream<Map<String, Object>> example(Endpoint endpoint, RunRoles.Role role, List<Exchange> exchanges) {
		return exchanges.stream().filter(exchange -> exchange.getTargetRoleId() == role.id() && exchange.getBlockReason() == null
				&& exchange.getStatusCode() != null && isText(exchange.getResContentType())).limit(1).map(exchange -> {
					int code = exchange.getStatusCode();
					HttpStatus status = HttpStatus.resolve(code);
					String body = responseBodies.apply(exchange);
					List<Object> headers = new ArrayList<>();
					if (exchange.getResHeadersJson() != null) {
						exchange.getResHeadersJson().forEach((key, value) -> headers.add(pair(key, mask.responseHeader(key, value))));
					}
					return map("name", roles.displayName(role) + " " + code + (exchange.isResTruncated() ? " (앞부분만)" : ""),
							"originalRequest", request(endpoint, exchange),
							"status", status == null ? "" : status.getReasonPhrase(), "code", code,
							"_postman_previewlanguage", isJson(exchange.getResContentType()) ? "json" : "text",
							"header", headers, "cookie", List.of(), "body", body == null ? "" : mask.responseBody(body));
				});
	}

	private Map<String, Object> request(Endpoint endpoint, Exchange exchange) {
		Map<String, Object> request = map("method", endpoint.getMethod(), "header", headers(exchange), "url", url(endpoint, exchange));
		String body = exchange == null ? null : requestBodies.apply(exchange);
		if (body != null) {
			Map<String, Object> converted = body(exchange.getReqBodyType(), exchange, body);
			if (converted != null) {
				request.put("body", converted);
			}
		}
		return request;
	}

	/** 파일 전송의 Content-Type은 구분자가 매번 달라 Postman이 새로 만들게 제외 */
	private List<Map<String, Object>> headers(Exchange exchange) {
		return exchange == null ? List.of() : exchange.getReqHeadersJson().entrySet().stream()
				.filter(header -> {
					String name = header.getKey().toLowerCase(Locale.ROOT);
					return !name.startsWith(":") && !AUTO_HEADERS.contains(name)
							&& !(exchange.getReqBodyType() == BodyType.MULTIPART && name.equals("content-type"));
				}).map(header -> pair(header.getKey(), mask.requestHeader(header.getKey(), header.getValue()))).toList();
	}

	/** {id}는 :id로. 같은 이름이 또 나오면 Postman이 구분하도록 :id2, :id3 */
	private Map<String, Object> url(Endpoint endpoint, Exchange exchange) {
		String[] sent = exchange == null ? new String[] {""}
				: exchange.getUrl().replaceFirst("#.*$", "").substring(origin(exchange).length()).split("\\?", 2);
		List<String> names = PathTemplates.segments(endpoint.getPathTemplate());
		List<String> values = PathTemplates.segments(sent[0]);
		List<String> path = new ArrayList<>();
		Map<String, Object> variables = new LinkedHashMap<>();
		for (int i = 0; i < names.size(); i++) {
			String segment = names.get(i);
			if (!PathTemplates.isVariable(segment)) {
				path.add(ExportMask.segment(segment));
				continue;
			}
			String name = PathTemplates.variableName(segment);
			String unique = name;
			for (int n = 2; variables.containsKey(unique); n++) {
				unique = name + n;
			}
			variables.put(unique, names.size() == values.size() ? mask.hide(ExportMask.segment(decode(values.get(i).replace("+", "%2B")))) : "");
			path.add(":" + unique);
		}
		if (endpoint.getPathTemplate().length() > 1 && endpoint.getPathTemplate().endsWith("/")) {
			path.add("");
		}
		List<Map<String, Object>> query = sent.length > 1 ? form(sent[1], false) : List.of();
		String host = "{{" + hosts.get(endpoint.getHost()) + "}}";
		String raw = host + "/" + String.join("/", path) + (query.isEmpty() ? "" : "?" + String.join("&",
				query.stream().map(pair -> pair.get("key") + "=" + pair.get("value")).toList()));
		return map("raw", raw, "host", List.of(host), "path", path, "query", query, "variable",
				variables.entrySet().stream().map(variable -> pair(variable.getKey(), variable.getValue())).toList());
	}

	private Map<String, Object> body(BodyType type, Exchange exchange, String body) {
		return switch (type) {
			case NONE, BINARY -> null;
			case FORM -> map("mode", "urlencoded", "urlencoded", form(body, true));
			case MULTIPART -> map("mode", "formdata", "formdata", PART.matcher(body).results().map(part -> part.group(2) == null
					? map("key", part.group(1), "value", mask.requestValue(part.group(1), part.group(3)), "type", "text")
					: map("key", part.group(1), "type", "file", "src", List.of())).toList());
			case JSON, TEXT -> map("mode", "raw", "raw", mask.requestBody(body),
					"options", map("raw", map("language", type == BodyType.JSON ? "json" : "text")));
		};
	}

	/** 주소의 값은 보낸 모양 그대로, 폼 본문은 Postman이 다시 인코딩하므로 풀어서 넣음 */
	private List<Map<String, Object>> form(String text, boolean decoded) {
		return Stream.of(text.split("&")).filter(part -> !part.isEmpty()).map(part -> {
			String[] parts = part.split("=", 2);
			String value = parts.length > 1 ? parts[1] : "";
			String name = decode(parts[0]);
			return pair(decoded ? name : parts[0], mask.requestValue(name, decoded ? decode(value) : value));
		}).toList();
	}

	private static boolean isText(String contentType) {
		return contentType == null || ExchangeSaver.TEXT_TYPE.matcher(contentType.toLowerCase(Locale.ROOT)).find();
	}

	private static boolean isJson(String contentType) {
		return contentType != null && contentType.toLowerCase(Locale.ROOT).contains("json");
	}

	private static String decode(String value) {
		try {
			return URLDecoder.decode(value, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return value;
		}
	}

	private static Map<String, Object> pair(String key, Object value) {
		return map("key", key, "value", value);
	}

	/** 파일에서 읽기 쉽도록 넣은 순서 유지 */
	private static Map<String, Object> map(Object... keysAndValues) {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < keysAndValues.length; i += 2) {
			map.put((String) keysAndValues[i], keysAndValues[i + 1]);
		}
		return map;
	}
}
