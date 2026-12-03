alter table questionnaire_entity add specialist_id BIGINT;

alter table questionnaire_entity add status varchar(255);

alter table questionnaire_entity add submitted_at timestamp WITHOUT TIME ZONE;

alter table questionnaire_entity add taken_at timestamp WITHOUT TIME ZONE;

alter table questionnaire_entity alter COLUMN  status SET NOT NULL;

create index idx_completion_program_item on program_completion(program_item_id);

alter table questionnaire_entity add constraint FK_QUESTIONNAIRE_ENTITY_ON_SPECIALIST foreign key (specialist_id) references user_entity (id);

alter table user_entity add constraint FK_USER_ENTITY_ON_AVATAR foreign key (avatar_id) references media_entity (id);

alter table exercise drop constraint fk_exercise_video_media;

alter table user_entity drop column consent_at;

alter table user_entity alter COLUMN  gender SET NOT NULL;

create index idx_program_item_program on program_item(program_id);

create index idx_program_user on program(user_id);

create index idx_questionnaire_user on questionnaire_entity(user_id);