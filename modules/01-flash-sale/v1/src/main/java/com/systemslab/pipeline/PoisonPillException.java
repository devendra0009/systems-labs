package com.systemslab.pipeline;

/** Thrown when a poison payload is consumed and DLQ is off — retries stick the partition. */
public class PoisonPillException extends RuntimeException {

  private final String jobId;

  public PoisonPillException(String jobId, String message) {
    super(message);
    this.jobId = jobId;
  }

  public String getJobId() {
    return jobId;
  }
}
