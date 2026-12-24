package com.fmenezes.embeddings.demo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.chunking")
public record ChunkingProperties(
		int chunkSize,
		int chunkOverlap,
		int minChunkSizeChars,
		int minChunkLengthToEmbed,
		int maxNumChunks
) {
	public ChunkingProperties {
		if (chunkSize <= 0) {
			throw new IllegalArgumentException("chunkSize must be positive");
		}
		if (chunkOverlap < 0 || chunkOverlap >= chunkSize) {
			throw new IllegalArgumentException("chunkOverlap must be >= 0 and < chunkSize");
		}
		if (minChunkSizeChars < 0) {
			throw new IllegalArgumentException("minChunkSizeChars must be >= 0");
		}
		if (minChunkLengthToEmbed < 0) {
			throw new IllegalArgumentException("minChunkLengthToEmbed must be >= 0");
		}
		if (maxNumChunks <= 0) {
			throw new IllegalArgumentException("maxNumChunks must be positive");
		}
	}
}
