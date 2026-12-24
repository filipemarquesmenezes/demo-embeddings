package com.fmenezes.embeddings.demo.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RagConfig {

	private static final String DEFAULT_SYSTEM_PROMPT = """
			You are a helpful assistant that answers questions strictly using the provided document context.
			Be concise and accurate. If the context does not contain enough information to answer the question,
			say so clearly instead of making up facts.
			""";

	@Bean
	public ChatClient chatClient(ChatClient.Builder builder) {
		return builder
				.defaultSystem(DEFAULT_SYSTEM_PROMPT)
				.build();
	}
}
