package com.example.demo.api.dto;

import com.example.demo.store.entities.QuestionnaireEntity;

import java.time.LocalDateTime;
import java.util.Map;

public record QuestionnaireResponseDto(
        Long id,
        Long userId,
        int schemaVersion,
        Map<String, Object> data,
        LocalDateTime createdAt,
        String status
) {
    public static QuestionnaireResponseDto from(QuestionnaireEntity q){
        return new QuestionnaireResponseDto(q.getId(), q.getUser().getId(), q.getSchemaVersion(), q.getData(), q.getCreatedAt(), q.getStatus().name());
    }
}
