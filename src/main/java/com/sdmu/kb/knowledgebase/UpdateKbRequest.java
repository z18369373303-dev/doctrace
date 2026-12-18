package com.sdmu.kb.knowledgebase;

import jakarta.validation.constraints.Size;

public record UpdateKbRequest(
        @Size(max = 120) String name,
        @Size(max = 500) String description,
        @Size(max = 120) String courseName
) {}
