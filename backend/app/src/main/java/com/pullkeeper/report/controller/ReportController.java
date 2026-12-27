package com.pullkeeper.report.controller;

import com.pullkeeper.report.service.ReportService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

/** 보고서 생성. 틀만 있다. 명세(7장)가 나오면 채운다 */
@Tag(name = "보고서")
@RestController
@RequiredArgsConstructor
public class ReportController {

	private final ReportService service;
}
