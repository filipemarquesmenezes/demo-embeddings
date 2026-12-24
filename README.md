# Demo Embeddings

Spring Boot (WebFlux) service that receives a text file upload, splits it into token chunks, computes embeddings with Ollama (`embeddinggemma`, 768 dimensions), stores them in PostgreSQL with `pgvector` running in Docker, and answers questions using RAG (`QuestionAnswerAdvisor` + Ollama `qwen4`).

## Flow

![Demo Embeddings — Ingestion & RAG Flow](docs/architecture-flow.jpg)

## Prerequisites

- Java 25 (configured in `mise.toml` and Gradle toolchain)
- Docker / Docker Compose
- [Ollama](https://ollama.com/) running locally with `embeddinggemma` and `qwen4` pulled:
  ```bash
  ollama serve
  ollama pull embeddinggemma
  ollama pull qwen4
  ```

## Quick Start

1. **Start PostgreSQL with pgvector:**
   ```bash
   docker compose up -d
   ```

2. **Run the application:**
   ```bash
   ./gradlew bootRun
   ```
   Spring AI automatically enables the `vector`, `hstore`, and `uuid-ossp` extensions and creates the `vector_store` table with an HNSW cosine index on startup.

3. **Upload a text file:**
   ```bash
   echo "Spring AI integrates cleanly with Ollama and pgvector inside Docker." > sample.txt
   curl -X POST http://localhost:8080/api/documents \
     -F "file=@sample.txt"
   ```
   Supported extensions: `.txt`, `.md`, `.markdown`, `.csv`, `.log`, `.json`, `.yaml`, `.yml`, `.xml` (or any `text/*` / `application/json` content type), up to 10 MB.

4. **Ask a question (RAG using stored context):**
   ```bash
   curl -X POST http://localhost:8080/api/documents/ask \
     -H "Content-Type: application/json" \
     -d '{"question": "What does Spring AI integrate with?", "topK": 4, "threshold": 0.0}'
   ```
   Pass an optional `"documentId": "<documentId>"` to restrict retrieval to a single uploaded document.

5. **Semantic search:**
   ```bash
   curl "http://localhost:8080/api/documents/search?query=vector+database&topK=5&threshold=0.0"
   ```

6. **Delete a document's chunks:**
   ```bash
   curl -X DELETE http://localhost:8080/api/documents/<documentId>
   ```

7. **Inspect stored embeddings in Postgres:**
   ```bash
   docker exec -it demo-embeddings-pgvector psql -U postgres -d embeddings \
     -c "SELECT id, metadata->>'filename' AS filename, metadata->>'chunk_index' AS chunk, left(content, 60) AS preview, vector_dims(embedding) AS dims FROM vector_store;"
   ```

## Configuration

All settings in [`src/main/resources/application.yaml`](src/main/resources/application.yaml) can be overridden with environment variables:

| Variable | Default | Description |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/embeddings` | PostgreSQL JDBC URL |
| `DB_USER` | `postgres` | Database user |
| `DB_PASSWORD` | `postgres` | Database password |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Ollama server URL |
| `OLLAMA_CHAT_MODEL` | `qwen4` | Ollama chat model for Q&A |
| `OLLAMA_EMBEDDING_MODEL` | `embeddinggemma` | Ollama embedding model |
| `PGVECTOR_DIMENSIONS` | `768` | Embedding vector size (must match model) |

## Tests

```bash
./gradlew test
```
