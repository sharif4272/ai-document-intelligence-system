package com.docintel.search;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Vector maths used by the in-Java semantic search (when pgvector is not installed). */
class EmbeddingMathTest {

    @Test
    void cosineSimilarity() {
        float[] query = {1f, 0f, 1f};
        double norm = Math.sqrt(2);
        assertThat(EmbeddingService.cosine(query, norm, new Object[]{1f, 0f, 1f})).isCloseTo(1.0, within(1e-9));
        assertThat(EmbeddingService.cosine(query, norm, new Object[]{0f, 1f, 0f})).isCloseTo(0.0, within(1e-9));
        assertThat(EmbeddingService.cosine(query, norm, new Object[]{-1f, 0f, -1f})).isCloseTo(-1.0, within(1e-9));
    }

    @Test
    void mismatchedDimensionsScoreZero() {
        assertThat(EmbeddingService.cosine(new float[]{1f, 2f}, Math.sqrt(5), new Object[]{1f})).isZero();
    }

    @Test
    void literalsForBothStorageModes() {
        float[] v = {0.5f, -1f};
        assertThat(EmbeddingService.toLiteral(v, '[', ']')).isEqualTo("[0.5,-1.0]");
        assertThat(EmbeddingService.toLiteral(v, '{', '}')).isEqualTo("{0.5,-1.0}");
    }
}
