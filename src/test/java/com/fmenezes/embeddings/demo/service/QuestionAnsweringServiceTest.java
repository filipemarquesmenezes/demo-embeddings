package com.fmenezes.embeddings.demo.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fmenezes.embeddings.demo.api.AnswerResponse;
import com.fmenezes.embeddings.demo.api.QuestionRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionAnsweringServiceTest {

	@Mock
	private ChatModel chatModel;

	@Mock
	private VectorStore vectorStore;

	@Captor
	private ArgumentCaptor<SearchRequest> searchRequestCaptor;

	@Captor
	private ArgumentCaptor<Prompt> promptCaptor;

	private QuestionAnsweringService service;

	@BeforeEach
	void setUp() {
		ChatClient chatClient = ChatClient.builder(chatModel).build();
		service = new QuestionAnsweringService(chatClient, vectorStore, 4, 0.0);
	}

	@Test
	void askRetrievesContextAndReturnsAnswerWithSources() {
		Document doc = Document.builder()
				.id("chunk-1")
				.text("pgvector runs inside Docker on port 5432.")
				.score(0.92)
				.metadata(Map.of("filename", "notes.txt"))
				.build();
		when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));
		when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
		when(chatModel.call(any(Prompt.class)))
				.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("It runs on port 5432.")))));

		AnswerResponse response = service.ask(new QuestionRequest("  Which port does pgvector use?  ", 3, 0.5, null))
				.block();

		assertThat(response).isNotNull();
		assertThat(response.question()).isEqualTo("Which port does pgvector use?");
		assertThat(response.answer()).isEqualTo("It runs on port 5432.");
		assertThat(response.sources()).hasSize(1);
		assertThat(response.sources().getFirst().id()).isEqualTo("chunk-1");
		assertThat(response.sources().getFirst().score()).isEqualTo(0.92);

		verify(vectorStore).similaritySearch(searchRequestCaptor.capture());
		SearchRequest capturedSearch = searchRequestCaptor.getValue();
		assertThat(capturedSearch.getQuery()).isEqualTo("Which port does pgvector use?");
		assertThat(capturedSearch.getTopK()).isEqualTo(3);
		assertThat(capturedSearch.getSimilarityThreshold()).isEqualTo(0.5);
		assertThat(capturedSearch.getFilterExpression()).isNull();

		verify(chatModel).call(promptCaptor.capture());
		assertThat(promptCaptor.getValue().getUserMessage().getText())
				.contains("pgvector runs inside Docker on port 5432.");
	}

	@Test
	void askScopesSearchWhenDocumentIdIsProvided() {
		String documentId = UUID.randomUUID().toString();
		when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
		when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
		when(chatModel.call(any(Prompt.class)))
				.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("No context found.")))));

		AnswerResponse response = service.ask(new QuestionRequest("Summary?", null, null, documentId)).block();

		assertThat(response).isNotNull();
		assertThat(response.answer()).isEqualTo("No context found.");
		assertThat(response.sources()).isEmpty();

		verify(vectorStore).similaritySearch(searchRequestCaptor.capture());
		SearchRequest capturedSearch = searchRequestCaptor.getValue();
		assertThat(capturedSearch.getTopK()).isEqualTo(4);
		assertThat(capturedSearch.getSimilarityThreshold()).isEqualTo(0.0);
		assertThat(capturedSearch.getFilterExpression()).isNotNull();
		assertThat(capturedSearch.getFilterExpression().toString()).contains(documentId);
	}

	@Test
	void askValidatesRequestFields() {
		assertThatThrownBy(() -> service.ask(null).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.ask(new QuestionRequest("  ", null, null, null)).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.ask(new QuestionRequest("Hi?", 0, null, null)).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.ask(new QuestionRequest("Hi?", 51, null, null)).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.ask(new QuestionRequest("Hi?", null, -0.1, null)).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.ask(new QuestionRequest("Hi?", null, 1.1, null)).block())
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.ask(new QuestionRequest("Hi?", null, null, "not-a-uuid")).block())
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("valid UUID");

		verifyNoInteractions(vectorStore, chatModel);
	}
}
