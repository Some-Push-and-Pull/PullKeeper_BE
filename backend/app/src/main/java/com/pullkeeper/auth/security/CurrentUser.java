package com.pullkeeper.auth.security;

import io.swagger.v3.oas.annotations.Parameter;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 컨트롤러에서 로그인한 회원을 받는다. 예: public ApiResponse<...> list(@CurrentUser User me)
 * 로그인하지 않았으면 컨트롤러에 오기 전에 401로 막히므로 null인지 볼 필요가 없다.
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Parameter(hidden = true)
public @interface CurrentUser {
}
