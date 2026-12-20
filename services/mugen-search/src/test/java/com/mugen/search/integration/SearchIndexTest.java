package com.mugen.search.integration;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import com.mugen.search.index.SearchIndex;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

@IntegrationTest
class SearchIndexTest {

    @Autowired private SearchIndex searchIndex;
    @Autowired private ElasticsearchClient elasticsearch;

    /** Guessed mappings answer queries wrongly with a 200, so the write has to be what fails. */
    @Test
    void aFieldTheMappingDoesNotNameIsRefused() {
        assertThatExceptionOfType(ElasticsearchException.class)
                .isThrownBy(() -> write(UUID.randomUUID().toString(), Map.of("unplanned", "value")))
                .satisfies(refused -> assertThat(refused.error().type()).isEqualTo("strict_dynamic_mapping_exception"));
    }

    @Test
    void aRestartKeepsWhatWasIndexed() throws IOException {
        String id = UUID.randomUUID().toString();
        write(id, Map.of("id", id));

        searchIndex.createIfMissing();

        assertThat(elasticsearch.exists(request -> request.index(SearchIndex.NAME).id(id)).value()).isTrue();
    }

    private void write(String id, Map<String, String> document) throws IOException {
        elasticsearch.index(request -> request.index(SearchIndex.NAME).id(id).document(document));
    }
}
