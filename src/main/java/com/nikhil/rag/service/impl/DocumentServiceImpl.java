package com.nikhil.rag.service.impl;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.nikhil.rag.ai.service.KnowledgeAssistant;
import com.nikhil.rag.dto.RequestResponseDto.AskResponse;
import com.nikhil.rag.dto.RequestResponseDto.DocumentInfo;
import com.nikhil.rag.dto.RequestResponseDto.SearchResult;
import com.nikhil.rag.dto.RequestResponseDto.UploadResponse;
import com.nikhil.rag.service.DocumentService;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.parser.TextDocumentParser;
import dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;

@Service
public class DocumentServiceImpl implements DocumentService {
	private final EmbeddingModel embeddingModel;
	private final EmbeddingStore<TextSegment> embeddingStore;
	private final JdbcTemplate jdbc;
	private final KnowledgeAssistant assistant;

	public DocumentServiceImpl(EmbeddingModel embeddingModel, EmbeddingStore<TextSegment> embeddingStore,
			JdbcTemplate jdbc, KnowledgeAssistant assistant) {
		this.embeddingModel = embeddingModel;
		this.embeddingStore = embeddingStore;
		this.jdbc = jdbc;
		this.assistant = assistant;
	}

	public UploadResponse upload(MultipartFile file) throws IOException {
		if (file.isEmpty()) {
			throw new IllegalArgumentException("Empty file");
		}

		String filename = Optional.ofNullable(file.getOriginalFilename()).orElse("upload");

		String lower = filename.toLowerCase(Locale.ROOT);

		DocumentParser parser = lower.endsWith(".pdf") ? new ApachePdfBoxDocumentParser()
				: lower.endsWith(".txt") ? new TextDocumentParser() : null;

		if (parser == null) {
			throw new IllegalArgumentException("Only PDF and TXT supported");
		}

		byte[] bytes = file.getBytes();

		String checksum = sha256(bytes);

		List<String> existing = jdbc.queryForList("""
				SELECT document_id
				FROM rag_documents
				WHERE checksum = ? AND status = 'READY'
				""", String.class, checksum);

		if (!existing.isEmpty()) {
			return new UploadResponse(existing.getFirst(), filename, 0, "duplicate");
		}

		String documentId = UUID.randomUUID().toString();

		Document document = parser.parse(new ByteArrayInputStream(bytes));

		if (document.text().isBlank()) {
			throw new IllegalArgumentException("No extractable text");
		}

		document.metadata().put("source", filename);
		document.metadata().put("documentId", documentId);

		List<TextSegment> chunks = DocumentSplitters.recursive(300, 30).split(document);

		if (chunks.isEmpty()) {
			throw new IllegalArgumentException("No text chunks generated");
		}

		try {
			jdbc.update("""
					INSERT INTO rag_documents
					(document_id, filename, checksum)
					VALUES (?, ?, ?)
					""", documentId, filename, checksum);

		} catch (DuplicateKeyException ex) {
			String id = jdbc.queryForObject("""
					SELECT document_id
					FROM rag_documents
					WHERE checksum = ?
					""", String.class, checksum

			);
			return new UploadResponse(id, filename, 0, "duplicate_or_processing");

		}

		List<String> ids = List.of();
		try {
			var embeddings = embeddingModel.embedAll(chunks).content();
			ids = embeddingStore.addAll(embeddings, chunks);
			for (String id : ids) {
				jdbc.update("""
						INSERT INTO rag_document_vectors
						(document_id, vector_id)
						VALUES (?, ?)
						""", documentId, id);

			}
			jdbc.update("""
					UPDATE rag_documents
					SET status = 'READY'
					WHERE document_id = ?
					""", documentId);

			return new UploadResponse(documentId, filename, chunks.size(), "ingested");
		} catch (RuntimeException e) {
			if (!ids.isEmpty()) {
				try {
					embeddingStore.removeAll(ids);

				} catch (RuntimeException cleanup) {

					// Preserve the cleanup failure as
					// additional diagnostic information.
					e.addSuppressed(cleanup);
				}
			}

			// Delete any vector-ID mappings inserted so far.
			jdbc.update("""
					DELETE FROM rag_document_vectors
					WHERE document_id = ?
					""", documentId);

			// Delete the document tracking record.
			jdbc.update("""
					DELETE FROM rag_documents
					WHERE document_id = ?
					""", documentId);

			// Propagate the original error to the caller.
			throw e;

		}

	}

	public List<DocumentInfo> listDocuments() {
		return jdbc.query("""
				SELECT document_id, filename, status, created_at
				FROM rag_documents
				ORDER BY created_at DESC
				""",

				// rs represents the current database row.
				// row is the row number (not used here).
				(rs, row) -> new DocumentInfo(rs.getString("document_id"), rs.getString("filename"),
						rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class)));

	}

	public List<SearchResult> search(String question) {
		if (question == null || question.isBlank()) {
			throw new IllegalArgumentException("Question required");
		}

		var embedding = embeddingModel.embed(question).content();

		var request = EmbeddingSearchRequest.builder().queryEmbedding(embedding).maxResults(5).minScore(0.5).build();

		return embeddingStore.search(request).matches().stream()
				.map(match -> new SearchResult(match.embedded().text(), match.score(),
						match.embedded().metadata().getString("source"),
						match.embedded().metadata().getString("documentId")))
				.toList();

	}

	public AskResponse ask(String question) {

		List<SearchResult> matches = search(question);
		if (matches.isEmpty()) {
			return new AskResponse(question, "I don't know based on the uploaded documents.", matches);
		}
		StringBuilder context = new StringBuilder();

		for (int i = 0; i < matches.size(); i++) {

			SearchResult match = matches.get(i);
			context.append("[Source ").append(i + 1).append(": ").append(match.source()).append("]\n")
					.append(match.text()).append("\n\n");

		}
		String answer = assistant.answer(question, context.toString());
		return new AskResponse(question, answer, matches);

	}

	public boolean delete(String documentId) {

		// STEP 1: Find all vector IDs for this document.
		//
		// One document can have multiple embeddings
		// because it was split into multiple chunks.
		List<String> ids = jdbc.queryForList("""
				SELECT vector_id
				FROM rag_document_vectors
				WHERE document_id = ?
				""", String.class, documentId);

		// STEP 2: Check whether the document exists.
		Integer count = jdbc.queryForObject("""
				SELECT count(*)
				FROM rag_documents
				WHERE document_id = ?
				""", Integer.class, documentId);

		// If the document doesn't exist,
		// return false so the controller can return 404.
		if (count == null || count == 0) {
			return false;
		}

		// STEP 3: Remove the actual embeddings from PGVector.
		//
		// This is the most important operation.
		//
		// Deleting only the document tracking row
		// would leave outdated vectors in the vector store.
		if (!ids.isEmpty()) {
			embeddingStore.removeAll(ids);
		}

		// STEP 4: Delete the vector-ID mappings.
		//
		// We delete these first because they reference
		// rag_documents through a foreign key.
		jdbc.update("""
				DELETE FROM rag_document_vectors
				WHERE document_id = ?
				""", documentId);

		// STEP 5: Delete the document metadata record.
		jdbc.update("""
				DELETE FROM rag_documents
				WHERE document_id = ?
				""", documentId);

		// Tell the controller deletion succeeded.
		return true;
	}

	public UploadResponse replace(String documentId, MultipartFile replacement) throws IOException {

		// STEP 1: Verify that the original document exists.
		Integer count = jdbc.queryForObject("""
				SELECT count(*)
				FROM rag_documents
				WHERE document_id = ?
				""", Integer.class, documentId);

		if (count == null || count == 0) {
			throw new NoSuchElementException("Document not found: " + documentId);
		}

		// STEP 2: Check that the replacement is not empty.
		if (replacement.isEmpty()) {
			throw new IllegalArgumentException("Empty replacement file");
		}

		// STEP 3: Read and normalize the replacement filename.
		String name = Optional.ofNullable(replacement.getOriginalFilename()).orElse("").toLowerCase(Locale.ROOT);

		// STEP 4: Accept only PDF and TXT.
		if (!(name.endsWith(".pdf") || name.endsWith(".txt"))) {
			throw new IllegalArgumentException("Only PDF and TXT supported");
		}

		// STEP 5: Delete the old document.
		//
		// This removes:
		// - Its embeddings from PGVector
		// - Its vector-ID mappings
		// - Its document tracking record
		delete(documentId);

		// STEP 6: Ingest the replacement as a new document.
		//
		// upload() handles parsing, chunking,
		// embedding generation and tracking.
		//
		// The returned UUID will be different
		// from the old document ID.
		return upload(replacement);
	}

	private static String sha256(byte[] bytes) {
		try {

			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}

		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}
