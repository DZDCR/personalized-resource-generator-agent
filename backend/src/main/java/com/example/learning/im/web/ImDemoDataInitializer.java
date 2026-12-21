package com.example.learning.im.web;

import com.example.learning.dto.im.ConversationSummary;
import com.example.learning.im.entity.ChatConversationEntity;
import com.example.learning.im.entity.ChatMemberEntity;
import com.example.learning.profile.entity.StudentEntity;
import com.example.learning.im.repository.ChatConversationRepository;
import com.example.learning.im.repository.ChatMemberRepository;
import com.example.learning.profile.repository.StudentRepository;
import com.example.learning.im.service.ImService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 课程项目演示数据：示例群聊。
 *
 * <p>聊天账号统一来自 RBAC 账号绑定的 {@code students.id}（见
 * {@code ChatAccountInitializer}），这里不再按“用户A/B/C”覆盖已有账号的姓名。
 * 示例群聊会把当前所有已绑定的聊天账号纳入成员列表，使不同登录账号进入 /im
 * 都能直接看到并参与班级聊天。生产环境可设置 app.im.seed-demo=false 关闭。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(20)
@ConditionalOnProperty(prefix = "app.im", name = "seed-demo", havingValue = "true", matchIfMissing = true)
public class ImDemoDataInitializer implements ApplicationRunner {

    private static final String GROUP_TITLE = "示例群聊";
    private static final String LEGACY_GROUP_TITLE = "软件工程课程群";
    private static final String[] FALLBACK_NAMES = {"用户A", "用户B", "用户C"};
    private static final String[] FALLBACK_NUMBERS = {"demo-001", "demo-002", "demo-003"};

    private final StudentRepository studentRepository;
    private final ChatConversationRepository conversationRepository;
    private final ChatMemberRepository memberRepository;
    private final ImService imService;

    @Override
    public void run(ApplicationArguments args) {
        List<StudentEntity> students = new ArrayList<>(studentRepository.findAll(Sort.by("id")));
        while (students.size() < 3) {
            int index = students.size();
            StudentEntity student = new StudentEntity();
            student.setStudentNo(uniqueStudentNo(FALLBACK_NUMBERS[index]));
            student.setName(FALLBACK_NAMES[index]);
            student.setMajor("软件工程");
            student.setGrade("2026");
            students.add(studentRepository.save(student));
        }

        // RBAC 账号显示名可能来自登录账号；同步到成员与消息快照，避免聊天里仍显示旧演示名。
        for (StudentEntity student : students) {
            String name = displayName(student);
            for (ChatMemberEntity member : memberRepository.findByUserId(student.getId())) {
                if (!name.equals(member.getDisplayName())) {
                    member.setDisplayName(name);
                    memberRepository.save(member);
                }
            }
            imService.updateMessageSenderName(student.getId(), name);
        }

        StudentEntity owner = students.get(0);
        List<Long> memberIds = students.stream().map(StudentEntity::getId).toList();

        ChatConversationEntity demoGroup = conversationRepository.findAll().stream()
                .filter(c -> "GROUP".equals(c.getType()))
                .filter(c -> GROUP_TITLE.equals(c.getTitle()) || LEGACY_GROUP_TITLE.equals(c.getTitle()))
                .findFirst()
                .orElse(null);

        boolean needWelcome = false;
        if (demoGroup == null) {
            ConversationSummary group = imService.createGroup(owner.getId(), GROUP_TITLE, memberIds);
            demoGroup = conversationRepository.findById(group.id()).orElseThrow();
            needWelcome = true;
        } else if (LEGACY_GROUP_TITLE.equals(demoGroup.getTitle())) {
            // 从旧演示数据升级：改名并清空旧群历史，避免仍显示“软件工程课程群”。
            demoGroup.setTitle(GROUP_TITLE);
            conversationRepository.save(demoGroup);
            imService.resetConversationForDemo(demoGroup.getId());
            needWelcome = true;
        } else if (demoGroup.getLastSeq() == null || demoGroup.getLastSeq() == 0) {
            needWelcome = true;
        }

        // 让每个 RBAC 账号绑定的聊天身份都能在示例群聊里发言。
        ensureMembers(demoGroup.getId(), students);

        if (needWelcome) {
            imService.sendMessage(
                    demoGroup.getId(),
                    owner.getId(),
                    "welcome-" + UUID.randomUUID(),
                    "这是示例群聊，登录不同账号即可用各自的聊天身份在这里实时交流。"
            );
        }
        log.info("im demo data ready: group={} title={} members={}",
                demoGroup.getId(), demoGroup.getTitle(), memberIds);
    }

    private void ensureMembers(Long conversationId, List<StudentEntity> students) {
        for (StudentEntity student : students) {
            if (memberRepository.existsByConversationIdAndUserId(conversationId, student.getId())) {
                continue;
            }
            ChatMemberEntity member = new ChatMemberEntity();
            member.setConversationId(conversationId);
            member.setUserId(student.getId());
            member.setDisplayName(displayName(student));
            member.setRole("MEMBER");
            member.setLastReadSeq(0L);
            memberRepository.save(member);
        }
    }

    private String displayName(StudentEntity student) {
        return student.getName() == null || student.getName().isBlank()
                ? "学生" + student.getId()
                : student.getName();
    }

    private String uniqueStudentNo(String base) {
        if (studentRepository.findByStudentNo(base).isEmpty()) {
            return base;
        }
        return base + "-" + UUID.randomUUID().toString().substring(0, 6);
    }
}
