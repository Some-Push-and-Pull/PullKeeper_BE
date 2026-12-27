package com.pullkeeper.common.response;

/** 성공 응답 { "data": ... } (C.4). 모든 컨트롤러는 이 타입으로 감싸 돌려준다. */
public record ApiResponse<T>(T data) {

	public static <T> ApiResponse<T> ok(T data) {
		return new ApiResponse<>(data);
	}

	/** 돌려줄 값이 없을 때. { "data": null } */
	public static ApiResponse<Void> empty() {
		return new ApiResponse<>(null);
	}
}
