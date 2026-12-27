package com.pullkeeper.common.exception;

import com.pullkeeper.common.response.ErrorResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 에러 응답은 여기 한 곳에서만 만든다. 컨트롤러와 서비스에서 try-catch로 응답을 만들지 않는다.
 * 예외의 메시지는 서버 로그에만 남기고, 응답에는 ErrorCode의 정해진 문구만 넣는다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(BusinessException.class)
	public ResponseEntity<ErrorResponse> handleBusiness(BusinessException e) {
		return build(e.getErrorCode(), e);
	}

	/** @Valid 검증 실패. 문구 앞에 칸 이름을 붙인다. 예: "name: 100자까지 쓸 수 있습니다." */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ErrorResponse> handleBody(MethodArgumentNotValidException e) {
		FieldError first = e.getBindingResult().getFieldError();
		CommonErrorCode code = CommonErrorCode.VALIDATION_ERROR;
		String message = first == null ? code.message() : first.getField() + ": " + first.getDefaultMessage();
		log.warn("{} {}", code, message);
		return ResponseEntity.status(code.status()).body(ErrorResponse.of(code, message));
	}

	/** 주소의 값, 쿼리 값, 깨진 JSON. 깨진 JSON의 예외 문구에는 입력값이 섞일 수 있어 로그에 남기지 않는다 */
	@ExceptionHandler({ HandlerMethodValidationException.class, MissingServletRequestParameterException.class,
			MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class })
	public ResponseEntity<ErrorResponse> handleRequest(Exception e) {
		log.warn("{} {}", CommonErrorCode.VALIDATION_ERROR, e.getClass().getSimpleName());
		return respond(CommonErrorCode.VALIDATION_ERROR);
	}

	@ExceptionHandler(NoResourceFoundException.class)
	public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException e) {
		return build(CommonErrorCode.NOT_FOUND, e);
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ResponseEntity<ErrorResponse> handleMethod(HttpRequestMethodNotSupportedException e) {
		return build(CommonErrorCode.METHOD_NOT_ALLOWED, e);
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException e) {
		return build(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE, e);
	}

	/** 나머지는 모두 500. 원인은 로그에서만 본다 */
	@ExceptionHandler(Exception.class)
	public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
		return build(CommonErrorCode.INTERNAL_ERROR, e);
	}

	private ResponseEntity<ErrorResponse> build(ErrorCode code, Exception e) {
		if (code.status() >= 500) {
			log.error("{}", code.name(), e);
		} else {
			log.warn("{} {}", code.name(), e.getMessage());
		}
		return respond(code);
	}

	private static ResponseEntity<ErrorResponse> respond(ErrorCode code) {
		return ResponseEntity.status(code.status()).body(ErrorResponse.of(code));
	}
}
