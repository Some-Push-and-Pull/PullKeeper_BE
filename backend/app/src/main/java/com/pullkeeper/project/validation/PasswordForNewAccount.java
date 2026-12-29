package com.pullkeeper.project.validation;

import com.pullkeeper.project.dto.TargetRoleSaveRequest.Account;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 새 계정은 비밀번호가 꼭 있어야 함. 있던 계정은 비워 두면 저장된 비밀번호를 그대로 씀 (2.1.3) */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PasswordForNewAccount.Validator.class)
public @interface PasswordForNewAccount {

	String message() default "비밀번호를 입력하세요.";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	class Validator implements ConstraintValidator<PasswordForNewAccount, Account> {

		@Override
		public boolean isValid(Account account, ConstraintValidatorContext context) {
			if (account == null || account.accountId() != null || account.hasPassword()) {
				return true;
			}
			// 화면이 비밀번호 칸 아래에 이유를 보여 줄 수 있게 칸 이름을 붙임
			context.disableDefaultConstraintViolation();
			context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
					.addPropertyNode("password").addConstraintViolation();
			return false;
		}
	}
}
