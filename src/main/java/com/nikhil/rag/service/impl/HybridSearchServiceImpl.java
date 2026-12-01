package com.nikhil.rag.service.impl;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.nikhil.rag.dto.RequestResponseDto.RankedHit;
import com.nikhil.rag.dto.RequestResponseDto.SearchHit;
import com.nikhil.rag.service.HybridSearchService;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;

@Service
public class HybridSearchServiceImpl implements HybridSearchService {
	private final JdbcTemplate jdbc;
	private final EmbeddingModel embeddingModel;
	private final EmbeddingStore<TextSegment> embeddingStore;

	public HybridSearchServiceImpl(JdbcTemplate jdbc, EmbeddingModel embeddingModel,
			EmbeddingStore<TextSegment> embeddingStore) {

		this.jdbc = jdbc;
		this.embeddingModel = embeddingModel;
		this.embeddingStore = embeddingStore;
	}

	// Hybrid search
	public List<SearchHit> search(String question) {
		// validate question
		// execute keyword search
		// execute vector search
		// combine result using RRF
		// sort combined result
		// return the best 4,5,6 chunks
		if (question == null || question.isBlank()) {

			throw new IllegalArgumentException("Question is required");
		}

		List<SearchHit> keywordResults = keywordSearch(question);

		List<SearchHit> vectorResults = vectorSearch(question);

		Map<String, RankedHit> merged = new HashMap<>();
		addRrfScores(merged, keywordResults);
		addRrfScores(merged, vectorResults);

		return merged.values().stream().sorted(Comparator.comparingDouble(RankedHit::rrfScore).reversed()

		).limit(10).map(item -> new SearchHit(

				item.hit().text(),

				item.hit().source(),

				item.hit().documentId(),

				item.rrfScore()))

				// Convert the stream to a List.
				.toList();

	}

	private List<SearchHit> vectorSearch(String question) {
		var embedding = embeddingModel.embed(question).content();

		var request = EmbeddingSearchRequest.builder().queryEmbedding(embedding).maxResults(10).minScore(0.5).build();

		return embeddingStore.search(request).matches().stream()
				.map(match -> new SearchHit(match.embedded().text(), match.embedded().metadata().getString("source"),
						match.embedded().metadata().getString("documentId"), match.score()))
				.toList();

	}

	private List<SearchHit> keywordSearch(String question) {

		String sql = """
				SELECT c.chunk_text,
				       d.filename,
				       c.document_id,
				       ts_rank(
				           to_tsvector('english', c.chunk_text),
				           plainto_tsquery('english', ?)
				       ) AS rank_score
				FROM rag_document_chunks c
				JOIN rag_documents d
				  ON d.document_id = c.document_id
				WHERE d.status = 'READY'
				  AND to_tsvector('english', c.chunk_text)
				      @@ plainto_tsquery('english', ?)
				ORDER BY rank_score DESC
				LIMIT 10
				""";

		return jdbc.query(sql, (rs, rowNum) -> new SearchHit(rs.getString("chunk_text"), rs.getString("filename"),
				rs.getString("document_id"), rs.getDouble("rank_score")), question, question);
	}

	// Reciprocal Rank fusion
	private void addRrfScores(Map<String, RankedHit> merged, List<SearchHit> keywordResults) {
		int k = 60;
		for (int i = 0; i < keywordResults.size(); i++) {

			SearchHit hit = keywordResults.get(i);

			// Identify a chunk by document and content.
			String key = hit.documentId() + "\u0000" + hit.text();

			// Rank starts at 1, not 0.
			int rank = i + 1;

			// RRF formula: 1 / (k + rank)
			double contribution = 1.0 / (k + rank);

			RankedHit previous = merged.get(key);

			double total = contribution;

			if (previous != null) {
				total += previous.rrfScore();
			}

			merged.put(key, new RankedHit(hit, total));
		}

	}

}
