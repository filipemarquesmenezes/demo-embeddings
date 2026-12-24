package com.fmenezes.embeddings.demo.api;

public record QuestionRequest(
		String question,
		Integer topK,
		Double threshold,
		String documentId
) {
}
