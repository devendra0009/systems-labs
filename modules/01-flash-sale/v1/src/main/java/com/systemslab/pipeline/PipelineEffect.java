package com.systemslab.pipeline;

/** One “partner notified” side effect for the Module 03 lab UI. */
public record PipelineEffect(
    String jobId,
    String mode,
    String detail,
    long completedAtEpochMs,
    long workMs) {}
