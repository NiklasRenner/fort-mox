package dk.renner.vault.ingest;

/** Published after a batch of files has been ingested, so derived data (e.g. the product table) can refresh. */
public record IngestFinishedEvent(int files) {}
