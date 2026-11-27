package com.systemslab.cache;

public record CacheLabStats(
    long dbHits,
    long redisHits,
    long redisMisses,
    long lastLatencyMs,
    String mode,
    String redisKey,
    boolean redisKeyPresent
) {}
