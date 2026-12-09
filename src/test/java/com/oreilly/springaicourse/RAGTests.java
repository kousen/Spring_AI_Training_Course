package com.oreilly.springaicourse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("rag")
@EnabledIfEnvironmentVariable(named = "OPENAI_API_KEY", matches = ".+")
public class RAGTests {
    private static final boolean RUN_RAG_EVALUATION =
            Boolean.parseBoolean(System.getenv().getOrDefault("RUN_RAG_EVALUATION_TESTS", "false"));

    @Autowired
    private RAGService ragService;
    
    @Autowired
    private OpenAiChatModel openAiModel;
    
    // For info, see the documentation:
    // https://docs.spring.io/spring-ai/reference/api/testing.html#_relevancy_evaluator
    private RelevancyEvaluator relevancyEvaluator;
    
    @BeforeEach
    void setUp() {
        if (RUN_RAG_EVALUATION) {
            // Create RelevancyEvaluator for testing RAG response quality
            relevancyEvaluator = new RelevancyEvaluator(ChatClient.builder(openAiModel));
        }
    }
    
    /**
     * Helper method to evaluate if a response is relevant using Spring AI's RelevancyEvaluator
     */
    private void evaluateRelevancy(String question, ChatResponse chatResponse) {
        if (!RUN_RAG_EVALUATION) {
            System.out.println("Skipping AI relevancy evaluation; set RUN_RAG_EVALUATION_TESTS=true to enable it.");
            return;
        }

        var evaluationRequest = new EvaluationRequest(
            question,
            chatResponse.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS),
            chatResponse.getResult().getOutput().getText()
        );
        
        EvaluationResponse evaluationResponse = relevancyEvaluator.evaluate(evaluationRequest);
        assertTrue(evaluationResponse.isPass(), 
            "Response should be relevant to the question. Evaluation details: " + evaluationResponse);
    }

    @Test
    void ragFromCourseVersionInfo() {
        String question = "Which Spring Boot and Spring AI versions does this course use, and why?";
        ChatResponse chatResponse = ragService.queryWithResponse(question);
        String response = chatResponse.getResult().getOutput().getText();

        System.out.println("RAG Response about course versions:");
        System.out.println(response);

        assertNotNull(response);
        assertFalse(response.isBlank());
        
        List<Document> documents =
                chatResponse.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
        assertNotNull(documents, "The RAG advisor should report retrieved documents");
        assertTrue(documents.stream().anyMatch(document ->
                        "spring-ai-course.md".equals(document.getMetadata().get("filename"))),
                "The course version question should retrieve spring-ai-course.md");
        assertTrue(response.contains("4.2") && response.contains("2.1"),
                "Expected the course's Boot 4.2 and Spring AI 2.1 versions: " + response);

        // Use Spring AI's RelevancyEvaluator to validate response quality
        evaluateRelevancy(question, chatResponse);
    }

    @Test
    void ragFromFutureOfJobsInfo() {
        // Query about the World Economic Forum report
        String question = """
                What are the most transformative technology trends expected to
                reshape global labor markets by 2030, and how does AI rank among them?
                """;
        ChatResponse chatResponse = ragService.queryWithResponse(question);
        String response = chatResponse.getResult().getOutput().getText();

        System.out.println("\nRAG Response about WEF Report:");
        System.out.println(response);

        assertNotNull(response);
        assertFalse(response.isBlank());
        
        // Use Spring AI's RelevancyEvaluator to validate response quality
        evaluateRelevancy(question, chatResponse);
    }

    @Test
    void outOfScopeQuery() {
        String outOfScopeQuestion = "What is the orbital period of Neptune?";
        String outOfScopeResponse = ragService.query(outOfScopeQuestion);

        System.out.println("\nOut of scope RAG Response:");
        System.out.println(outOfScopeResponse);

        assertNotNull(outOfScopeResponse);
        if (!RUN_RAG_EVALUATION) {
            System.out.println("Skipping AI out-of-scope evaluation; set RUN_RAG_EVALUATION_TESTS=true to enable it.");
            return;
        }

        // Create a separate ChatClient for evaluating responses
        ChatClient evaluatorClient = ChatClient.create(openAiModel);
        
        // Use AI to evaluate if the response properly indicates lack of knowledge
        String evaluationPrompt = String.format("""
            Does the following response properly indicate that the system doesn't have enough
            information to answer the question, or that the question is outside its knowledge base?
            
            Response to evaluate: "%s"
            
            Answer with only "true" or "false".
            """, outOfScopeResponse.replace("\"", "\\\""));
            
        String evaluation = evaluatorClient.prompt(evaluationPrompt).call().content();

        assertNotNull(evaluation);
        assertTrue(
            "true".equalsIgnoreCase(evaluation.strip()),
            "AI evaluation failed - Response should indicate lack of information. " +
            "Evaluation: " + evaluation + ", Original response: " + outOfScopeResponse
        );
    }

    @Test
    void domainSpecificQuery() {
        String question = "According to the course notes, who had stronger cultural momentum in the Kendrick Lamar and Drake feud?";
        ChatResponse chatResponse = ragService.queryWithResponse(question);
        String response = chatResponse.getResult().getOutput().getText();

        System.out.println("\nRAG Response about Rap Beef:");
        System.out.println(response);

        assertNotNull(response);
        assertFalse(response.isBlank());
        
        // Use Spring AI's RelevancyEvaluator to validate response quality
        evaluateRelevancy(question, chatResponse);
    }
}
