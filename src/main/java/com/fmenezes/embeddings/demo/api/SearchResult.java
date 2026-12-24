package com.fmenezes.embeddings.demo.api;

import java.util.Map;

public record SearchResult(
		String id,
		String content,
		Double score,
		Map<String, Object> metadata
) {
}
