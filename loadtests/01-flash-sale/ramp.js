/**
 * Ramp: climb concurrency. Override peaks with env vars.
 *
 *   -e VUS=20          max buyers at the peak (default 100)
 *   -e STOCK=50        starting stock
 *   -e SLEEP=0.05      pause between requests per VU (seconds)
 *
 * Example (gentle):
 *   $env:VUS=10; $env:STOCK=50; .\dev.ps1 bench ramp
 *
 * Example (break it):
 *   $env:VUS=80; $env:STOCK=20; .\dev.ps1 bench ramp
 */
import { sleep } from "k6";
import { resetStock, reserveOne, productSnapshot } from "./lib.js";

const peak = Number(__ENV.VUS || 10);
const stock = Number(__ENV.STOCK || 1000); 
const think = Number(__ENV.SLEEP || 0.05); // seconds between each buy attempt per VU

export const options = {
  stages: [
    { duration: "15s", target: Math.max(1, Math.floor(peak * 0.5)) }, // ramp up to 50% of peak
    // { duration: "10s", target: Math.max(1, Math.floor(peak * 0.5)) },
    // { duration: "10s", target: peak },
    // { duration: "5s", target: 0 },
  ],
};

export function setup() {
  console.log(`RAMP: peak VUs=${peak} STOCK=${stock} SLEEP=${think}`);
  resetStock(stock);
}

export default function () {
  reserveOne();
  sleep(think);
}

export function teardown() {
  const res = productSnapshot();
  console.log("FINAL PRODUCT (look at invariantDrift): " + res.body);
}
