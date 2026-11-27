package com.systemslab.cache;

public record CatalogItem(
    String id,
    String name,
    String description,
    int priceCents,
    String source
) {}
