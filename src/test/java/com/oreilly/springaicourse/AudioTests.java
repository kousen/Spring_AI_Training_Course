package com.oreilly.springaicourse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.openai.OpenAiAudioTranscriptionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;

import static org.junit.jupiter.api.Assertions.assertFalse;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "OPENAI_API_KEY", matches = ".+")
@EnabledIfEnvironmentVariable(named = "RUN_MULTIMODAL_TESTS", matches = "true")
class AudioTests {

    @Value("classpath:audio/tftjs.mp3")
    private Resource sampleAudioResource;

    @Test
    void speechToText(@Autowired OpenAiAudioTranscriptionModel transcriptionModel) {
        var prompt = new AudioTranscriptionPrompt(sampleAudioResource);
        var response = transcriptionModel.call(prompt);
        String transcript = response.getResult().getOutput();
        assertFalse(transcript.isBlank());
        System.out.println("Transcription: " + transcript);
    }
}
