plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.oreilly"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(17)
    }
}

repositories {
    mavenCentral()
}

extra["springAiVersion"] = "2.1.0"

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")

    // Spring AI models
    implementation("org.springframework.ai:spring-ai-starter-model-openai")
    implementation("org.springframework.ai:spring-ai-starter-model-ollama")
    implementation("org.springframework.ai:spring-ai-starter-model-elevenlabs")

    // Advisors
    implementation("org.springframework.ai:spring-ai-vector-store-advisor")
    implementation("org.springframework.ai:spring-ai-starter-tool-search-advisor")
    implementation("org.springframework.ai:spring-ai-starter-vector-store-redis")

    // Document Readers
    implementation("org.springframework.ai:spring-ai-jsoup-document-reader")
    implementation("org.springframework.ai:spring-ai-pdf-document-reader")

    // MCP (Model Context Protocol) Support
    implementation("org.springframework.ai:spring-ai-starter-mcp-client")
    implementation("org.springframework.ai:spring-ai-starter-mcp-server")
    implementation("org.springframework.ai:spring-ai-starter-mcp-server-webmvc")

    // Lab 6 bonus: service-free session memory example.
    testImplementation("org.springframework.ai:spring-ai-session-advisor")

    // Testing
    testImplementation("org.springframework.boot:spring-boot-starter-test") {
        // Exclude the outdated android-json to avoid conflict with the newer org.json:json
        exclude(group = "com.vaadin.external.google", module = "android-json")
    }
    testImplementation("io.projectreactor:reactor-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.ai:spring-ai-bom:${property("springAiVersion")}")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    jvmArgs = listOf("-Xshare:off", "-XX:+EnableDynamicAgentLoading")
}

// Runs only fixtures and local checks, even when provider keys are set in the shell.
tasks.register<Test>("verifyCourse") {
    group = "verification"
    description = "Verify the course without calling external model APIs or starting Redis or Ollama."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter {
        includeTestsMatching("*SpringaicourseApplicationTests")
        includeTestsMatching("*OpenAiRequestTests")
        includeTestsMatching("*DocumentReaderTests")
        includeTestsMatching("*McpServerTests")
    }
}
