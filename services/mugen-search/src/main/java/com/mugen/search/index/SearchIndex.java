package com.mugen.search.index;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;

/** The one index users and posts share, created from {@code elasticsearch/search-index.json}. */
@Slf4j
@Component
@RequiredArgsConstructor
public class SearchIndex {

    public static final String NAME = "mugen-search";

    private static final ClassPathResource DEFINITION = new ClassPathResource("elasticsearch/search-index.json");
    private static final String ALREADY_EXISTS = "resource_already_exists_exception";

    private final ElasticsearchClient elasticsearch;

    /**
     * Runs before any Kafka listener starts: a document written first would make
     * Elasticsearch create the index itself, with guessed mappings.
     */
    @PostConstruct
    public void createIfMissing() throws IOException {
        try (InputStream definition = DEFINITION.getInputStream()) {
            elasticsearch.indices().create(request -> request.index(NAME).withJson(definition));
            log.info("Search index created index={}", NAME);
        } catch (ElasticsearchException refused) {
            // Asking first would leave a gap for a second instance to create it in.
            if (!ALREADY_EXISTS.equals(refused.error().type())) {
                throw refused;
            }
        }
    }
}
