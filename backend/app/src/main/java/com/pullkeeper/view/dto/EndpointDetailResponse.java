package com.pullkeeper.view.dto;

import com.pullkeeper.view.entity.BlockReason;
import com.pullkeeper.view.entity.BodyType;
import com.pullkeeper.view.entity.EndpointParam;
import com.pullkeeper.view.entity.Exchange;
import com.pullkeeper.view.entity.ExchangeKind;
import com.pullkeeper.view.entity.ParamLocation;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** VIEW-008 응답. access와 exchanges는 고른 역할의 것. 화면은 exchanges의 첫 번째를 먼저 표시 */
public record EndpointDetailResponse(Long endpointId, String method, String host, String pathTemplate, List<Param> params,
		EndpointListResponse.Access access, List<Call> exchanges) {

	/** isRequired는 모르면 빈 값 */
	public record Param(ParamLocation location, String name, String valueType, Boolean isRequired, String exampleValue) {

		public static Param of(EndpointParam param) {
			return new Param(param.getLocation(), param.getName(), param.getValueType(), param.getRequired(),
					param.getExampleValue());
		}
	}

	/** 구조 파악 때 보낸 요청과 받은 응답 하나. 막은 요청은 blockReason만 있고 응답 값은 빈 값 */
	public record Call(Long exchangeId, ExchangeKind kind, String accountAlias, String url, String pageUrl,
			Map<String, String> reqHeaders, BodyType reqBodyType, String reqBody, Integer statusCode, Integer timeMs,
			Map<String, String> resHeaders, String resContentType, Integer resSizeBytes, String resBody, boolean resTruncated,
			BlockReason blockReason, LocalDateTime recordedAt) {

		/** 본문은 DB가 아니라 결과 폴더의 파일에 있어 따로 받음 */
		public static Call of(Exchange exchange, String accountAlias, String reqBody, String resBody) {
			return new Call(exchange.getId(), exchange.getKind(), accountAlias, exchange.getUrl(), exchange.getPageUrl(),
					exchange.getReqHeadersJson(), exchange.getReqBodyType(), reqBody, exchange.getStatusCode(),
					exchange.getTimeMs(), exchange.getResHeadersJson(), exchange.getResContentType(),
					exchange.getResSizeBytes(), resBody, exchange.isResTruncated(), exchange.getBlockReason(),
					exchange.getRecordedAt());
		}
	}
}
