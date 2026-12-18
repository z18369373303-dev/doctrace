package com.sdmu.kb.knowledgebase;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateKbRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 500) String description,
        KnowledgeBase.Scope scope,
        @Size(max = 120) String courseName
) {}
