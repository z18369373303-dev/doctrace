package com.sdmu.kb.chat;

import com.sdmu.kb.auth.AuthContext;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.ApiResponse;
import com.sdmu.kb.dto.AskRequest;
import com.sdmu.kb.dto.AskResponse;
import com.sdmu.kb.dto.MessageView;
import com.sdmu.kb.dto.QuotaView;
import com.sdmu.kb.dto.SessionView;
import com.sdmu.kb.config.RateLimit;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 智能问答接口。
 */
@Slf4j
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    @PostMapping("/ask")
    @RateLimit(key = "chat.ask", windowSeconds = 60, limit = 30)
    public ApiResponse<AskResponse> ask(@Valid @RequestBody AskRequest request, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        return ApiResponse.ok(chatService.ask(user, request));
    }

    /**
     * 流式问答端点 (SSE)：逐 token 推送回答，最后推一条 [DONE] 结束帧。
     *
     *   POST /api/chat/ask-stream
     *   Content-Type: application/json
     *   Accept: text/event-stream
     *
     * 返回格式：
     *   data: <token>         ← 每个 token 一条
     *   data: [DONE]          ← 结束帧
     */
    @PostMapping(value = "/ask-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(key = "chat.ask", windowSeconds = 60, limit = 30)
    public SseEmitter askStream(@Valid @RequestBody AskRequest request, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        SseEmitter emitter = new SseEmitter(120_000L); // 120 秒超时
        emitter.onTimeout(() -> log.warn("SSE 超时"));
        emitter.onError(err -> log.warn("SSE 错误：{}", err.getMessage()));

        CompletableFuture.runAsync(() -> {
            try {
                chatService.askStream(user, request,
                        // tokenSink：每个 token 到达就推送
                        token -> {
                            try {
                                emitter.send(SseEmitter.event().data(token));
                            } catch (Exception ignore) {
                                // emitter 可能已被客户端断开
                            }
                        },
                        // onDone：完整回答到达（answerText, jsonSources）
                        (answer, jsonSources) -> {
                            try {
                                emitter.send(SseEmitter.event().data("[DONE]"));
                                emitter.complete();
                            } catch (Exception ignore) {
                            }
                        },
                        // onError
                        err -> emitter.completeWithError(err)
                );
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        });

        return emitter;
    }

    @GetMapping("/sessions")
    public ApiResponse<List<SessionView>> sessions(HttpSession session) {
        return ApiResponse.ok(chatService.sessions(AuthContext.require(session)));
    }

    @GetMapping("/sessions/{id}/messages")
    public ApiResponse<List<MessageView>> messages(@PathVariable String id, HttpSession session) {
        return ApiResponse.ok(chatService.messages(AuthContext.require(session), id));
    }

    @GetMapping("/quota")
    public ApiResponse<QuotaView> quota(HttpSession session) {
        return ApiResponse.ok(chatService.quota(AuthContext.require(session)));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(HttpSession session) {
        LoginUser user = AuthContext.require(session);
        byte[] content = chatService.exportCsv(user);
        String filename = URLEncoder.encode("问答记录_" + user.loginId() + "_" + LocalDate.now() + ".csv",
                StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(content);
    }
}
