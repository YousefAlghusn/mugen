package com.mugen.search.index;

import java.time.Instant;
import java.util.UUID;

/**
 * What the index holds for a user or a post; a field the type does not have is null.
 *
 * @param createdAt when the user registered or the post was published
 * @param content   a post's preview, which is all of its text the index sees
 */
public record SearchDocument(
        UUID id,
        SearchType type,
        Instant createdAt,
        String username,
        String displayName,
        String content
) {
}
