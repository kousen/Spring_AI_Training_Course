package com.oreilly.springaicourse;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.util.Scanner;

@Service
public class RAGService {
    private static final String GROUNDING_POLICY = """
            Answer using the retrieved course documents, not prior knowledge.
            If the documents do not support an answer, say you do not have
            enough information in the course documents to answer.
            """;

    private final ChatClient chatClient;

    public RAGService(OpenAiChatModel chatModel, VectorStore vectorStore) {
        this.chatClient = ChatClient.builder(chatModel)
                .defaultSystem(GROUNDING_POLICY)
                .defaultAdvisors(QuestionAnswerAdvisor.builder(vectorStore).build())
                .build();
    }

    public String query(String question) {
        return queryWithResponse(question).getResult().getOutput().getText();
    }

    // Independent questions: test cases never inherit answers from an earlier call.
    public ChatResponse queryWithResponse(String question) {
        return chatClient.prompt().user(question).call().chatResponse();
    }

    public static void main(String[] args) {
        // Create a Spring application instance
        var app = new SpringApplication(SpringaicourseApplication.class);

        // Use in-memory RAG by default. Add the redis profile for Lab 13.
        app.setAdditionalProfiles("rag");

        // Start the Spring application and get the application context
        ApplicationContext context = app.run(args);

        // Get the RAGService bean from the context
        RAGService ragService = context.getBean(RAGService.class);

        // Create a Scanner for user input
        Scanner scanner = new Scanner(System.in);

        System.out.println("RAG Question-Answering System");
        System.out.println("Type 'exit' to quit");
        System.out.println("------------------------------");

        // Loop to ask questions until user types 'exit'
        while (true) {
            System.out.print("\nEnter your question: ");
            String question = scanner.nextLine().trim();

            // Check if user wants to exit
            if (question.equalsIgnoreCase("exit") || question.isBlank()) {
                System.out.println("Exiting the application. Goodbye!");
                break;
            }

            try {
                // Query the RAG system and display the response
                System.out.println("\nThinking...");
                String response = ragService.query(question);
                System.out.println("\nResponse:");
                System.out.println(response);
            } catch (Exception e) {
                System.err.println("Error processing your question: " + e.getMessage());
            }
        }

        // Close the scanner
        scanner.close();

        // Exit the application
        System.exit(0);
    }
}
