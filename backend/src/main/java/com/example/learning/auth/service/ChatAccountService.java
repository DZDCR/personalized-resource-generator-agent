package com.example.learning.auth.service;

import com.example.learning.auth.entity.AuthUser;
import com.example.learning.auth.entity.UserStatus;
import com.example.learning.auth.repository.AuthUserRepository;
import com.example.learning.auth.security.AuthCodes;
import com.example.learning.common.BizException;
import com.example.learning.profile.entity.StudentEntity;
import com.example.learning.profile.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * RBAC 登录账号与聊天身份的唯一绑定。
 *
 * <p>聊天消息、会话成员、WebSocket 会话都使用 {@code students.id} 作为身份标识。
 * 每个 {@link AuthUser} 必须且只能对应一个学生档案，登录后聊天功能一律使用该档案，
 * 不再接受前端自行声明 studentId，因此无法在登录态内切换成其他账号。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatAccountService {

    private final AuthUserRepository userRepository;
    private final StudentRepository studentRepository;

    /**
     * 当前登录账号对应的聊天身份。
     * <p>历史账号（如内置管理员）尚未绑定时会在首次调用/启动回填时补建，
     * 保证不会出现“已登录但没有聊天账号”的状态。
     */
    @Transactional
    public long requireStudentId(Long authUserId) {
        if (authUserId == null) {
            throw new BizException(AuthCodes.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
        AuthUser user = userRepository.findById(authUserId)
                .orElseThrow(() -> new BizException(AuthCodes.UNAUTHORIZED, "登录账号不存在，请重新登录"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BizException(AuthCodes.ACCOUNT_DISABLED, "账号已被禁用，请联系管理员");
        }
        return ensureChatAccount(user).getId();
    }

    /** 启动时为所有账号补齐聊天身份，并让聊天显示名跟随 RBAC 账号显示名。 */
    @Transactional
    public void ensureAllAccounts() {
        for (AuthUser user : userRepository.findAll()) {
            ensureChatAccount(user);
        }
    }

    /**
     * 确保账号存在唯一的学生档案。已有档案会被复用，不会重复创建；
     * 档案缺失（包括历史账号 studentId 为空）时补建并回写 auth_user.student_id。
     */
    @Transactional
    public StudentEntity ensureChatAccount(AuthUser user) {
        StudentEntity student = null;
        if (user.getStudentId() != null) {
            student = studentRepository.findById(user.getStudentId()).orElse(null);
            if (student == null) {
                // 指向已删除档案的脏数据：清空后重新建立，避免聊天功能整体失败。
                user.setStudentId(null);
            }
        }
        if (student == null) {
            student = new StudentEntity();
            student.setStudentNo(uniqueStudentNo(user));
            student.setName(displayName(user));
            student = studentRepository.save(student);
            user.setStudentId(student.getId());
            userRepository.save(user);
            log.info("为认证账号 {} 绑定聊天账号 studentId={}", user.getUsername(), student.getId());
        } else {
            String name = displayName(user);
            if (!name.equals(student.getName())) {
                student.setName(name);
                studentRepository.save(student);
            }
        }
        return student;
    }

    private String uniqueStudentNo(AuthUser user) {
        String base = "u-" + user.getId();
        if (studentRepository.findByStudentNo(base).isEmpty()) {
            return base;
        }
        return base + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private String displayName(AuthUser user) {
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) {
            return user.getDisplayName();
        }
        return user.getUsername();
    }
}
