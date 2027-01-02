package com.pullkeeper.view.service;

import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/** 상태 코드가 200번대인데 내용은 권한 거부인 응답 찾기 (3.7.3, 4.2.3). 엔진의 Replay.classify와 같은 기준 */
final class DeniedBody {

	/** error나 code에 있으면 success가 없어도 거부 */
	private static final Pattern DENIED = Pattern.compile("forbidden|unauthori|not[_ ]authori|denied|no[_ ]permission"
			+ "|권한이?\\s*(?:없|부족)|접근이?\\s*(?:거부|불가|제한)", Pattern.CASE_INSENSITIVE);
	/** success가 false일 때만 보는 넓은 문구. 로그인하지 않아 거부한 응답 포함 */
	private static final Pattern REFUSED = Pattern.compile("forbidden|unauthori|not[_ ]authori|unauthenticated|denied|permission|privilege"
			+ "|log ?in required|(?:please|must|need to) (?:log|sign) ?in|권한이?\\s*(?:없|부족|필요)|접근.{0,8}(?:거부|제한|불가|없)"
			+ "|로그인(?:이|을)? ?(?:필요|후|하세요|해 ?주|하지 않)|인증(?:이|을|정보가)? ?(?:필요|없|되지 않|받지 않)", Pattern.CASE_INSENSITIVE);
	private static final Pattern REFUSED_CODE = Pattern.compile("40[13]");

	/** JSON으로 읽어 볼 본문. 한글이 유니코드 번호로 적힌 본문은 읽기 전에 문구를 찾을 수 없어 모두 포함 */
	private static final Pattern CANDIDATE = Pattern.compile(REFUSED.pattern() + "|40[13]|\\\\u[0-9a-f]{4}", Pattern.CASE_INSENSITIVE);

	private DeniedBody() {
	}

	static boolean isDenied(EngineResult.Call call, JsonMapper json) {
		return isSuccessStatus(call.status()) && isDenied(call.resBody(), json);
	}

	static boolean isSuccessStatus(Integer status) {
		return status != null && status / 100 == 2;
	}

	/** error나 code가 권한 거부이거나, success가 false이고 이유가 권한이나 로그인. 중복 저장 같은 실패는 제외 */
	private static boolean isDenied(String body, JsonMapper json) {
		if (body == null || !body.strip().startsWith("{") || !CANDIDATE.matcher(body).find()) {
			return false;
		}
		Map<?, ?> fields;
		try {
			fields = json.readValue(body, Map.class);
		} catch (Exception e) {
			// 20,000자에서 잘린 본문은 JSON으로 읽을 수 없음. 거부 응답은 짧아 잘리지 않음
			return false;
		}
		if (DENIED.matcher(values(fields, "error", "code")).find()) {
			return true;
		}
		return Boolean.FALSE.equals(fields.get("success"))
				&& (REFUSED.matcher(values(fields, "code", "error", "errorCode", "status", "message", "msg", "detail", "reason")).find()
						|| Stream.of("code", "errorCode", "status")
								.anyMatch(name -> REFUSED_CODE.matcher(String.valueOf(fields.get(name))).matches()));
	}

	private static String values(Map<?, ?> fields, String... names) {
		return Stream.of(names).map(name -> String.valueOf(fields.get(name))).collect(Collectors.joining("\n"));
	}
}
