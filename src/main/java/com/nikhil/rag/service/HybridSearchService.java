package com.nikhil.rag.service;

import java.util.List;

import com.nikhil.rag.dto.RequestResponseDto.SearchHit;

public interface HybridSearchService {

	List<SearchHit> search(String question);

}
