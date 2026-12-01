# Advanced RAG with Spring Boot and LangChain4j

A Spring Boot application that ingests PDF and text documents, stores semantic embeddings in PostgreSQL/PGVector, and answers questions using LangChain4j and OpenAI models.

The application supports basic vector search, retrieval-augmented answers, agentic tool use, and an advanced pipeline that combines keyword and vector search.

## Features

- Upload PDF or TXT documents
- Split documents into overlapping chunks
- Generate embeddings with OpenAI
- Store embeddings and metadata in PostgreSQL/PGVector
- Prevent duplicate ingestion using SHA-256 checksums
- Search documents using semantic vector search
- Answer questions with retrieved document context
- Use an agent that can search the knowledge base as a tool
- Rewrite search questions before retrieval
- Combine PostgreSQL full-text search and vector search using reciprocal rank fusion (RRF)
- Rerank retrieval candidates with an LLM
- Replace existing documents
- Explore APIs with Swagger/OpenAPI
- Apply basic question-length and control-character validation

## Architecture

```mermaid
flowchart LR
    Client["API Client / Swagger UI"]
    Controller["DocController\nREST API"]

    subgraph SpringBoot["Spring Boot Application"]
        Controller
        DocumentService["DocumentService\nUpload, List, Replace, Ask"]
        HybridSearch["HybridSearchService\nVector + Keyword Search"]
        QueryRewrite["QueryRewriteService"]
        Reranking["RerankingService"]
        Security["RagSecurity\nValidation"]
        Agent["AgenticRagAssistant"]
        Tool["KnowledgeSearchTool"]

        Controller --> DocumentService
        Controller --> Agent
        Controller --> Security
        Controller --> QueryRewrite
        Controller --> HybridSearch
        Controller --> Reranking
        Agent --> Tool
        Tool --> Security
        Tool --> QueryRewrite
        Tool --> HybridSearch
        Tool --> Reranking
    end

    subgraph Storage["PostgreSQL / PGVector"]
        Metadata["rag_documents\nDocument metadata"]
        Mapping["rag_document_vectors\nDocument to vector mapping"]
        Chunks["rag_document_chunks\nChunk text + full-text index"]
        Embeddings["knowledge_embeddings_1536\nVector embeddings"]
    end

    subgraph OpenAI["OpenAI"]
        Chat["Chat Model\ngpt-4o-mini"]
        Embed["Embedding Model\ntext-embedding-3-small"]
    end

    Client -->|"HTTP / JSON / Multipart"| Controller
    DocumentService -->|"Parse, split, checksum"| Metadata
    DocumentService -->|"Generate chunks"| Embed
    Embed -->|"1536-dimensional vectors"| Embeddings
    DocumentService -->|"Store mappings and chunk text"| Mapping
    DocumentService -->|"Store chunk text"| Chunks
    DocumentService -->|"Generate RAG answer"| Chat

    HybridSearch -->|"Semantic search"| Embeddings
    HybridSearch -->|"PostgreSQL full-text search"| Chunks
    QueryRewrite -->|"Rewrite prompt"| Chat
    Reranking -->|"Relevance scoring prompt"| Chat
    Agent -->|"Tool-enabled chat"| Chat
```

## Technology Stack

- Java 21
- Spring Boot 4.2.0
- LangChain4j 1.18.1
- OpenAI chat and embedding models
- PostgreSQL
- PGVector
- Apache PDFBox
- Spring JDBC
- Springdoc OpenAPI
- Maven

## Requirements

- JDK 21
- Maven, or the included Maven wrapper
- PostgreSQL with the PGVector extension
- An OpenAI API key

## Database Setup

The application uses PostgreSQL on port `5433` by default and expects a database named `ragdb`.

If PostgreSQL is not already configured, an example Docker setup is:

```bash
docker run --name advanced-rag-postgres \
  -e POSTGRES_DB=ragdb \
  -e POSTGRES_USER=postgres \
  -e POSTGRES_PASSWORD=postgres \
  -p 5433:5432 \
  -d pgvector/pgvector:pg16
```

The application automatically executes [schema.sql](/C:/Users/Spoorti/Java/Repos/JavaAI/LangChain4J/springboot-langchain4j-advanced-rag/src/main/resources/schema.sql) at startup. It creates:

- `rag_documents` - document metadata
- `rag_document_vectors` - links documents to vector IDs
- `rag_document_chunks` - stores chunk text for full-text search
- A PostgreSQL full-text search index

If the PGVector table does not exist, the configured `PgVectorEmbeddingStore` creates it with 1536 dimensions.

## Configuration

Edit [application.properties](/C:/Users/Spoorti/Java/Repos/JavaAI/LangChain4J/springboot-langchain4j-advanced-rag/src/main/resources/application.properties):

```properties
server.port=8080

openai.api.key=your-openai-api-key
openai.model=gpt-4o-mini
openai.embedding.model=text-embedding-3-small

rag.store=pgvector
rag.pgvector.host=localhost
rag.pgvector.port=5433
rag.pgvector.database=ragdb
rag.pgvector.user=postgres
rag.pgvector.password=postgres
rag.pgvector.table=knowledge_embeddings_1536
rag.pgvector.dimension=1536

spring.datasource.url=jdbc:postgresql://localhost:5433/ragdb
spring.datasource.username=postgres
spring.datasource.password=postgres
spring.servlet.multipart.max-file-size=10MB
spring.servlet.multipart.max-request-size=10MB
```

Do not commit a real API key. For a local run, pass it as a JVM property:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--openai.api.key=YOUR_API_KEY"
```

Alternatively, set `OPENAI_API_KEY` in the environment. Spring Boot maps the environment variable to `openai.api.key`.

## Running the Application

Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

Cross-platform Maven:

```bash
mvn spring-boot:run
```

The application starts at:

```text
http://localhost:8080
```

## API Documentation

When the application is running:

- Swagger UI: `http://localhost:8080/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`

All document APIs are available under `/api/documents`.

## API Endpoints

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/documents/upload` | Upload and ingest a PDF or TXT file |
| `GET` | `/api/documents` | List uploaded documents |
| `GET` | `/api/documents/search?question=...` | Perform semantic vector search |
| `POST` | `/api/documents/ask` | Generate an answer with retrieved sources |
| `PUT` | `/api/documents/{id}` | Replace an existing document |
| `POST` | `/api/documents/agentic-ask` | Answer using the agentic RAG assistant and knowledge-search tool |
| `POST` | `/api/documents/advanced-search` | Rewrite, retrieve, combine, and rerank search results |

### Upload a Document

```bash
curl -X POST "http://localhost:8080/api/documents/upload" \
  -F "file=@document.pdf"
```

Example response:

```json
{
  "documentId": "8e0f0f3b-6b4a-4e8f-a48e-ae0f64ed47e7",
  "filename": "document.pdf",
  "chunks": 24,
  "status": "ingested"
}
```

Duplicate documents return status `duplicate`. A replacement is also ingested as a new document and receives a new document ID.

### List Documents

```bash
curl "http://localhost:8080/api/documents"
```

### Search Documents

```bash
curl --get "http://localhost:8080/api/documents/search" \
  --data-urlencode "question=What refund policy applies?"
```

### Ask a RAG Question

```bash
curl -X POST "http://localhost:8080/api/documents/ask" \
  -H "Content-Type: application/json" \
  -d "{\"question\":\"What refund policy applies?\"}"
```

### Replace a Document

```bash
curl -X PUT "http://localhost:8080/api/documents/{documentId}" \
  -F "file=@replacement.pdf"
```

### Use the Agentic RAG Assistant

```bash
curl -X POST "http://localhost:8080/api/documents/agentic-ask" \
  -H "Content-Type: application/json" \
  -d "{\"question\":\"Which courses offer evening schedules?\"}"
```

### Use Advanced Search

```bash
curl -X POST "http://localhost:8080/api/documents/advanced-search" \
  -H "Content-Type: application/json" \
  -d "{\"question\":\"What are the course refund requirements?\"}"
```

## Retrieval Pipeline

### Standard RAG

1. Receive a question.
2. Generate a query embedding.
3. Search the PGVector embedding store.
4. Select matching chunks with a minimum similarity score of `0.5`.
5. Build a context containing the matched source text.
6. Ask the chat model to answer using that context.

### Advanced RAG

1. Validate the question.
2. Rewrite it into a concise search query.
3. Run PostgreSQL full-text search.
4. Run PGVector semantic search.
5. Merge both result lists using reciprocal rank fusion.
6. Score candidates for relevance to the original question.
7. Return the highest-ranked candidates.

## Supported Documents

- PDF (`.pdf`)
- Plain text (`.txt`)

The maximum upload size is `10 MB` by default. Document text is split into chunks of approximately 300 characters with a 30-character overlap.

## Testing

Run the test suite:

```powershell
.\mvnw.cmd test
```

Or:

```bash
mvn test
```

## Project Structure

```text
src/main/java/com/nikhil/rag
├── ai/service
│   ├── AgenticRagAssistant.java
│   └── KnowledgeAssistant.java
├── config
│   └── RagConfig.java
├── controller
│   └── DocController.java
├── dto
│   └── RequestResponseDto.java
├── service
│   ├── DocumentService.java
│   ├── HybridSearchService.java
│   ├── QueryRewriteService.java
│   └── RerankingService.java
├── service/impl
│   ├── DocumentServiceImpl.java
│   ├── HybridSearchServiceImpl.java
│   ├── QueryRewriteServiceImpl.java
│   ├── RagSecurity.java
│   └── RerankingServiceImpl.java
└── tools
    └── KnowledgeSearchTool.java
```

## Troubleshooting

- **Application cannot connect to PostgreSQL:** verify the PostgreSQL container or service is running and port `5433` is mapped correctly.
- **PGVector errors:** confirm that the database image or installation includes the `vector` extension.
- **OpenAI authentication failures:** verify `openai.api.key` or `OPENAI_API_KEY`.
- **PDF extraction returns no text:** the PDF may contain only scanned images or unsupported encoding.
- **Duplicate upload:** the same READY document content can be detected by checksum and returned as a duplicate.
- **Swagger UI not reachable:** ensure the application is running on port `8080` and check the OpenAPI dependency configuration.
