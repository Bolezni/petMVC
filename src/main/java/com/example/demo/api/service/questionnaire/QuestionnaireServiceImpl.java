package com.example.demo.api.service.questionnaire;

import com.example.demo.api.dto.PageResponse;
import com.example.demo.api.dto.QuestionnaireCreateDto;
import com.example.demo.api.dto.QuestionnaireResponseDto;
import com.example.demo.api.dto.UserListItemDto;
import com.example.demo.api.exception.exeptions.NotFoundException;
import com.example.demo.api.notify.TelegramNotifier;
import com.example.demo.api.security.CheckAuthUtil;
import com.example.demo.store.entities.QuestionnaireEntity;
import com.example.demo.store.entities.QuestionnaireStatus;
import com.example.demo.store.entities.Roles;
import com.example.demo.store.entities.UserEntity;
import com.example.demo.store.repo.QuestionnaireRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.AccessDeniedException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class QuestionnaireServiceImpl implements QuestionnaireService {

    private final QuestionnaireRepository repository;

    private final TelegramNotifier telegramNotifier;

    private static final int TG_MAX_LEN = 4096;
    private static final int BODY_MAX_LEN = 3500;
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void createQuestionnaire(QuestionnaireCreateDto dto) {
        UserEntity user = CheckAuthUtil.getAuthUser();

        QuestionnaireEntity questionnaire = QuestionnaireEntity.builder()
                .user(user)
                .schemaVersion(dto.schemaVersion())
                .data(buildData(dto))
                .build();

        repository.save(questionnaire);

        // специалист должен узнать о новой анкете, иначе цикл не замкнётся
        try {
            repository.findFirstByUserIdAndStatusInOrderByCreatedAtDesc(
                            user.getId(), List.of(QuestionnaireStatus.IN_PROGRESS))
                    .ifPresent(q -> {
                        q.setStatus(QuestionnaireStatus.DONE);
                        repository.save(q);
                    });
            telegramNotifier.notifySpecialist(buildNotification(user, dto));
        } catch (RuntimeException ex) {
            log.warn("Уведомление об анкете не отправлено: {}", ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    @Override
    public QuestionnaireResponseDto getQuestionnaireByUserId(Long userId) {
        QuestionnaireEntity questionnaire = repository.findFirstByUserIdOrderByCreatedAtDesc(userId)
                .orElseThrow(() -> new NotFoundException("Анкета не найдена"));

        return new QuestionnaireResponseDto(
                questionnaire.getId(),
                questionnaire.getUser().getId(),
                questionnaire.getSchemaVersion(),
                questionnaire.getData(),
                questionnaire.getCreatedAt(),
                questionnaire.getStatus().name()
        );
    }

    @Transactional(readOnly = true)
    @Override
    public QuestionnaireResponseDto getMyQuestionnaire() {
        return getQuestionnaireByUserId(CheckAuthUtil.getAuthUser().getId());
    }

    //TODO: Сделать тесты
    @Transactional(readOnly = true)
    @Override
    public PageResponse<UserListItemDto> getUsersWithQuestionnaire(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return PageResponse.from(
                repository.findUsersWithQuestionnaire(Roles.USER, pageable)
        );
    }

    @Override
    public void submit(Long questionnaireId) throws AccessDeniedException {
        QuestionnaireEntity q = repository.findById(questionnaireId)
                .orElseThrow(() -> new NotFoundException("Анкета не найдена"));
        // проверяем, что это анкета текущего пользователя
        if (!q.getUser().getId().equals(CheckAuthUtil.getAuthUser().getId())) {
            throw new AccessDeniedException("Чужая анкета");
        }
        if (q.getStatus() != QuestionnaireStatus.DRAFT) {
            throw new IllegalStateException("Анкета уже отправлена");
        }
        q.setStatus(QuestionnaireStatus.SUBMITTED);
        q.setSubmittedAt(LocalDateTime.now());
        // уведомляем специалиста именно сейчас
        try {
            telegramNotifier.notifySpecialist(buildNotification(q.getUser(), q.getData()));
        } catch (RuntimeException ex) {
            log.warn("Уведомление не отправлено: {}", ex.getMessage());
        }
    }

    @Override
    @Transactional
    public void take(Long questionnaireId) {
        QuestionnaireEntity q = repository.findById(questionnaireId)
                .orElseThrow(() -> new NotFoundException("Анкета не найдена"));
        if (q.getStatus() != QuestionnaireStatus.SUBMITTED) {
            throw new IllegalStateException("Заявка уже взята или не отправлена");
        }
        q.setStatus(QuestionnaireStatus.IN_PROGRESS);
        q.setSpecialist(CheckAuthUtil.getAuthUser());
        q.setTakenAt(LocalDateTime.now());
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<QuestionnaireResponseDto> getSubmitted(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        var list = repository.findByStatusOrderBySubmittedAtAsc(QuestionnaireStatus.SUBMITTED, pageable);
        return PageResponse.from((org.springframework.data.domain.Page<QuestionnaireResponseDto>) list.stream().map(QuestionnaireResponseDto::from));
    }


    @Override
    @Transactional(readOnly = true)
    public PageResponse<QuestionnaireResponseDto> getInProgressForSpecialist(int page, int size) {
        Long specialistId = CheckAuthUtil.getAuthUser().getId();
        Pageable pageable = PageRequest.of(page, size);
        var list = repository.findBySpecialistIdAndStatusOrderByTakenAtAsc(
                specialistId, QuestionnaireStatus.IN_PROGRESS, pageable);
        return PageResponse.from((org.springframework.data.domain.Page<QuestionnaireResponseDto>) list.stream().map(QuestionnaireResponseDto::from));

    }

    private String buildNotification(UserEntity user, Map<String, Object> data) {
        StringBuilder sb = new StringBuilder();

        sb.append("<b>Новая заявка на программу</b>\n\n");
        sb.append("Пользователь: ").append(escapeHtml(fullName(user))).append("\n");
        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            sb.append("Email: ").append(escapeHtml(user.getEmail())).append("\n");
        }
        sb.append("\n<b>Анкета:</b>\n");

        if (data == null || data.isEmpty()) {
            sb.append("<i>(пусто)</i>");
        } else {
            try {
                String pretty = JSON.writerWithDefaultPrettyPrinter().writeValueAsString(data);
                sb.append("<pre>").append(escapeHtml(truncate(pretty, BODY_MAX_LEN))).append("</pre>");
            } catch (RuntimeException e) {
                sb.append("<i>(не удалось сериализовать анкету)</i>");
            }
        }

        return truncate(sb.toString(), TG_MAX_LEN);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }


    private static String fullName(UserEntity user) {
        String n = user.getName() == null ? "" : user.getName();
        String s = user.getSurname() == null ? "" : user.getSurname();
        String full = (n + " " + s).trim();
        return full.isEmpty() ? "—" : full;
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }


    private String buildNotification(UserEntity user, QuestionnaireCreateDto dto) {
        String request = dto.request() == null ? "" : dto.request();
        if (request.length() > 300) {
            request = request.substring(0, 300) + "…";
        }

        return "Новая анкета\n"
                + "Пользователь: " + user.getEmail() + "\n"
                + "Запрос: " + request + "\n"
                + "Открыть: " + telegramNotifier.pageUrl("/specialist/users/" + user.getId());
    }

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
