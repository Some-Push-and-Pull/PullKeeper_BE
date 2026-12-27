package com.pullkeeper.diagnosis.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 수동 진단 (DIAG-001 ~ 008). 틀만 있다. 1/4부터 만든다 */
@Service
@Transactional(readOnly = true)
public class ManualDiagnosisService {
}
