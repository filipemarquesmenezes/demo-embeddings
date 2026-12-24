package com.fmenezes.embeddings.demo.api;

import java.util.List;

public record AnswerResponse(
		String question,
		String answer,
		List<SearchResult> sources
) {
}
