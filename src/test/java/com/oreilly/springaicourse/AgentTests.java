package com.oreilly.springaicourse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capstone (Lab 16): an "agent" is not a new API -- it is the pieces you have
 * already built, composed: a model in a loop (ToolCallingAdvisor, auto-registered
 * by ChatClient in Spring AI 2.0), tools it can call, and memory across turns.
 *
 * The model plans the tool sequence itself: nothing in this test tells it to
 * call the date tool before the calculator.
 */
@SuppressWarnings("unused")
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "OPENAI_API_KEY", matches = ".+")
class AgentTests {

    static final String PLAN_PROMPT = """
            I'm investing $10,000 today at 5 percent annual interest,
            compounded monthly. What will it be worth 10 years from
            today? Use your tools for the date and the calculation,
            and state the final amount and target date.""";
    static final String FOLLOW_UP = "How much of that final amount is interest rather than principal?";

    @Autowired
    private ChatClient.Builder chatClient;

    static ChatClient capstone(ChatClient.Builder builder) {
        var sessions = DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
        return builder.clone()
                .defaultTools(new DateTimeTools(), new CalculatorService())
                .defaultAdvisors(SessionAdvisors.builder(sessions).build())
                .build();
    }

    @Test
    void multiStepPlanningWithMemory() {
        String sessionId = "college-fund";
        ChatClient agent = capstone(chatClient);

        String plan = agent.prompt()
                .advisors(SessionAdvisors.session(sessionId))
                .user(PLAN_PROMPT)
                .call()
                .content();
        System.out.println(plan);
        assertNotNull(plan);
        // Live answer smoke check, not proof of tool execution.
        // 10k at 5% compounded monthly for 10 years ~= $16,470
        assertTrue(plan.contains("16,4") || plan.contains("16.4") || plan.contains("164"),
                "Expected ~$16,470 in: " + plan);

        // Step 2: memory makes it conversational -- no restating the problem
        String followUp = agent.prompt()
                .advisors(SessionAdvisors.session(sessionId))
                .user(FOLLOW_UP)
                .call()
                .content();
        System.out.println(followUp);
        assertNotNull(followUp);
        assertTrue(followUp.contains("6,4") || followUp.contains("6.4") || followUp.contains("64"),
                "Expected ~$6,470 of interest in: " + followUp);
    }
}
