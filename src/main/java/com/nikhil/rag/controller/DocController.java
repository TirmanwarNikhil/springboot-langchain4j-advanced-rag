package com.nikhil.rag.controller;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.nikhil.rag.ai.service.AgenticRagAssistant;
import com.nikhil.rag.dto.RequestResponseDto.AdvancedSearchResponse;
import com.nikhil.rag.dto.RequestResponseDto.AgenticAnswer;
import com.nikhil.rag.dto.RequestResponseDto.AskRequest;
import com.nikhil.rag.dto.RequestResponseDto.AskResponse;
import com.nikhil.rag.dto.RequestResponseDto.DocumentInfo;
import com.nikhil.rag.dto.RequestResponseDto.SearchHit;
import com.nikhil.rag.dto.RequestResponseDto.SearchResult;
import com.nikhil.rag.dto.RequestResponseDto.UploadResponse;
import com.nikhil.rag.service.DocumentService;
import com.nikhil.rag.service.HybridSearchService;
import com.nikhil.rag.service.QueryRewriteService;
import com.nikhil.rag.service.RerankingService;
import com.nikhil.rag.service.impl.RagSecurity;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/documents")
@Tag(name = "Documents", description = "Document upload, retrieval, search, and RAG operations")
public class DocController {
	private final DocumentService service;
	private final AgenticRagAssistant agenticRagAssistant;
	private final HybridSearchService hybridSearchService;

	private final QueryRewriteService queryRewriteService;
	private final RerankingService rerankingService;
	private final RagSecurity ragSecurityService;

	public DocController(DocumentService service, AgenticRagAssistant agenticRagAssistant,
			QueryRewriteService queryRewriteService, HybridSearchService hybridSearchService,
			RerankingService rerankingService, RagSecurity ragSecurityService) {
		this.service = service;
		this.agenticRagAssistant = agenticRagAssistant;
		this.queryRewriteService = queryRewriteService;
		this.hybridSearchService = hybridSearchService;
		this.rerankingService = rerankingService;
		this.ragSecurityService = ragSecurityService;
	}

	@PostMapping(value = "/upload", consumes = "multipart/form-data")
	@Operation(summary = "Upload a document", description = "Uploads a document and indexes it for subsequent search and RAG queries.")
	@ApiResponses({ @ApiResponse(responseCode = "200", description = "Document uploaded successfully"),
			@ApiResponse(responseCode = "400", description = "Invalid or missing file", content = @Content),
			@ApiResponse(responseCode = "500", description = "Document processing failed", content = @Content) })
	public UploadResponse upload(
			@Parameter(description = "Document file to upload", required = true, content = @Content(mediaType = "multipart/form-data")) @RequestParam("file") MultipartFile file)
			throws IOException {
		return service.upload(file);
	}

	@GetMapping
	@Operation(summary = "List documents", description = "Returns metadata for all documents in the RAG store.")
	@ApiResponses({ @ApiResponse(responseCode = "200", description = "Documents retrieved successfully"),
			@ApiResponse(responseCode = "500", description = "Unable to retrieve documents", content = @Content) })
	public List<DocumentInfo> list() {
		return service.listDocuments();
	}

	@GetMapping("/search")
	@Operation(summary = "Search documents", description = "Performs a document search using the supplied natural-language question.")
	@ApiResponses({ @ApiResponse(responseCode = "200", description = "Search completed successfully"),
			@ApiResponse(responseCode = "400", description = "Question is missing or invalid", content = @Content) })
	public List<SearchResult> search(
			@Parameter(description = "Natural-language search question", required = true, example = "What are the document requirements?") @RequestParam("question") String question) {
		return service.search(question);
	}

	@PostMapping("/ask")
	@Operation(summary = "Ask a RAG question", description = "Answers a question using the indexed documents.")
	@ApiResponses({ @ApiResponse(responseCode = "200", description = "Answer generated successfully"),
			@ApiResponse(responseCode = "400", description = "Question is missing or invalid", content = @Content),
			@ApiResponse(responseCode = "404", description = "Requested resource was not found", content = @Content) })
	public AskResponse ask(
			@Parameter(description = "Question request", required = true) @RequestBody AskRequest request) {
		return service.ask(request.question());
	}

	@PutMapping(value = "/{id}", consumes = "multipart/form-data")
	@Operation(summary = "Replace a document", description = "Replaces an existing document and refreshes its indexed content.")
	@ApiResponses({ @ApiResponse(responseCode = "200", description = "Document replaced successfully"),
			@ApiResponse(responseCode = "400", description = "Invalid document id or missing file", content = @Content),
			@ApiResponse(responseCode = "404", description = "Document not found", content = @Content),
			@ApiResponse(responseCode = "500", description = "Document processing failed", content = @Content) })
	public UploadResponse replace(
			@Parameter(description = "Identifier of the document to replace", required = true) @PathVariable String id,
			@Parameter(description = "New document file", required = true, content = @Content(mediaType = "multipart/form-data")) @RequestParam("file") MultipartFile file)
			throws IOException {
		return service.replace(id, file);
	}

	@PostMapping("/agentic-ask")
	@Operation(summary = "Ask using agentic RAG", description = "Uses the agentic RAG assistant to determine actions and answer the supplied question.")
	@ApiResponses({ @ApiResponse(responseCode = "200", description = "Agentic answer generated successfully"),
			@ApiResponse(responseCode = "400", description = "Question is missing or invalid", content = @Content),
			@ApiResponse(responseCode = "500", description = "Agent processing failed", content = @Content) })
	public AgenticAnswer agenticAsk(
			@Parameter(description = "Question request", required = true) @RequestBody AskRequest request) {

		if (request == null || request.question() == null || request.question().isBlank()) {

			throw new IllegalArgumentException("Question is required");
		}

		String answer = agenticRagAssistant.takeAction(request.question());

		return new AgenticAnswer(answer);
	}

	@PostMapping("/advanced-search")
	@Operation(summary = "Perform advanced hybrid search", description = "Validates and rewrites the question, runs hybrid search with reciprocal rank fusion, and reranks the candidates.")
	@ApiResponses({ @ApiResponse(responseCode = "200", description = "Advanced search completed successfully"),
			@ApiResponse(responseCode = "400", description = "Question is missing or rejected by security validation", content = @Content),
			@ApiResponse(responseCode = "500", description = "Search or reranking failed", content = @Content) })
	public AdvancedSearchResponse advancedSearch(
			@Parameter(description = "Question to validate, rewrite, search, and rerank", required = true) @RequestBody AskRequest request) {

		// STEP 1: Validate original question.
		String question = ragSecurityService.validateQuestion(request.question());

		// STEP 2: Rewrite for better retrieval.
		String rewritten = queryRewriteService.rewrite(question);

		// STEP 3: Hybrid search + RRF.
		List<SearchHit> candidates = hybridSearchService.search(rewritten);

		// STEP 4: Rerank against original question.
		List<SearchHit> best = rerankingService.rerank(question, candidates, 5);

		// STEP 5: Return results for inspection.
		return new AdvancedSearchResponse(question, rewritten, candidates.size(), best);
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<?> badRequest(IllegalArgumentException ex) {

		return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(NoSuchElementException.class)
	public ResponseEntity<?> notFound(NoSuchElementException ex) {

		return ResponseEntity.status(404).body(Map.of("error", ex.getMessage()));
	}

}
