package com.pullkeeper.view.dto;

/** VIEW-006 응답. 이름을 지우면 name이 null */
public record ScreenLabelResponse(String routeTemplate, String name) {
}
