package com.fmenezes.embeddings.demo.api;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fmenezes.embeddings.demo.service.DocumentEmbeddingService;
import com.fmenezes.embeddings.demo.service.QuestionAnsweringService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import reactor.core.publisher.Mono;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@WebFluxTest(DocumentController.class)
@Import(GlobalExceptionHandler.class)
class DocumentControllerTest {

	@Autowired
	private WebTestClient webTestClient;

	@MockitoBean
	private DocumentEmbeddingService embeddingService;

	@MockitoBean
	private QuestionAnsweringService questionAnsweringService;

	@Test
	void uploadTextFileReturnsCreated() {
		String docId = UUID.randomUUID().toString();
		String chunkId = UUID.randomUUID().toString();
		when(embeddingService.ingestFile(any(FilePart.class)))
				.thenReturn(Mono.just(new IngestionResponse(docId, "sample.txt", 11, 1, List.of(chunkId))));

		MultipartBodyBuilder body = new MultipartBodyBuilder();
		body.part("file", new ByteArrayResource("hello world".getBytes(StandardCharsets.UTF_8)) {
			@Override
			public String getFilename() {
				return "sample.txt";
			}
		}).contentType(MediaType.TEXT_PLAIN);

		webTestClient.post()
				.uri("/api/documents")
				.contentType(MediaType.MULTIPART_FORM_DATA)
				.body(BodyInserters.fromMultipartData(body.build()))
				.exchange()
				.expectStatus().isCreated()
				.expectBody()
				.jsonPath("$.documentId").isEqualTo(docId)
				.jsonPath("$.filename").isEqualTo("sample.txt")
				.jsonPath("$.chunksStored").isEqualTo(1)
				.jsonPath("$.chunkIds[0]").isEqualTo(chunkId);
	}

	@Test
	void uploadInvalidFileReturnsBadRequest() {
		when(embeddingService.ingestFile(any(FilePart.class)))
				.thenReturn(Mono.error(new IllegalArgumentException("Unsupported file type")));

		MultipartBodyBuilder body = new MultipartBodyBuilder();
		body.part("file", new ByteArrayResource("bytes".getBytes(StandardCharsets.UTF_8)) {
			@Override
			public String getFilename() {
				return "archive.zip";
			}
		}).contentType(MediaType.APPLICATION_OCTET_STREAM);

		webTestClient.post()
				.uri("/api/documents")
				.contentType(MediaType.MULTIPART_FORM_DATA)
				.body(BodyInserters.fromMultipartData(body.build()))
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.title").isEqualTo("Invalid Request")
				.jsonPath("$.detail").isEqualTo("Unsupported file type");
	}

	@Test
	void searchReturnsResults() {
		when(embeddingService.search("docker", 5, 0.0))
				.thenReturn(Mono.just(new SearchResponse("docker", List.of(
						new SearchResult("chunk-1", "pgvector in docker", 0.88, Map.of("filename", "sample.txt"))
				))));

		webTestClient.get()
				.uri(uriBuilder -> uriBuilder.path("/api/documents/search")
						.queryParam("query", "docker")
						.build())
				.exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.query").isEqualTo("docker")
				.jsonPath("$.results[0].id").isEqualTo("chunk-1")
				.jsonPath("$.results[0].score").isEqualTo(0.88);
	}

	@Test
	void askReturnsAnswerWithSources() {
		when(questionAnsweringService.ask(any(QuestionRequest.class)))
				.thenReturn(Mono.just(new AnswerResponse(
						"What runs in Docker?",
						"PostgreSQL with pgvector runs in Docker.",
						List.of(new SearchResult("chunk-1", "pgvector in docker", 0.88, Map.of("filename", "sample.txt")))
				)));

		webTestClient.post()
				.uri("/api/documents/ask")
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(new QuestionRequest("What runs in Docker?", 3, 0.2, null))
				.exchange()
				.expectStatus().isOk()
				.expectBody()
				.jsonPath("$.question").isEqualTo("What runs in Docker?")
				.jsonPath("$.answer").isEqualTo("PostgreSQL with pgvector runs in Docker.")
				.jsonPath("$.sources[0].id").isEqualTo("chunk-1")
				.jsonPath("$.sources[0].score").isEqualTo(0.88);
	}

	@Test
	void askInvalidRequestReturnsBadRequest() {
		when(questionAnsweringService.ask(any(QuestionRequest.class)))
				.thenReturn(Mono.error(new IllegalArgumentException("Question must not be blank")));

		webTestClient.post()
				.uri("/api/documents/ask")
				.contentType(MediaType.APPLICATION_JSON)
				.bodyValue(new QuestionRequest("   ", null, null, null))
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.title").isEqualTo("Invalid Request")
				.jsonPath("$.detail").isEqualTo("Question must not be blank");
	}

	@Test
	void deleteReturnsNoContent() {
		String docId = UUID.randomUUID().toString();
		when(embeddingService.deleteByDocumentId(docId)).thenReturn(Mono.empty());

		webTestClient.delete()
				.uri("/api/documents/{documentId}", docId)
				.exchange()
				.expectStatus().isNoContent();
	}
}
