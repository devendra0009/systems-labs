/**
 * Spike: sudden jump to VUS. Override with -e VUS / STOCK / SLEEP.
 */
import { sleep } from "k6";
import { resetStock, reserveOne, productSnapshot } from "./lib.js";

const peak = Number(__ENV.VUS || 150);
const stock = Number(__ENV.STOCK || 30);
const think = Number(__ENV.SLEEP || 0.01);

export const options = {
  stages: [
    { duration: "5s", target: Math.min(5, peak) },
    { duration: "15s", target: peak },
    { duration: "30s", target: peak },
    { duration: "10s", target: 0 },
  ],
};

export function setup() {
  console.log(`SPIKE: peak VUs=${peak} STOCK=${stock} SLEEP=${think}`);
  resetStock(stock);
}

export default function () {
  reserveOne();
  sleep(think);
}

export function teardown() {
  const res = productSnapshot();
  console.log("FINAL PRODUCT AFTER SPIKE: " + res.body);
}
