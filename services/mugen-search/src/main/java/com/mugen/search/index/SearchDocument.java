package com.mugen.search.index;

import java.util.UUID;

/**
 * What the index holds for a user or a post. A field is null when the type does not have
 * it, or when the event that carries it has not arrived yet.
 *
 * @param content a post's preview, which is all of its text the index sees
 */
public record SearchDocument(
        UUID id,
        SearchType type,
        String username,
        String displayName,
        String content
) {
}
