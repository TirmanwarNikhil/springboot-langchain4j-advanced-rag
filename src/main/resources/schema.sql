
-- =====================================================
-- TABLE 1: DOCUMENT METADATA
-- =====================================================
-- Tracks uploaded documents and duplicate checks.
-- Must exist before child tables are created.

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS rag_documents (
    document_id VARCHAR(36) PRIMARY KEY,
    filename TEXT NOT NULL,
    checksum CHAR(64) NOT NULL UNIQUE,
    status VARCHAR(16) NOT NULL DEFAULT 'PROCESSING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =====================================================
-- TABLE 2: VECTOR ID MAPPING
-- =====================================================
-- Links PGVector embedding IDs to uploaded documents.

CREATE TABLE IF NOT EXISTS rag_document_vectors (
    document_id VARCHAR(36) NOT NULL
        REFERENCES rag_documents(document_id),
    vector_id TEXT PRIMARY KEY
);

-- =====================================================
-- TABLE 3: KEYWORD-SEARCHABLE CHUNKS
-- =====================================================
-- Stores the original text of each embedded chunk.
--
-- Why?
-- PGVector stores embeddings for semantic search.
-- PostgreSQL full-text search needs searchable text.

CREATE TABLE IF NOT EXISTS rag_document_chunks (
    vector_id TEXT PRIMARY KEY,

    document_id VARCHAR(36) NOT NULL
        REFERENCES rag_documents(document_id)
        ON DELETE CASCADE,

    chunk_text TEXT NOT NULL
);

-- =====================================================
-- INDEX: SPEED UP KEYWORD SEARCH
-- =====================================================

CREATE INDEX IF NOT EXISTS idx_rag_chunks_fts
ON rag_document_chunks
USING GIN (
    to_tsvector('english', chunk_text)
);
