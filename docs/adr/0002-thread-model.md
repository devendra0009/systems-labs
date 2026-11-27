# ADR 0002 — Thread model

**Status:** Accepted for v1  
**Module:** 01-flash-sale  
**Date:** 2026-11-20

## Context

Each HTTP request may block on JDBC. Thread model affects throughput and how connection pools saturate.

## Options

1. **Platform thread pool** (Tomcat workers)  
2. **Virtual threads** (Java 21)

## Decision

**v1: platform threads only.** Introduce virtual threads in a later version after we understand pool wait and blocking behavior.

## Tradeoff

Platform threads are familiar and easy to reason about; under high concurrency they burn stack memory and block pool threads on IO. Virtual threads scale blocking IO better but can hide “too many concurrent DB calls” unless the pool is sized carefully.

## Settled by (metrics)

- Throughput (reserve RPS)  
- p99 latency  
- Hikari connection wait time / active connections
