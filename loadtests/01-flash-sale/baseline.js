/**
 * Baseline: tiny fixed load. Override with -e VUS / DURATION / STOCK.
 */
import { sleep } from "k6";
import { resetStock, reserveOne, productSnapshot } from "./lib.js";

const vus = Number(__ENV.VUS || 3);
const duration = __ENV.DURATION || "1m";
const stock = Number(__ENV.STOCK || 100);
const think = Number(__ENV.SLEEP || 0.2);

export const options = {
  vus,
  duration,
};

export function setup() {
  console.log(`BASELINE: VUS=${vus} DURATION=${duration} STOCK=${stock}`);
  resetStock(stock);
}

export default function () {
  reserveOne();
  sleep(think);
}

export function teardown() {
  const res = productSnapshot();
  console.log("FINAL PRODUCT: " + res.body);
}
