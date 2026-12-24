package com.fmenezes.embeddings.demo.api;

import java.util.List;

public record IngestionResponse(
		String documentId,
		String filename,
		int contentLength,
		int chunksStored,
		List<String> chunkIds
) {
}
