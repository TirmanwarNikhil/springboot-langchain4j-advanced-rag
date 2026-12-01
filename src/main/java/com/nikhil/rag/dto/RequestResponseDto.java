package com.nikhil.rag.dto;

import java.time.OffsetDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

public class RequestResponseDto {

	public record UploadResponse(String documentId, String filename, int chunks, String status) {
	}

	public record SearchResult(String text, double score, String source, String documentId) {
	}

	public record DocumentInfo(String documentId, String filename, String status, OffsetDateTime createdAt) {
	}

	public record AskResponse(String question, String answer, List<SearchResult> sources) {
	}

	public record SearchHit(String text, String source, String documentId, double score) {
	}

	public record RankedHit(SearchHit hit, double rrfScore) {
	}

	public record ScoredHit(SearchHit hit, int relevanceScore) {
	}

	@Schema(description = "A natural-language question submitted to a RAG endpoint")
	public record AskRequest(
			@Schema(description = "Question to answer or use for retrieval", example = "Summarize the uploaded documents", requiredMode = Schema.RequiredMode.REQUIRED) String question) {
	}

	@Schema(description = "The answer produced by the agentic RAG workflow")
	public record AgenticAnswer(
			@Schema(description = "Agent-generated answer", example = "The requested information is ...") String answer) {
	}

	@Schema(description = "Details and ranked results from advanced hybrid document search")
	public record AdvancedSearchResponse(@Schema(description = "Original validated question") String originalQuestion,
			@Schema(description = "Question rewritten for improved retrieval") String rewrittenQuery,
			@Schema(description = "Number of candidate documents found before reranking") int candidatesFound,
			@Schema(description = "Final reranked search hits") List<SearchHit> results) {
	}

}
