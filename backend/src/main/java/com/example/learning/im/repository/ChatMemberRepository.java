package com.example.learning.im.repository;

import com.example.learning.im.entity.ChatMemberEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;



/**
 * 聊天成员 JPA 仓库，管理每个会话的成员列表。
 */
public interface ChatMemberRepository extends JpaRepository<ChatMemberEntity, Long> {

    List<ChatMemberEntity> findByConversationId(Long conversationId);

    List<ChatMemberEntity> findByUserId(Long userId);

    Optional<ChatMemberEntity> findByConversationIdAndUserId(Long conversationId, Long userId);

    boolean existsByConversationIdAndUserId(Long conversationId, Long userId);

    long countByConversationId(Long conversationId);
}
