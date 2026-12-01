package com.nikhil.rag.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.nikhil.rag.ai.service.AgenticRagAssistant;
import com.nikhil.rag.ai.service.KnowledgeAssistant;
import com.nikhil.rag.tools.KnowledgeSearchTool;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;

@Configuration
public class RagConfig {
	@Bean
	EmbeddingModel embeddingModel(@Value("${openai.api.key}") String key,
			@Value("${openai.embedding.model}") String model) {
		return OpenAiEmbeddingModel.builder().apiKey(key).modelName(model).build();
	}

	@Bean
	ChatModel chatModel(@Value("${openai.api.key}") String key, @Value("${openai.model}") String model) {
		return OpenAiChatModel.builder().apiKey(key).modelName(model).build();
	}

	@Bean
	KnowledgeAssistant knowledgeAssistant(ChatModel chatModel) {
		return AiServices.builder(KnowledgeAssistant.class).chatModel(chatModel).build();
	}

	@Bean
	AgenticRagAssistant agenticRagAssistant(ChatModel chatModel, KnowledgeSearchTool tool) {
		return AiServices.builder(AgenticRagAssistant.class).chatModel(chatModel).tools(tool).build();
	}

	@Bean
	EmbeddingStore<TextSegment> embeddingStore(@Value("${rag.pgvector.host}") String host,
			@Value("${rag.pgvector.port}") int port, @Value("${rag.pgvector.database}") String database,
			@Value("${rag.pgvector.user}") String user, @Value("${rag.pgvector.password}") String password,
			@Value("${rag.pgvector.table}") String table, @Value("${rag.pgvector.dimension}") int dimension) {
		return PgVectorEmbeddingStore.builder().host(host).port(port).database(database).user(user).password(password)
				.table(table).dimension(dimension).createTable(true).build();
	}

}
