package com.pullkeeper.diagnosis.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 자동 진단. 틀만 있다. API 번호와 결과 테이블이 정해지면 채운다 */
@Service
@Transactional(readOnly = true)
public class AutoDiagnosisService {
}
