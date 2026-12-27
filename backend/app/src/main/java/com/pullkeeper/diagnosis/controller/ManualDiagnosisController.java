package com.pullkeeper.diagnosis.controller;

import com.pullkeeper.diagnosis.service.ManualDiagnosisService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

/** 수동 진단 (DIAG-001 ~ 008). 틀만 있다. 1/4부터 만든다 */
@Tag(name = "수동 진단")
@RestController
@RequiredArgsConstructor
public class ManualDiagnosisController {

	private final ManualDiagnosisService service;
}
