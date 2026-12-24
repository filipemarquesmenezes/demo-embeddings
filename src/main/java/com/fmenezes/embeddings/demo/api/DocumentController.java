package com.fmenezes.embeddings.demo.api;

import com.fmenezes.embeddings.demo.service.DocumentEmbeddingService;
import com.fmenezes.embeddings.demo.service.QuestionAnsweringService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

	private final DocumentEmbeddingService embeddingService;
	private final QuestionAnsweringService questionAnsweringService;

	public DocumentController(
			DocumentEmbeddingService embeddingService,
			QuestionAnsweringService questionAnsweringService
	) {
		this.embeddingService = embeddingService;
		this.questionAnsweringService = questionAnsweringService;
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	public Mono<IngestionResponse> upload(@RequestPart("file") FilePart file) {
		return embeddingService.ingestFile(file);
	}

	@GetMapping("/search")
	public Mono<SearchResponse> search(
			@RequestParam("query") String query,
			@RequestParam(name = "topK", defaultValue = "5") int topK,
			@RequestParam(name = "threshold", defaultValue = "0.0") double threshold
	) {
		return embeddingService.search(query, topK, threshold);
	}

	@PostMapping("/ask")
	public Mono<AnswerResponse> ask(@RequestBody QuestionRequest request) {
		return questionAnsweringService.ask(request);
	}

	@DeleteMapping("/{documentId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public Mono<Void> delete(@PathVariable("documentId") String documentId) {
		return embeddingService.deleteByDocumentId(documentId);
	}
}
