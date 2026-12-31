package com.pullkeeper.view.service;

import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/** 상태 코드가 200번대인데 내용은 권한 거부인 응답 찾기 (3.7.3, 4.2.3) */
final class DeniedBody {

	private static final Pattern DENIED = Pattern.compile(
			"FORBIDDEN|UNAUTHORI[SZ]ED|NOT[_ ]AUTHORI[SZ]ED|ACCESS[_ ]?DENIED|PERMISSION[_ ]DENIED|NO[_ ]PERMISSION"
					+ "|권한이?\\s*(?:없|부족)|접근이?\\s*(?:거부|불가|제한)", Pattern.CASE_INSENSITIVE);

	private DeniedBody() {
	}

	static boolean isDenied(EngineResult.Call call, JsonMapper json) {
		return isSuccessStatus(call.status()) && isDenied(call.resBody(), json);
	}

	static boolean isSuccessStatus(Integer status) {
		return status != null && status / 100 == 2;
	}

	/** error나 code가 권한 거부이거나, success가 false이고 안내 문구가 권한 거부. 중복 저장 같은 실패는 제외 */
	private static boolean isDenied(String body, JsonMapper json) {
		if (body == null || !body.strip().startsWith("{") || !DENIED.matcher(body).find()) {
			return false;
		}
		Map<?, ?> fields;
		try {
			fields = json.readValue(body, Map.class);
		} catch (Exception e) {
			// 20,000자에서 잘린 본문은 JSON으로 읽을 수 없음. 거부 응답은 짧아 잘리지 않음
			return false;
		}
		return matches(fields, "error", "code")
				|| Boolean.FALSE.equals(fields.get("success")) && matches(fields, "status", "message", "msg");
	}

	private static boolean matches(Map<?, ?> fields, String... names) {
		return DENIED.matcher(Stream.of(names).map(name -> String.valueOf(fields.get(name))).collect(Collectors.joining("\n"))).find();
	}
}
