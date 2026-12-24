package com.fmenezes.embeddings.demo.service;

import java.util.List;
import java.util.UUID;

import com.fmenezes.embeddings.demo.api.AnswerResponse;
import com.fmenezes.embeddings.demo.api.QuestionRequest;
import com.fmenezes.embeddings.demo.api.SearchResult;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class QuestionAnsweringService {

	private static final int MAX_TOP_K = 50;

	private final ChatClient chatClient;
	private final VectorStore vectorStore;
	private final int defaultTopK;
	private final double defaultSimilarityThreshold;

	public QuestionAnsweringService(
			ChatClient chatClient,
			VectorStore vectorStore,
			@Value("${app.rag.default-top-k:4}") int defaultTopK,
			@Value("${app.rag.default-similarity-threshold:0.0}") double defaultSimilarityThreshold
	) {
		this.chatClient = chatClient;
		this.vectorStore = vectorStore;
		this.defaultTopK = defaultTopK;
		this.defaultSimilarityThreshold = defaultSimilarityThreshold;
	}

	public Mono<AnswerResponse> ask(QuestionRequest request) {
		if (request == null || !StringUtils.hasText(request.question())) {
			return Mono.error(new IllegalArgumentException("Question must not be blank"));
		}

		int topK = request.topK() != null ? request.topK() : defaultTopK;
		if (topK < 1 || topK > MAX_TOP_K) {
			return Mono.error(new IllegalArgumentException("topK must be between 1 and " + MAX_TOP_K));
		}

		double threshold = request.threshold() != null ? request.threshold() : defaultSimilarityThreshold;
		if (threshold < 0.0 || threshold > 1.0) {
			return Mono.error(new IllegalArgumentException("threshold must be between 0.0 and 1.0"));
		}

		UUID documentId;
		try {
			documentId = parseOptionalDocumentId(request.documentId());
		}
		catch (IllegalArgumentException ex) {
			return Mono.error(ex);
		}
		String question = request.question().strip();

		return Mono.fromCallable(() -> answerWithContext(question, topK, threshold, documentId))
				.subscribeOn(Schedulers.boundedElastic());
	}

	private UUID parseOptionalDocumentId(String rawDocumentId) {
		if (!StringUtils.hasText(rawDocumentId)) {
			return null;
		}
		try {
			return UUID.fromString(rawDocumentId.strip());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalArgumentException("documentId must be a valid UUID", ex);
		}
	}

	private AnswerResponse answerWithContext(String question, int topK, double threshold, UUID documentId) {
		SearchRequest searchRequest = SearchRequest.builder()
				.topK(topK)
				.similarityThreshold(threshold)
				.build();

		QuestionAnswerAdvisor advisor = QuestionAnswerAdvisor.builder(vectorStore)
				.searchRequest(searchRequest)
				.build();

		ChatClientResponse response = chatClient.prompt()
				.user(question)
				.advisors(advisorSpec -> {
					advisorSpec.advisors(advisor);
					if (documentId != null) {
						advisorSpec.param(
								QuestionAnswerAdvisor.FILTER_EXPRESSION,
								"document_id == '" + documentId + "'"
						);
					}
				})
				.call()
				.chatClientResponse();

		String answer = extractAnswer(response.chatResponse());
		List<SearchResult> sources = extractSources(response);
		return new AnswerResponse(question, answer, sources);
	}

	private String extractAnswer(ChatResponse chatResponse) {
		if (chatResponse == null || chatResponse.getResult() == null || chatResponse.getResult().getOutput() == null) {
			return "";
		}
		String text = chatResponse.getResult().getOutput().getText();
		return text != null ? text : "";
	}

	private List<SearchResult> extractSources(ChatClientResponse response) {
		Object retrieved = response.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
		if (!(retrieved instanceof List<?> list)) {
			return List.of();
		}
		return list.stream()
				.filter(Document.class::isInstance)
				.map(Document.class::cast)
				.map(doc -> new SearchResult(doc.getId(), doc.getText(), doc.getScore(), doc.getMetadata()))
				.toList();
	}
}
