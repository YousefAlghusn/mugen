package com.mugen.search.integration;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.mugen.search.index.SearchDocument;
import com.mugen.search.index.SearchIndex;
import com.mugen.search.index.SearchType;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class SearchDocumentTest {

    @Autowired private ElasticsearchClient elasticsearch;

    /** Every field set, so one the strict mapping does not name, or maps as another type, fails the write. */
    @Test
    void theIndexAcceptsEveryFieldAndGivesItBackUnchanged() throws IOException {
        SearchDocument document = new SearchDocument(UUID.randomUUID(), SearchType.POST,
                Instant.parse("2026-12-20T10:15:30.123456Z"), "kaneki", "Ken Kaneki", "Black goat's egg");
        String id = document.id().toString();

        elasticsearch.index(request -> request.index(SearchIndex.NAME).id(id).document(document));

        assertThat(elasticsearch.get(request -> request.index(SearchIndex.NAME).id(id), SearchDocument.class).source())
                .isEqualTo(document);
    }
}
