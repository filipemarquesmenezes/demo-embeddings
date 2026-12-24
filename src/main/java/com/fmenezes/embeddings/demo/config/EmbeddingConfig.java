package com.fmenezes.embeddings.demo.config;

import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ChunkingProperties.class)
public class EmbeddingConfig {

	@Bean
	public TokenTextSplitter tokenTextSplitter(ChunkingProperties properties) {
		return TokenTextSplitter.builder()
				.withChunkSize(properties.chunkSize())
				.withChunkOverlap(properties.chunkOverlap())
				.withMinChunkSizeChars(properties.minChunkSizeChars())
				.withMinChunkLengthToEmbed(properties.minChunkLengthToEmbed())
				.withMaxNumChunks(properties.maxNumChunks())
				.withKeepSeparator(true)
				.build();
	}
}
