package com.pullkeeper.auth.security;

import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** 필터에서 막힌 401도 GlobalExceptionHandler가 만들게 넘긴다. 에러 모양이 한 곳에서만 정해진다 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

	private final HandlerExceptionResolver resolver;

	public RestAuthenticationEntryPoint(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
		this.resolver = resolver;
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e) {
		resolver.resolveException(request, response, null,
				new BusinessException(CommonErrorCode.UNAUTHORIZED, e.getMessage()));
	}
}
