package com.fmenezes.embeddings.demo.api;

import java.util.List;

public record SearchResponse(
		String query,
		List<SearchResult> results
) {
}
