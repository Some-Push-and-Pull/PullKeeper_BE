package com.pullkeeper.diagnosis.entity;

/** 진단하면서 바꾼 데이터의 정리 상태. 정리 전, 정리함, 고객사 확인 필요 */
public enum CleanupStatus {
	PENDING,
	CLEANED,
	CUSTOMER_CHECK
}
