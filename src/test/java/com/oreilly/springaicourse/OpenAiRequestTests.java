package com.oreilly.springaicourse;

import com.sun.net.httpserver.HttpServer;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
                    var response = """
                            {"id":"chatcmpl-fixture","object":"chat.completion","created":1,"model":"gpt-6-luna",
                            "choices":[{"index":0,"finish_reason":"%s","message":%s}],
                            "usage":{"prompt_tokens":8,"completion_tokens":4,"total_tokens":12}}
                            """.formatted(awaitingTool ? "tool_calls" : "stop", message)
                            .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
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
