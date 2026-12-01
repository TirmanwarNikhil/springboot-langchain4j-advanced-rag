package com.nikhil.rag.service;

import java.io.IOException;
import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.nikhil.rag.dto.RequestResponseDto.AskResponse;
import com.nikhil.rag.dto.RequestResponseDto.DocumentInfo;
import com.nikhil.rag.dto.RequestResponseDto.SearchResult;
import com.nikhil.rag.dto.RequestResponseDto.UploadResponse;

public interface DocumentService {

	UploadResponse upload(MultipartFile file) throws IOException;
	List<DocumentInfo> listDocuments();
	List<SearchResult> search(String question);
	AskResponse ask(String question);
	boolean delete(String documentId);
	UploadResponse replace(String documentId, MultipartFile replacement) throws IOException;
}
