package com.sdmu.kb.knowledgebase;

import jakarta.validation.constraints.NotNull;

public record AddMemberRequest(
        @NotNull Long userId,
        KbPermission.Role role
) {}
