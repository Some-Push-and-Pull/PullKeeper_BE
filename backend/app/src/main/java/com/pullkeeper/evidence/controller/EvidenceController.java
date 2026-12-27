package com.pullkeeper.evidence.controller;

import com.pullkeeper.evidence.service.EvidenceService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

/** 증적 관리. 틀만 있다. 명세(6장)가 나오면 채운다 */
@Tag(name = "증적 관리")
@RestController
@RequiredArgsConstructor
public class EvidenceController {

	private final EvidenceService service;
}
