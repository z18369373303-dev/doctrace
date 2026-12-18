package com.sdmu.kb.chat;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    List<ChatMessage> findTop10BySessionIdOrderByIdDesc(String sessionId);

    List<ChatMessage> findBySessionIdOrderByIdAsc(String sessionId);

    void deleteBySessionId(String sessionId);
}
