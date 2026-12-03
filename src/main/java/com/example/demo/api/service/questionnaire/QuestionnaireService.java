package com.example.demo.api.service.questionnaire;

import com.example.demo.api.dto.PageResponse;
import com.example.demo.api.dto.QuestionnaireCreateDto;
import com.example.demo.api.dto.QuestionnaireResponseDto;
import com.example.demo.api.dto.UserListItemDto;

import java.nio.file.AccessDeniedException;

public interface QuestionnaireService {
    void createQuestionnaire(QuestionnaireCreateDto dto);

    QuestionnaireResponseDto getQuestionnaireByUserId(Long userId);

    /** Последняя анкета текущего пользователя. */
    QuestionnaireResponseDto getMyQuestionnaire();

    PageResponse<UserListItemDto> getUsersWithQuestionnaire(int page, int size);

    void submit(Long questionnaireId) throws AccessDeniedException;

    void take(Long questionnaireId);

    PageResponse<QuestionnaireResponseDto> getSubmitted(int page, int size);

    PageResponse<QuestionnaireResponseDto> getInProgressForSpecialist(int page, int size);

    QuestionnaireResponseDto getQuestionnaireForSpecialist(Long userId);
}
