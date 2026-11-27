# ADR 0006 — Allow negative stock in v1 (demo clarity)

**Status:** Accepted for v1  
**Module:** 01-flash-sale  
**Date:** 2026-11-20

## Context

Strategy A can oversell. A DB `CHECK (stock >= 0)` turns some oversells into errors; allowing negative stock makes the bug obvious on a Grafana gauge.

## Options

1. Keep `CHECK (stock >= 0)` — failures surface as SQL errors  
2. **Omit the check** — stock can go negative; drift gauge tells the story  

## Decision

**v1: omit non-negative CHECK** so `flashsale_stock_gauge` can go below zero. Reintroduce the check when we adopt a correct strategy (B+).

## Tradeoff

Clearer teaching demo vs temporarily weaker schema. Production systems should not allow negative stock.

## Settled by (metrics)

- Visibility of oversell in one panel (`stock` / `invariant_drift`)  
- Still track HTTP/SQL error rates for comparison
