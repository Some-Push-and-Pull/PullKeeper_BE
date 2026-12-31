package com.pullkeeper.view.service;

import com.pullkeeper.view.entity.Exchange;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 팀 밖으로 나갈 수 있는 파일에서 토큰, 쿠키, 비밀번호 가리기 (4.5.1, 4.5.3). 요청은 변수로, 응답은 [가림]으로 */
final class ExportMask {

	static final String HIDDEN = "[가림]";
	private static final String HIDDEN_SEGMENT = "{가림}";

	private static final Pattern PASSWORD = Pattern.compile("(?i)passw|pwd");
	/** 요청에서 변수로 바꾸는 이름 */
	private static final Pattern REQUEST_SECRET = Pattern.compile("(?i)token|auth|session|key|csrf|xsrf|secret");
	/** 응답에서 가리는 이름. 다른 곳에서도 찾아 가릴 값을 모을 때도 사용 */
	private static final Pattern RESPONSE_SECRET = Pattern.compile("(?i)token|secret|session|csrf|xsrf|authorization|api-?key|passw|pwd");

	private static final Pattern JSON_FIELD =
			Pattern.compile("\"([^\"\\\\]{1,100})\"(\\s*:\\s*)\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)");
	private static final Pattern FORM_FIELD = Pattern.compile("(^|[?&])([^=&?#\\s]{1,100})=([^&#\\s]*)");
	/** 화면에 숨겨 둔 CSRF 토큰. 예: input name="_csrf" value="..." */
	private static final Pattern HTML_FIELD =
			Pattern.compile("(?i)(name=[\"']([^\"']{1,100})[\"'][^>]{0,300}?(?:value|content)=[\"'])([^\"']+)");
	/** value가 name보다 먼저 적힌 칸. 예: input value="..." name="_csrf" */
	private static final Pattern HTML_VALUE_FIRST = Pattern.compile(
			"(?i)(\\s(?:value|content)=[\"'])(?=[^\"']+[\"'][^>]{0,300}?\\sname=[\"']([^\"']{1,100})[\"'])([^\"']+)");
	/** 응답 본문에 든 주소의 물음표 뒤. 예: a href="/reset?token=..." */
	private static final Pattern LINK_FIELD =
			Pattern.compile("([?&#]|&amp;|\\\\u0026)([^=&?#\\s\"'<>\\\\;]{1,100})=([^&#\\s\"'<>\\\\]*)");
	/** 글자 목록. 예: "tokens":["...", "..."] */
	private static final Pattern JSON_LIST = Pattern.compile(
			"\"([^\"\\\\]{1,100})\"(\\s*:\\s*\\[)((?:[^\"\\[\\]{}]*+\"[^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+\"?+)++)");
	/** 목록 안의 글자 하나. 본문이 잘려 닫는 따옴표가 없을 수도 있음 */
	private static final Pattern JSON_TEXT = Pattern.compile("\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)(\"?+)");
	private static final Pattern JWT = Pattern.compile("eyJ[\\w-]{5,}\\.[\\w-]+(?:\\.[\\w-]*)?");
	/** 엔진이 비밀번호를 가린 표시 */
	private static final Pattern PASSWORD_MARK = Pattern.compile("\\[가림:비밀번호:\\d+]");
	private static final Pattern LONG_SEGMENT = Pattern.compile("[\\w-]{32,}|eyJ.*");

	/** 이름 없이 나와도 가릴 값. 긴 값부터 바꿔야 앞부분이 같은 값이 반만 가려지지 않음 */
	private final Set<String> secrets = new TreeSet<>(Comparator.comparingInt(String::length).reversed()
			.thenComparing(Comparator.naturalOrder()));
	private final Set<String> variables = new TreeSet<>();

	/** 파일에 쓴 변수 이름. 값은 비워 두고 내보냄 */
	Collection<String> variables() {
		return variables;
	}

	void learn(Exchange exchange, String requestBody, String responseBody) {
		exchange.getReqHeadersJson().forEach((name, value) -> learnHeader(name, value, REQUEST_SECRET));
		if (exchange.getResHeadersJson() != null) {
			exchange.getResHeadersJson().forEach((name, value) -> learnHeader(name, value, RESPONSE_SECRET));
		}
		learnFields(FORM_FIELD, exchange.getUrl());
		learnFields(FORM_FIELD, requestBody);
		learnFields(JSON_FIELD, requestBody);
		learnFields(JSON_FIELD, responseBody);
		learnFields(HTML_FIELD, responseBody);
		learnFields(HTML_VALUE_FIRST, responseBody);
		learnFields(LINK_FIELD, responseBody);
		learnList(requestBody);
		learnList(responseBody);
	}

	private void learnHeader(String name, String value, Pattern secretNames) {
		if (name.equalsIgnoreCase("cookie")) {
			Arrays.stream(value.split(";")).forEach(this::learnCookie);
		} else if (name.equalsIgnoreCase("set-cookie")) {
			// 여러 쿠키는 줄바꿈으로 이어져 있고, 값은 첫 번째 ; 앞까지
			value.lines().map(line -> line.split(";", 2)[0]).forEach(this::learnCookie);
		} else if (!name.startsWith(":") && secretNames.matcher(name).find()) {
			learnValue(value.replaceFirst("^\\w+ +", ""));
		}
	}

	private void learnCookie(String pair) {
		learnValue(pair.substring(pair.indexOf('=') + 1).strip());
	}

	private void learnFields(Pattern fields, String text) {
		if (text != null) {
			fields.matcher(text).results().filter(field -> RESPONSE_SECRET.matcher(nameOf(fields, field)).find())
					.forEach(field -> learnValue(field.group(3)));
		}
	}

	private void learnList(String text) {
		if (text != null) {
			JSON_LIST.matcher(text).results().filter(list -> RESPONSE_SECRET.matcher(list.group(1)).find())
					.flatMap(list -> JSON_TEXT.matcher(list.group(3)).results()).forEach(item -> learnValue(item.group(1)));
		}
	}

	private static String nameOf(Pattern fields, MatchResult field) {
		return field.group(fields == JSON_FIELD ? 1 : 2);
	}

	/** 짧은 값, 날짜, 짧은 숫자는 토큰이 아닌 글자까지 가리게 되어 제외 */
	private void learnValue(String value) {
		boolean common = value.length() < 8 || value.matches("(?s).*\\s.*|\\d{1,15}|\\d{4}-\\d{2}-\\d{2}.*")
				|| value.length() < 16 && !value.matches(".*\\d.*");
		if (!common && !PASSWORD_MARK.matcher(value).find()) {
			secrets.add(value);
			secrets.add(decode(value));
			secrets.add(URLEncoder.encode(value, StandardCharsets.UTF_8));
		}
	}

	/** 요청 헤더의 값. 로그인에 쓰는 헤더는 변수로 */
	String requestHeader(String name, String value) {
		return switch (name.toLowerCase(Locale.ROOT)) {
			case "authorization" -> "Bearer " + variable("token");
			case "cookie" -> variable("cookie");
			default -> secret(name) ? variable(name) : hide(passwords(url(value, requestField())));
		};
	}

	/** 주소의 물음표 뒤와 폼의 값 하나 */
	String requestValue(String name, String value) {
		return value.isEmpty() ? value : secret(name) ? variable(name) : hide(passwords(value));
	}

	String requestBody(String body) {
		return hide(passwords(replace(JSON_FIELD, body, field -> "\"" + field.group(1) + "\"" + field.group(2) + "\""
				+ requestValue(field.group(1), field.group(3)))));
	}

	String responseHeader(String name, String value) {
		return name.equalsIgnoreCase("set-cookie") || RESPONSE_SECRET.matcher(name).find() ? HIDDEN
				: hide(url(value, field -> field.group(1) + field.group(2) + "=" + responseValue(field.group(2), field.group(3))));
	}

	String responseBody(String body) {
		String text = replace(JSON_FIELD, body, field -> "\"" + field.group(1) + "\"" + field.group(2) + "\""
				+ responseValue(field.group(1), field.group(3)));
		text = replace(JSON_LIST, text, list -> "\"" + list.group(1) + "\"" + list.group(2) + responseList(list.group(1), list.group(3)));
		text = replace(HTML_FIELD, text, field -> field.group(1) + responseValue(field.group(2), field.group(3)));
		text = replace(HTML_VALUE_FIRST, text, field -> field.group(1) + responseValue(field.group(2), field.group(3)));
		return hide(replace(LINK_FIELD, text,
				field -> field.group(1) + field.group(2) + "=" + responseValue(field.group(2), field.group(3))));
	}

	private static String responseList(String name, String items) {
		return replace(JSON_TEXT, items, item -> "\"" + responseValue(name, item.group(1)) + item.group(2));
	}

	/** 경로의 토큰. 예: /reset/eyJhbGci는 /reset/{가림} */
	static String path(String path) {
		return Arrays.stream(path.split("/", -1)).map(ExportMask::segment).collect(Collectors.joining("/"));
	}

	/** 엔진이 {token}으로 본 20자 이상의 값도 가림 */
	static String segment(String segment) {
		return LONG_SEGMENT.matcher(segment).matches() || "/{token}".equals(PathTemplates.fromUrl("/" + segment))
				? HIDDEN_SEGMENT : segment;
	}

	/** 이름과 상관없이, 실행에서 본 토큰과 같은 글자와 JWT 가리기 */
	String hide(String text) {
		String result = text;
		for (String secret : secrets) {
			result = result.replace(secret, HIDDEN);
		}
		return PASSWORD_MARK.matcher(JWT.matcher(result).replaceAll(HIDDEN)).replaceAll(HIDDEN);
	}

	private String variable(String name) {
		String key = PASSWORD.matcher(name).find() ? "password" : name.replaceAll("[^\\w.-]", "_");
		variables.add(key);
		return "{{" + key + "}}";
	}

	private String passwords(String text) {
		return replace(PASSWORD_MARK, text, mark -> variable("password"));
	}

	private static boolean secret(String name) {
		return PASSWORD.matcher(name).find() || REQUEST_SECRET.matcher(name).find();
	}

	private static String responseValue(String name, String value) {
		return !value.isEmpty() && RESPONSE_SECRET.matcher(name).find() ? HIDDEN : value;
	}

	private Function<MatchResult, String> requestField() {
		return field -> field.group(1) + field.group(2) + "=" + requestValue(field.group(2), field.group(3));
	}

	/** Referer와 Location처럼 값이 주소인 헤더만 경로와 물음표 뒤를 나눠 처리 */
	private static String url(String value, Function<MatchResult, String> field) {
		if (!value.matches("(?s)(https?:/)?/.*")) {
			return value;
		}
		int query = value.indexOf('?');
		return query < 0 ? path(value) : path(value.substring(0, query)) + replace(FORM_FIELD, value.substring(query), field);
	}

	private static String replace(Pattern pattern, String text, Function<MatchResult, String> replacement) {
		return pattern.matcher(text).replaceAll(found -> Matcher.quoteReplacement(replacement.apply(found)));
	}

	private static String decode(String value) {
		try {
			return URLDecoder.decode(value, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return value;
		}
	}
}
