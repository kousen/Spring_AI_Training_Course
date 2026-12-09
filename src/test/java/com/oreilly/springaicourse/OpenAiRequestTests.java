package com.oreilly.springaicourse;

import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.document.Document;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.image.ImagePrompt;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.ai.openai.OpenAiImageModel;
import org.springframework.ai.openai.OpenAiImageOptions;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class OpenAiRequestTests {

    private static final Queue<JSONObject> REQUESTS = new ConcurrentLinkedQueue<>();
    private static HttpServer server;
    private static volatile String transcriptionRequest;
    private static volatile JSONObject imageRequest;

    @DynamicPropertySource
    static void openAiEndpoint(DynamicPropertyRegistry registry) {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                try (exchange) {
                    var request = new JSONObject(new String(exchange.getRequestBody().readAllBytes(),
                            StandardCharsets.UTF_8));
                    REQUESTS.add(request);
                    var messages = request.getJSONArray("messages");
                    var last = messages.getJSONObject(messages.length() - 1);
                    String userPrompt = "";
                    for (int i = messages.length() - 1; i >= 0; i--) {
                        var turn = messages.getJSONObject(i);
                        if ("user".equals(turn.getString("role"))) {
                            userPrompt = turn.getString("content");
                            break;
                        }
                    }
                    var message = switch (userPrompt) {
                        case AgentTests.PLAN_PROMPT -> switch (last.optString("tool_call_id")) {
                            case "call_date" -> toolCall("call_calc", "calculateCompoundInterest",
                                    """
                                    {"principal":10000,"annualRate":5,"years":10,"compoundingFrequency":12}
                                    """.strip());
                            case "call_calc" -> assistant("The final amount is $16,470.09.");
                            default -> toolCall("call_date", "getCurrentDateTime", "{}");
                        };
                        case AgentTests.FOLLOW_UP -> assistant("Interest is $6,470.09.");
                        default -> request.has("tools") && !"tool".equals(last.getString("role"))
                                ? toolCall("call_fixture", "courseCode", "{}")
                                : assistant("tool".equals(last.getString("role"))
                                        ? "The course code is SPRING." : "Hello.");
                    };
                    respond(exchange, """
                            {"id":"chatcmpl-fixture","object":"chat.completion","created":1,"model":"gpt-6-luna",
                            "choices":[{"index":0,"finish_reason":"%s","message":%s}],
                            "usage":{"prompt_tokens":8,"completion_tokens":4,"total_tokens":12}}
                            """.formatted(message.has("tool_calls") ? "tool_calls" : "stop", message));
                }
            });
            server.createContext("/v1/audio/transcriptions", exchange -> {
                try (exchange) {
                    transcriptionRequest = new String(exchange.getRequestBody().readAllBytes(),
                            StandardCharsets.ISO_8859_1);
                    respond(exchange, "{\"text\":\"Fixture transcript.\"}");
                }
            });
            server.createContext("/v1/images/generations", exchange -> {
                try (exchange) {
                    imageRequest = new JSONObject(new String(exchange.getRequestBody().readAllBytes(),
                            StandardCharsets.UTF_8));
                    respond(exchange, "{\"created\":1,\"data\":[{\"b64_json\":\"Zml4dHVyZQ==\"}]}");
                }
            });
            server.start();
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        registry.add("spring.ai.openai.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        registry.add("spring.ai.openai.api-key", () -> "fixture-key");
    }

    private static JSONObject assistant(String content) {
        return new JSONObject().put("role", "assistant").put("content", content);
    }

    private static JSONObject toolCall(String id, String name, String arguments) {
        var function = new JSONObject().put("name", name).put("arguments", arguments);
        var call = new JSONObject().put("id", id).put("type", "function").put("function", function);
        return new JSONObject().put("role", "assistant").put("content", JSONObject.NULL)
                .put("tool_calls", new JSONArray().put(call));
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Autowired
    private ChatClient.Builder chatClient;

    @Test
    void configuredModelWorksForPlainChatAndTheCompleteToolRoundTrip() {
        var client = chatClient.build();
        assertEquals("Hello.", client.prompt().user("Hello").call().content());
        var plain = nextRequest();
        assertFalse(plain.has("tools"));

        assertEquals("The course code is SPRING.", client.prompt().user("What is the course code?")
                .tools(new CourseCode()).call().content());
        var toolRequest = nextRequest();
        assertEquals("courseCode", toolRequest.getJSONArray("tools").getJSONObject(0)
                .getJSONObject("function").getString("name"));
        var continuation = nextRequest();
        var messages = continuation.getJSONArray("messages");
        var toolResult = messages.getJSONObject(messages.length() - 1);
        assertEquals("tool", toolResult.getString("role"));
        assertEquals("call_fixture", toolResult.getString("tool_call_id"));
        assertTrue(toolResult.getString("content").contains("SPRING"));
        assertTrue(REQUESTS.isEmpty());
    }

    @Test
    void sessionMemoryIncludesEarlierTurnsOnlyInTheSameSession() {
        var sessions = DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
        var client = chatClient.clone()
                .defaultAdvisors(SessionAdvisors.builder(sessions).build())
                .build();

        client.prompt().user("My favorite color is turquoise.")
                .advisors(SessionAdvisors.session("color-a")).call().content();
        nextRequest();

        client.prompt().user("What is my favorite color?")
                .advisors(SessionAdvisors.session("color-a")).call().content();
        assertTrue(nextRequest().getJSONArray("messages").toString().contains("turquoise"));

        client.prompt().user("What is my favorite color?")
                .advisors(SessionAdvisors.session("color-b")).call().content();
        assertFalse(nextRequest().getJSONArray("messages").toString().contains("turquoise"));
    }

    @Test
    void capstoneExecutesTheScriptedToolSequenceAndRemembersItsAnswer() {
        var client = AgentTests.capstone(chatClient);
        var session = SessionAdvisors.session("capstone-fixture");

        assertEquals("The final amount is $16,470.09.", client.prompt()
                .advisors(session).user(AgentTests.PLAN_PROMPT).call().content());

        var initial = nextRequest().getJSONArray("tools").toString();
        assertTrue(initial.contains("getCurrentDateTime"));
        assertTrue(initial.contains("calculateCompoundInterest"));

        var date = lastToolResult(nextRequest(), "call_date", "getCurrentDateTime");
        assertDoesNotThrow(() -> ZonedDateTime.parse(new JSONArray("[" + date + "]").getString(0)));

        var calculation = new JSONObject(lastToolResult(nextRequest(), "call_calc",
                "calculateCompoundInterest"));
        assertEquals(16470.09, calculation.getDouble("finalAmount"), 0.01);
        assertEquals(6470.09, calculation.getDouble("totalInterest"), 0.01);

        assertEquals("Interest is $6,470.09.", client.prompt().advisors(session)
                .user(AgentTests.FOLLOW_UP).call().content());
        var followUp = nextRequest().getJSONArray("messages");
        assertTrue(java.util.stream.IntStream.range(0, followUp.length()).mapToObj(followUp::getJSONObject)
                .anyMatch(turn -> "assistant".equals(turn.optString("role"))
                        && "The final amount is $16,470.09.".equals(turn.optString("content"))));
        assertTrue(REQUESTS.isEmpty());
    }

    private static String lastToolResult(JSONObject request, String id, String name) {
        var messages = request.getJSONArray("messages");
        var call = messages.getJSONObject(messages.length() - 2)
                .getJSONArray("tool_calls").getJSONObject(0);
        var result = messages.getJSONObject(messages.length() - 1);
        assertEquals(id, call.getString("id"));
        assertEquals(name, call.getJSONObject("function").getString("name"));
        assertEquals("tool", result.getString("role"));
        assertEquals(id, result.getString("tool_call_id"));
        return result.getString("content");
    }

    @Test
    void lab12LoaderChunksAllThreeLocalFixtures(@Autowired AppConfig config) throws Exception {
        var store = mock(VectorStore.class);
        doAnswer(invocation -> {
            List<Document> chunks = invocation.getArgument(0);
            var filenames = chunks.stream().map(doc -> doc.getMetadata().get("filename"))
                    .collect(java.util.stream.Collectors.toSet());
            assertEquals(java.util.Set.of("spring-ai-course.md", "future-of-jobs-summary.md",
                    "kendrick-drake-summary.md"), filenames);
            assertTrue(chunks.stream().anyMatch(doc -> doc.getText().contains("Spring Boot 4.2")));
            return null;
        }).when(store).add(any());
        config.loadVectorStore(store).run(null);
        verify(store).add(any());
    }

    @Test
    void ragUsesRetrievedTextAndKeepsUnrelatedQuestionsIndependent(@Autowired OpenAiChatModel model) {
        var store = mock(VectorStore.class);
        var courseDoc = new Document("The course uses Spring Boot 4.2 and Spring AI 2.1.",
                Map.of("filename", "spring-ai-course.md"));
        when(store.similaritySearch(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return request.getQuery().contains("course versions") ? List.of(courseDoc) : List.of();
        });
        var rag = new RAGService(model, store);

        var answerable = rag.queryWithResponse("What are the course versions?");
        var answerableMessages = nextRequest().getJSONArray("messages").toString();
        assertTrue(answerableMessages.contains(courseDoc.getText()));
        assertEquals(List.of(courseDoc),
                answerable.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS));

        var unrelated = rag.queryWithResponse("What is the orbital period of Neptune?");
        var messages = nextRequest().getJSONArray("messages");
        var system = messages.getJSONObject(0);
        assertEquals("system", system.getString("role"));
        assertTrue(system.getString("content").replaceAll("\\s+", " ")
                .contains("do not have enough information"));
        var unrelatedMessages = messages.toString();
        assertFalse(unrelatedMessages.contains(courseDoc.getText()));
        assertFalse(unrelatedMessages.contains("course versions"));
        assertEquals(List.of(),
                unrelated.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS));
        assertTrue(REQUESTS.isEmpty());
    }

    @Test
    void transcribesAFileUsingTheConfiguredModel(@Autowired OpenAiAudioTranscriptionModel transcription) {
        var prompt = new AudioTranscriptionPrompt(new ClassPathResource("audio/tftjs.mp3"));
        assertEquals("Fixture transcript.", transcription.call(prompt).getResult().getOutput());
        assertTrue(transcriptionRequest.contains("gpt-transcribe"));
        assertTrue(transcriptionRequest.contains("name=\"response_format\""));
        assertTrue(transcriptionRequest.contains("\r\n\r\njson\r\n"));
    }

    @Test
    void generatesBase64WithoutTheLegacyUrlOption(@Autowired OpenAiImageModel images) {
        var options = OpenAiImageOptions.builder().model("gpt-image-2.6-flare").build();
        var output = images.call(new ImagePrompt("Bookstore cat", options)).getResult().getOutput();
        assertEquals("Zml4dHVyZQ==", output.getB64Json());
        assertEquals("gpt-image-2.6-flare", imageRequest.getString("model"));
        assertFalse(imageRequest.has("response_format"));
    }

    private static JSONObject nextRequest() {
        var request = REQUESTS.poll();
        assertNotNull(request);
        assertEquals("gpt-6-luna", request.getString("model"));
        assertEquals("none", request.getString("reasoning_effort"));
        assertFalse(request.has("temperature"));
        return request;
    }

    static class CourseCode {
        @Tool(description = "Get the course code")
        public String courseCode() {
            return "SPRING";
        }
    }
}
