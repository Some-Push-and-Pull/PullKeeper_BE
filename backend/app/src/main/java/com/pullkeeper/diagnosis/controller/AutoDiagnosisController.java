package com.pullkeeper.diagnosis.controller;

import com.pullkeeper.diagnosis.service.AutoDiagnosisService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

/** 자동 진단. 틀만 있다. API 번호와 결과 테이블이 정해지면 채운다 */
@Tag(name = "자동 진단")
@RestController
@RequiredArgsConstructor
public class AutoDiagnosisController {

	private final AutoDiagnosisService service;
}
