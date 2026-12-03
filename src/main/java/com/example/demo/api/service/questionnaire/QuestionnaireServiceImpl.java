package com.example.demo.api.service.questionnaire;

import com.example.demo.api.dto.PageResponse;
import com.example.demo.api.dto.QuestionnaireCreateDto;
import com.example.demo.api.dto.QuestionnaireResponseDto;
import com.example.demo.api.dto.UserListItemDto;
import com.example.demo.api.exception.exeptions.NotFoundException;
import com.example.demo.api.security.CheckAuthUtil;
import com.example.demo.store.entities.QuestionnaireEntity;
import com.example.demo.store.entities.QuestionnaireStatus;
import com.example.demo.store.entities.Roles;
import com.example.demo.store.entities.UserEntity;
import com.example.demo.store.repo.QuestionnaireRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class QuestionnaireServiceImpl implements QuestionnaireService {

    private final QuestionnaireRepository repository;

    // ==================== СОЗДАНИЕ ЧЕРНОВИКА ====================
    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void createQuestionnaire(QuestionnaireCreateDto dto) {
        UserEntity user = CheckAuthUtil.getAuthUser();

        QuestionnaireEntity questionnaire = QuestionnaireEntity.builder()
                .user(user)
                .schemaVersion(dto.schemaVersion())
                .data(buildData(dto))
                .status(QuestionnaireStatus.DRAFT)
                .build();

        repository.save(questionnaire);
        log.info("Создан черновик анкеты id={} для пользователя id={}",
                questionnaire.getId(), user.getId());
        // Уведомление уходит ТОЛЬКО при submit() — см. QuestionnaireSubmittedListener
    }

    // ==================== ЧТЕНИЕ ====================

    @Override
    @Transactional(readOnly = true)
    public QuestionnaireResponseDto getMyQuestionnaire() {
        return getQuestionnaireByUserId(CheckAuthUtil.getAuthUser().getId());
    }

    @Override
    @Transactional(readOnly = true)
    public QuestionnaireResponseDto getQuestionnaireByUserId(Long userId) {
        QuestionnaireEntity questionnaire = repository.findFirstByUserIdOrderByCreatedAtDesc(userId)
                .orElseThrow(() -> new NotFoundException("Анкета не найдена"));
        return QuestionnaireResponseDto.from(questionnaire);
    }

    /**
     * Анкета для специалиста — только в статусах SUBMITTED или IN_PROGRESS.
     * Черновики клиента специалист не видит.
     */
    @Override
    @Transactional(readOnly = true)
    public QuestionnaireResponseDto getQuestionnaireForSpecialist(Long userId) {
        QuestionnaireEntity questionnaire = repository
                .findFirstByUserIdAndStatusInOrderByCreatedAtDesc(
                        userId,
                        List.of(QuestionnaireStatus.SUBMITTED, QuestionnaireStatus.IN_PROGRESS))
                .orElseThrow(() -> new NotFoundException(
                        "Анкета не отправлена клиентом или не найдена"));
        return QuestionnaireResponseDto.from(questionnaire);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<UserListItemDto> getUsersWithQuestionnaire(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return PageResponse.from(
                repository.findUsersWithQuestionnaire(Roles.USER, pageable)
        );
    }

    // ==================== СМЕНА СТАТУСОВ ====================

    @Override
    @Transactional
    public void submit(Long questionnaireId) {
        QuestionnaireEntity q = repository.findById(questionnaireId)
                .orElseThrow(() -> new NotFoundException("Анкета не найдена"));

        if (!q.getUser().getId().equals(CheckAuthUtil.getAuthUser().getId())) {
            throw new AccessDeniedException("Чужая анкета");
        }
        if (q.getStatus() != QuestionnaireStatus.DRAFT) {
            throw new IllegalStateException(
                    "Анкета в статусе " + q.getStatus() + ", отправка невозможна");
        }

        q.setStatus(QuestionnaireStatus.SUBMITTED);
        q.setSubmittedAt(LocalDateTime.now());
        // save() не нужен — dirty checking

        // Событие уйдёт в listener ТОЛЬКО после успешного коммита
//        eventPublisher.publishEvent(new QuestionnaireSubmittedEvent(
//                q.getId(),
//                q.getUser().getId(),
//                q.getUser().getName(),
//                q.getUser().getSurname(),
//                q.getUser().getEmail(),
//                q.getData()
//        ));

        log.info("Анкета id={} отправлена специалисту", questionnaireId);
    }

    @Override
    @Transactional
    public void take(Long questionnaireId) {
        QuestionnaireEntity q = repository.findById(questionnaireId)
                .orElseThrow(() -> new NotFoundException("Анкета не найдена"));

        if (q.getStatus() != QuestionnaireStatus.SUBMITTED) {
            throw new IllegalStateException(
                    "Заявка в статусе " + q.getStatus() + ", взять в работу нельзя");
        }

        q.setStatus(QuestionnaireStatus.IN_PROGRESS);
        q.setSpecialist(CheckAuthUtil.getAuthUser());
        q.setTakenAt(LocalDateTime.now());

        log.info("Заявка id={} взята в работу специалистом id={}",
                questionnaireId, CheckAuthUtil.getAuthUser().getId());
    }

    // ==================== ОЧЕРЕДЬ ====================

    @Override
    @Transactional(readOnly = true)
    public PageResponse<QuestionnaireResponseDto> getSubmitted(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<QuestionnaireEntity> pageResult = repository
                .findByStatusOrderBySubmittedAtAsc(QuestionnaireStatus.SUBMITTED, pageable);
        return PageResponse.from(pageResult.map(QuestionnaireResponseDto::from));
    }

    /**
     * заявки, которые взял текущий специалист
     * **/
    @Override
    @Transactional(readOnly = true)
    public PageResponse<QuestionnaireResponseDto> getInProgressForSpecialist(int page, int size) {
        Long specialistId = CheckAuthUtil.getAuthUser().getId();
        Pageable pageable = PageRequest.of(page, size);

        Page<QuestionnaireEntity> pageResult = repository.findBySpecialistIdAndStatusOrderByTakenAtAsc(
                specialistId, QuestionnaireStatus.IN_PROGRESS, pageable);

        return PageResponse.from(pageResult.map(QuestionnaireResponseDto::from));
    }

    // ==================== ВСПОМОГАТЕЛЬНОЕ ====================

    private Map<String, Object> buildData(QuestionnaireCreateDto dto) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("request", dto.request());
        data.put("goals", dto.goals());
        data.put("wellbeing", dto.wellbeing());
        data.put("restrictions", dto.restrictions());
        if (dto.extra() != null) {
            data.putAll(dto.extra());
        }
        return data;
    }
}