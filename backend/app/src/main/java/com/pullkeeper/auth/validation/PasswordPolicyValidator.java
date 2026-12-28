package com.pullkeeper.auth.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.List;
import java.util.regex.Pattern;

/** 비밀번호가 {@link PasswordPolicy}의 규칙에 맞는지 검사 */
public class PasswordPolicyValidator implements ConstraintValidator<PasswordPolicy, String> {

	/** 키보드로 바로 치는 영문, 숫자, 특수문자. 공백과 한글은 빠짐 */
	private static final Pattern ALLOWED = Pattern.compile("[!-~]{8,64}");

	private static final List<Pattern> KINDS = List.of(Pattern.compile("[A-Za-z]"), Pattern.compile("[0-9]"),
			Pattern.compile("[^A-Za-z0-9]"));

	@Override
	public boolean isValid(String password, ConstraintValidatorContext context) {
		return password != null && ALLOWED.matcher(password).matches()
				&& KINDS.stream().filter(kind -> kind.matcher(password).find()).count() >= 2;
	}
}
