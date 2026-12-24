package com.ones.api.domain.photos;

import java.util.List;

public record PhotoBatchEntryPage(List<PhotoBatchEntry> items, String nextToken) {}
