package com.playflow.insights;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GeminiInsightsServiceTest {
    @Test
    void usesLocalFallbackWhenGeminiIsNotConfigured() {
        GeminiInsightsService service = new GeminiInsightsService("", "unused", new ObjectMapper());

        assertEquals("Food & Dining", service.classify("Dinner with friends"));
        assertEquals("Travel", service.classify("Train ticket"));
        assertEquals("Transfers", service.classify("Personal payment"));
        assertEquals("Stay within your plan", service.suggestion("ignored", "Stay within your plan"));
    }
}
