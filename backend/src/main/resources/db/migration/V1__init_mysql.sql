-- MySQL 8.0 schema for personalized-resource-generator-agent
-- Generated from JPA entities; Flyway migration V1.


    create table assessments (
        score_total float(53),
        created_at datetime(6),
        id bigint not null auto_increment,
        student_id bigint not null,
        period varchar(16),
        report_json longtext,
        primary key (id)
    ) engine=InnoDB;

    create table auth_audit_log (
        success bit not null,
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        user_id bigint,
        event_type varchar(64) not null,
        ip varchar(64),
        username varchar(64),
        detail varchar(1000),
        user_agent varchar(255),
        primary key (id)
    ) engine=InnoDB;

    create table auth_constraint (
        enabled bit not null,
        max_roles integer not null,
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        updated_at datetime(6) not null,
        code varchar(64) not null,
        name varchar(64) not null,
        description varchar(255),
        type enum ('DSD','SSD') not null,
        primary key (id)
    ) engine=InnoDB;

    create table auth_constraint_role (
        constraint_id bigint not null,
        id bigint not null auto_increment,
        role_id bigint not null,
        primary key (id)
    ) engine=InnoDB;

    create table auth_identity (
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        user_id bigint not null,
        provider varchar(32) not null,
        subject varchar(128) not null,
        primary key (id)
    ) engine=InnoDB;

    create table auth_permission (
        built_in bit not null,
        sort_order integer not null,
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        parent_id bigint,
        name varchar(64) not null,
        code varchar(128) not null,
        description varchar(255),
        type enum ('API','BUTTON','MENU') not null,
        primary key (id)
    ) engine=InnoDB;

    create table auth_refresh_token (
        revoked bit not null,
        token_version integer not null,
        created_at datetime(6) not null,
        expires_at datetime(6) not null,
        id bigint not null auto_increment,
        user_id bigint not null,
        ip varchar(64),
        token_hash varchar(64) not null,
        active_role_codes varchar(1024),
        user_agent varchar(255),
        primary key (id)
    ) engine=InnoDB;

    create table auth_role (
        built_in bit not null,
        max_members integer,
        sort_order integer not null,
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        parent_id bigint,
        required_role_id bigint,
        updated_at datetime(6) not null,
        code varchar(64) not null,
        name varchar(64) not null,
        description varchar(255),
        primary key (id)
    ) engine=InnoDB;

    create table auth_role_closure (
        depth integer not null,
        ancestor_id bigint not null,
        descendant_id bigint not null,
        id bigint not null auto_increment,
        primary key (id)
    ) engine=InnoDB;

    create table auth_role_permission (
        id bigint not null auto_increment,
        permission_id bigint not null,
        role_id bigint not null,
        primary key (id)
    ) engine=InnoDB;

    create table auth_user (
        failed_attempts integer not null,
        password_iterations integer not null,
        token_version integer not null,
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        last_login_at datetime(6),
        locked_until datetime(6),
        updated_at datetime(6) not null,
        password_algo varchar(32) not null,
        phone varchar(32),
        display_name varchar(64),
        last_login_ip varchar(64),
        password_salt varchar(64) not null,
        username varchar(64) not null,
        email varchar(128),
        password_hash varchar(128) not null,
        status enum ('ACTIVE','DISABLED') not null,
        primary key (id)
    ) engine=InnoDB;

    create table auth_user_role (
        granted_at datetime(6) not null,
        id bigint not null auto_increment,
        role_id bigint not null,
        user_id bigint not null,
        granted_by varchar(64),
        primary key (id)
    ) engine=InnoDB;

    create table chat_conversations (
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        last_message_at datetime(6),
        last_seq bigint not null,
        owner_id bigint not null,
        updated_at datetime(6) not null,
        conversation_type varchar(16) not null,
        title varchar(128),
        last_message_preview varchar(256),
        primary key (id)
    ) engine=InnoDB;

    create table chat_members (
        conversation_id bigint not null,
        id bigint not null auto_increment,
        joined_at datetime(6) not null,
        last_read_seq bigint not null,
        updated_at datetime(6) not null,
        user_id bigint not null,
        member_role varchar(16) not null,
        display_name varchar(64) not null,
        primary key (id)
    ) engine=InnoDB;

    create table chat_messages (
        conversation_id bigint not null,
        created_at datetime(6) not null,
        id bigint not null auto_increment,
        sender_id bigint not null,
        seq bigint not null,
        message_type varchar(16) not null,
        client_msg_id varchar(64) not null,
        sender_name varchar(64) not null,
        content varchar(4000) not null,
        primary key (id)
    ) engine=InnoDB;

    create table learning_events (
        created_at datetime(6),
        id bigint not null auto_increment,
        student_id bigint not null,
        event_type varchar(64),
        payload_json longtext,
        primary key (id)
    ) engine=InnoDB;

    create table learning_paths (
        plan_version integer,
        created_at datetime(6),
        id bigint not null auto_increment,
        student_id bigint not null,
        updated_at datetime(6),
        status varchar(32),
        target_topic varchar(128),
        plan_json longtext,
        primary key (id)
    ) engine=InnoDB;

    create table path_nodes (
        order_index integer,
        score float(53),
        finished_at datetime(6),
        id bigint not null auto_increment,
        path_id bigint not null,
        started_at datetime(6),
        topic varchar(128),
        resource_ids longtext,
        status enum ('AVAILABLE','DONE','LOCKED'),
        primary key (id)
    ) engine=InnoDB;

    create table quiz_records (
        duration_sec integer,
        score float(53),
        created_at datetime(6),
        id bigint not null auto_increment,
        resource_id bigint,
        student_id bigint not null,
        topic varchar(128),
        answers_json longtext,
        primary key (id)
    ) engine=InnoDB;

    create table resources (
        created_at datetime(6),
        id bigint not null auto_increment,
        student_id bigint,
        difficulty varchar(16),
        topic varchar(128) not null,
        task_id varchar(255),
        vector_id varchar(255),
        content_json longtext,
        meta_json longtext,
        type enum ('CODE','DOC','MINDMAP','QUIZ','READING','VIDEO_SCRIPT') not null,
        primary key (id)
    ) engine=InnoDB;

    create table student_profiles (
        confidence float(53),
        version integer,
        created_at datetime(6),
        id bigint not null auto_increment,
        student_id bigint not null,
        profile_json longtext,
        primary key (id)
    ) engine=InnoDB;

    create table students (
        created_at datetime(6),
        id bigint not null auto_increment,
        updated_at datetime(6),
        grade varchar(32),
        name varchar(64),
        student_no varchar(64) not null,
        major varchar(128),
        primary key (id)
    ) engine=InnoDB;

    create table tutor_sessions (
        resolved bit,
        created_at datetime(6),
        id bigint not null auto_increment,
        student_id bigint not null,
        updated_at datetime(6),
        messages_json longtext,
        primary key (id)
    ) engine=InnoDB;

    create index idx_auth_audit_created 
       on auth_audit_log (created_at);

    create index idx_auth_audit_user 
       on auth_audit_log (user_id);

    alter table auth_constraint 
       add constraint uk_auth_constraint_code unique (code);

    alter table auth_constraint_role 
       add constraint uk_auth_constraint_role unique (constraint_id, role_id);

    alter table auth_identity 
       add constraint uk_auth_identity unique (provider, subject);

    alter table auth_permission 
       add constraint uk_auth_permission_code unique (code);

    create index idx_auth_refresh_user 
       on auth_refresh_token (user_id);

    alter table auth_refresh_token 
       add constraint UKguf0204l9e7p3x4cjwyprkhuc unique (token_hash);

    alter table auth_role 
       add constraint uk_auth_role_code unique (code);

    create index idx_auth_closure_descendant 
       on auth_role_closure (descendant_id);

    alter table auth_role_closure 
       add constraint uk_auth_role_closure unique (ancestor_id, descendant_id);

    alter table auth_role_permission 
       add constraint uk_auth_role_permission unique (role_id, permission_id);

    create index idx_auth_user_email 
       on auth_user (email);

    create index idx_auth_user_phone 
       on auth_user (phone);

    alter table auth_user 
       add constraint UKku77d0yw2eqklxynf8py22kx9 unique (phone);

    alter table auth_user 
       add constraint UKt1iph3dfc25ukwcl9xemtnojn unique (username);

    alter table auth_user 
       add constraint UKklvc3dss72qnlrjp2bai055mw unique (email);

    alter table auth_user_role 
       add constraint uk_auth_user_role unique (user_id, role_id);

    create index idx_chat_conv_updated 
       on chat_conversations (updated_at);

    create index idx_chat_member_user 
       on chat_members (user_id);

    create index idx_chat_member_conv 
       on chat_members (conversation_id);

    alter table chat_members 
       add constraint uk_chat_member unique (conversation_id, user_id);

    create index idx_chat_msg_conv_seq 
       on chat_messages (conversation_id, seq);

    create index idx_chat_msg_conv_created 
       on chat_messages (conversation_id, created_at);

    alter table chat_messages 
       add constraint uk_chat_msg_seq unique (conversation_id, seq);

    alter table chat_messages 
       add constraint uk_chat_msg_client unique (sender_id, client_msg_id);

    alter table students 
       add constraint UK7ueclymalke6m5pt1q77qt6b1 unique (student_no);

