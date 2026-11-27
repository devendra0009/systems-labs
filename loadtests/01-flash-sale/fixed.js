/**
 * Fixed concurrency — easiest way to CONTROL how many buyers hit at once.
 *
 * Examples:
 *   k6 run -e BASE_URL=http://localhost:8088 -e VUS=1  -e STOCK=20 -e DURATION=30s fixed.js
 *   k6 run -e BASE_URL=http://localhost:8088 -e VUS=5  -e STOCK=20 -e DURATION=30s fixed.js
 *   k6 run -e BASE_URL=http://localhost:8088 -e VUS=50 -e STOCK=20 -e DURATION=45s fixed.js
 *
 * Or via PowerShell:
 *   .\dev.ps1 bench fixed
 *   $env:VUS=20; $env:STOCK=10; $env:DURATION="40s"; .\dev.ps1 bench fixed
 */
import { sleep } from "k6";
import { resetStock, reserveOne, productSnapshot } from "./lib.js";

const vus = Number(__ENV.VUS || 1);
const duration = __ENV.DURATION || "5s";
const stock = Number(__ENV.STOCK || 20);
const think = Number(__ENV.SLEEP || 1); // seconds between each buy attempt per VU

export const options = {
  vus,
  duration,
};

export function setup() {
  console.log(
    `CONTROL: VERSION=${__ENV.VERSION || "v1"} VUS=${vus} DURATION=${duration} STOCK=${stock} SLEEP=${think}`
  );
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
