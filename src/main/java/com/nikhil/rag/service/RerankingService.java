package com.nikhil.rag.service;

import java.util.List;

import com.nikhil.rag.dto.RequestResponseDto.SearchHit;

public interface RerankingService {
	
	List<SearchHit>rerank(String question, List<SearchHit> candidates, int topK);

}
