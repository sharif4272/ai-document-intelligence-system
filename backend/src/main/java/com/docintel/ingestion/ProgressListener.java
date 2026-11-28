package com.docintel.ingestion;

/** Callback so long-running parsers (e.g. a 1000-page PDF) can report progress to the UI. */
@FunctionalInterface
public interface ProgressListener {

    ProgressListener NONE = (done, total) -> { };

    void onProgress(int done, int total);
}
