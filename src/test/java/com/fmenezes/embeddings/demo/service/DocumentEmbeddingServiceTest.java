package com.fmenezes.embeddings.demo.service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fmenezes.embeddings.demo.api.IngestionResponse;
import com.fmenezes.embeddings.demo.api.SearchResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentEmbeddingServiceTest {

	@Mock
	private VectorStore vectorStore;

	@Captor
	private ArgumentCaptor<List<Document>> documentsCaptor;

	private DocumentEmbeddingService service;

	@BeforeEach
	void setUp() {
		TokenTextSplitter splitter = TokenTextSplitter.builder()
				.withChunkSize(20)
				.withChunkOverlap(5)
				.withMinChunkSizeChars(10)
				.withMinChunkLengthToEmbed(1)
				.withMaxNumChunks(100)
				.withKeepSeparator(true)
				.build();
		service = new DocumentEmbeddingService(vectorStore, splitter, 1024);
	}

	@Test
	void ingestFileSplitsAndStoresChunksWithMetadata() {
		String content = "Spring AI makes building embedding pipelines simple. "
				+ "PostgreSQL with pgvector stores vectors reliably inside Docker. "
				+ "Ollama runs embeddinggemma locally to generate 768-dimensional embeddings. "
				+ "Chunking long text files improves semantic search relevance.";
		FilePart filePart = mockFilePart("notes.txt", MediaType.TEXT_PLAIN, content);

		IngestionResponse response = service.ingestFile(filePart).block();

		assertThat(response).isNotNull();
		assertThat(UUID.fromString(response.documentId())).isNotNull();
		assertThat(response.filename()).isEqualTo("notes.txt");
		assertThat(response.contentLength()).isEqualTo(content.length());
		assertThat(response.chunksStored()).isGreaterThan(1);
		assertThat(response.chunkIds()).hasSize(response.chunksStored());

		verify(vectorStore).add(documentsCaptor.capture());
		List<Document> stored = documentsCaptor.getValue();
		assertThat(stored).hasSize(response.chunksStored());

		for (int i = 0; i < stored.size(); i++) {
			Document doc = stored.get(i);
			assertThat(doc.getId()).isEqualTo(response.chunkIds().get(i));
			assertThat(doc.getMetadata())
					.containsEntry("document_id", response.documentId())
					.containsEntry("filename", "notes.txt")
					.containsEntry("chunk_index", i)
					.containsEntry("total_chunks", stored.size());
		}
	}

	@Test
	void ingestFileRejectsUnsupportedExtensionAndContentType() {
		FilePart filePart = mockFilePart("image.png", MediaType.IMAGE_PNG, null);

		assertThatThrownBy(() -> service.ingestFile(filePart).block())
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Unsupported file type");

		verifyNoInteractions(vectorStore);
	}

	@Test
	void ingestFileRejectsBlankContent() {
		FilePart filePart = mockFilePart("empty.txt", MediaType.TEXT_PLAIN, "   \n\t  ");

		assertThatThrownBy(() -> service.ingestFile(filePart).block())
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("no text");

		verifyNoInteractions(vectorStore);
	}

	@Test
	void ingestFileRejectsOversizedFile() {
		String largeContent = "a".repeat(2048);
		FilePart filePart = mockFilePart("big.txt", MediaType.TEXT_PLAIN, largeContent);

		assertThatThrownBy(() -> service.ingestFile(filePart).block())
				.isInstanceOf(ResponseStatusException.class)
				.hasMessageContaining("maximum allowed size");

		verifyNoInteractions(vectorStore);
	}

	@Test
	void searchMapsVectorStoreResults() {
		Document match = Document.builder()
				.id("chunk-1")
				.text("pgvector runs in Docker")
				.score(0.91)
				.metadata(Map.of("filename", "notes.txt"))
				.build();
		when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(match));

		SearchResponse response = service.search("  vector database  ", 3, 0.5).block();

		assertThat(response).isNotNull();
		assertThat(response.query()).isEqualTo("vector database");
		assertThat(response.results()).hasSize(1);
		assertThat(response.results().getFirst().id()).isEqualTo("chunk-1");
		assertThat(response.results().getFirst().score()).isEqualTo(0.91);
	}

	@Test
	void searchValidatesParameters() {
		assertThatThrownBy(() -> service.search(" ", 5, 0.0).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.search("hello", 0, 0.0).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.search("hello", 5, 1.5).block())
				.isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(vectorStore);
	}

	@Test
	void deleteByDocumentIdDeletesWithFilterExpression() {
		String documentId = UUID.randomUUID().toString();

		service.deleteByDocumentId(documentId).block();

		verify(vectorStore).delete(any(Filter.Expression.class));
	}

	@Test
	void deleteByDocumentIdRejectsInvalidUuid() {
		assertThatThrownBy(() -> service.deleteByDocumentId("not-a-uuid").block())
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("valid UUID");

		verifyNoInteractions(vectorStore);
	}

	private FilePart mockFilePart(String filename, MediaType contentType, String content) {
		FilePart filePart = mock(FilePart.class);
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(contentType);

		when(filePart.filename()).thenReturn(filename);
		when(filePart.headers()).thenReturn(headers);
		if (content != null) {
			DataBuffer buffer = new DefaultDataBufferFactory().wrap(content.getBytes(StandardCharsets.UTF_8));
			when(filePart.content()).thenReturn(Flux.just(buffer));
		}
		return filePart;
	}
}
