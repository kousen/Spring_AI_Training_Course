package com.oreilly.springaicourse;

import com.sun.net.httpserver.HttpServer;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.chat.client.ChatClient;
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
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.junit.jupiter.api.Assertions.*;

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
                    boolean awaitingTool = request.has("tools") && !last.getString("role").equals("tool");
                    var message = awaitingTool
                            ? """
                              {"role":"assistant","content":null,"tool_calls":[{"id":"call_fixture","type":"function",
                              "function":{"name":"courseCode","arguments":"{}"}}]}
                              """
                            : new JSONObject().put("role", "assistant")
                                    .put("content", last.getString("role").equals("tool")
                                            ? "The course code is SPRING." : "Hello.").toString();
                    respond(exchange, """
                            {"id":"chatcmpl-fixture","object":"chat.completion","created":1,"model":"gpt-6-luna",
                            "choices":[{"index":0,"finish_reason":"%s","message":%s}],
                            "usage":{"prompt_tokens":8,"completion_tokens":4,"total_tokens":12}}
                            """.formatted(awaitingTool ? "tool_calls" : "stop", message));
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
