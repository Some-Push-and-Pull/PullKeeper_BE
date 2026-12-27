package com.pullkeeper.auth.security;

import com.pullkeeper.auth.entity.User;
import com.pullkeeper.auth.repository.UserRepository;
import com.pullkeeper.common.exception.BusinessException;
import com.pullkeeper.common.exception.CommonErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** {@link CurrentUser}가 붙은 칸을 채운다. 앞의 필터가 넣어 둔 public_id로 회원을 찾는다 */
@Component
@RequiredArgsConstructor
public class CurrentUserResolver implements HandlerMethodArgumentResolver {

	private final UserRepository users;

	@Override
	public boolean supportsParameter(MethodParameter parameter) {
		return parameter.hasParameterAnnotation(CurrentUser.class)
				&& User.class.isAssignableFrom(parameter.getParameterType());
	}

	@Override
	public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
			NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()
				|| authentication instanceof AnonymousAuthenticationToken) {
			throw new BusinessException(CommonErrorCode.UNAUTHORIZED, "no authentication in context");
		}
		// 토큰은 맞는데 회원이 없으면 404가 아니라 401이다 (1.2.1)
		return users.findByPublicId(authentication.getName())
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED, "user not found"));
	}
}
