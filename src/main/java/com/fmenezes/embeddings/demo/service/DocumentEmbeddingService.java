package com.fmenezes.embeddings.demo.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.fmenezes.embeddings.demo.api.IngestionResponse;
import com.fmenezes.embeddings.demo.api.SearchResponse;
import com.fmenezes.embeddings.demo.api.SearchResult;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class DocumentEmbeddingService {

	private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
			".txt", ".md", ".markdown", ".csv", ".log", ".json", ".yaml", ".yml", ".xml"
	);
	private static final int MAX_TOP_K = 50;

	private final VectorStore vectorStore;
	private final TokenTextSplitter textSplitter;
	private final int maxFileSizeBytes;

	public DocumentEmbeddingService(
			VectorStore vectorStore,
			TokenTextSplitter textSplitter,
			@Value("${app.ingestion.max-file-size-bytes:10485760}") int maxFileSizeBytes
	) {
		this.vectorStore = vectorStore;
		this.textSplitter = textSplitter;
		this.maxFileSizeBytes = maxFileSizeBytes;
	}

	public Mono<IngestionResponse> ingestFile(FilePart filePart) {
		if (filePart == null || !StringUtils.hasText(filePart.filename())) {
			return Mono.error(new IllegalArgumentException("A text file must be provided"));
		}

		String filename = filePart.filename().strip();
		MediaType contentType = filePart.headers().getContentType();
		if (!isSupportedTextFile(filename, contentType)) {
			return Mono.error(new IllegalArgumentException(
					"Unsupported file type for '" + filename + "'. Expected a text file (" + String.join(", ", ALLOWED_EXTENSIONS) + ")"));
		}

		return DataBufferUtils.join(filePart.content(), maxFileSizeBytes)
				.onErrorMap(DataBufferLimitException.class, ex ->
						new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE,
								"File exceeds maximum allowed size of " + maxFileSizeBytes + " bytes", ex))
				.map(dataBuffer -> {
					try {
						byte[] bytes = new byte[dataBuffer.readableByteCount()];
						dataBuffer.read(bytes);
						return new String(bytes, StandardCharsets.UTF_8);
					}
					finally {
						DataBufferUtils.release(dataBuffer);
					}
				})
				.switchIfEmpty(Mono.error(new IllegalArgumentException("Uploaded file is empty")))
				.flatMap(content -> Mono.fromCallable(() -> processAndStore(filename, contentType, content))
						.subscribeOn(Schedulers.boundedElastic()));
	}

	public Mono<SearchResponse> search(String query, int topK, double similarityThreshold) {
		if (!StringUtils.hasText(query)) {
			return Mono.error(new IllegalArgumentException("Query must not be blank"));
		}
		if (topK < 1 || topK > MAX_TOP_K) {
			return Mono.error(new IllegalArgumentException("topK must be between 1 and " + MAX_TOP_K));
		}
		if (similarityThreshold < 0.0 || similarityThreshold > 1.0) {
			return Mono.error(new IllegalArgumentException("threshold must be between 0.0 and 1.0"));
		}

		return Mono.fromCallable(() -> {
			SearchRequest request = SearchRequest.builder()
					.query(query.strip())
					.topK(topK)
					.similarityThreshold(similarityThreshold)
					.build();

			List<SearchResult> results = vectorStore.similaritySearch(request).stream()
					.map(doc -> new SearchResult(doc.getId(), doc.getText(), doc.getScore(), doc.getMetadata()))
					.toList();

			return new SearchResponse(query.strip(), results);
		}).subscribeOn(Schedulers.boundedElastic());
	}

	public Mono<Void> deleteByDocumentId(String documentId) {
		UUID parsedId;
		try {
			parsedId = UUID.fromString(documentId);
		}
		catch (IllegalArgumentException ex) {
			return Mono.error(new IllegalArgumentException("documentId must be a valid UUID", ex));
		}

		return Mono.fromRunnable(() -> {
			var filter = new FilterExpressionBuilder().eq("document_id", parsedId.toString()).build();
			vectorStore.delete(filter);
		}).subscribeOn(Schedulers.boundedElastic()).then();
	}

	private IngestionResponse processAndStore(String filename, MediaType contentType, String content) {
		if (!StringUtils.hasText(content)) {
			throw new IllegalArgumentException("Uploaded file contains no text");
		}

		String documentId = UUID.randomUUID().toString();
		Map<String, Object> baseMetadata = new LinkedHashMap<>();
		baseMetadata.put("document_id", documentId);
		baseMetadata.put("filename", filename);
		baseMetadata.put("content_type", contentType != null ? contentType.toString() : MediaType.TEXT_PLAIN_VALUE);
		baseMetadata.put("ingested_at", Instant.now().toString());

		Document sourceDocument = new Document(content, baseMetadata);
		List<Document> splitDocuments = textSplitter.split(sourceDocument);

		List<Document> chunks = new ArrayList<>(splitDocuments.size());
		List<String> chunkIds = new ArrayList<>(splitDocuments.size());
		int totalChunks = splitDocuments.size();

		for (int i = 0; i < totalChunks; i++) {
			Document chunk = splitDocuments.get(i);
			Map<String, Object> metadata = new LinkedHashMap<>(chunk.getMetadata());
			metadata.put("document_id", documentId);
			metadata.put("filename", filename);
			metadata.put("chunk_index", i);
			metadata.put("total_chunks", totalChunks);

			String chunkId = UUID.randomUUID().toString();
			chunkIds.add(chunkId);
			chunks.add(new Document(chunkId, chunk.getText(), metadata));
		}

		vectorStore.add(chunks);

		return new IngestionResponse(documentId, filename, content.length(), chunks.size(), chunkIds);
	}

	private boolean isSupportedTextFile(String filename, MediaType contentType) {
		String lowerName = filename.toLowerCase(Locale.ROOT);
		int dotIndex = lowerName.lastIndexOf('.');
		if (dotIndex >= 0) {
			String extension = lowerName.substring(dotIndex);
			if (ALLOWED_EXTENSIONS.contains(extension)) {
				return true;
			}
		}
		if (contentType != null && "text".equalsIgnoreCase(contentType.getType())) {
			return true;
		}
		return contentType != null && MediaType.APPLICATION_JSON.isCompatibleWith(contentType);
	}
}
