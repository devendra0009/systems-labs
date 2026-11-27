/**
 * Short soak for v1 (15m). Look for drift growth / memory issues.
 * k6 run loadtests/01-flash-sale/soak.js
 */
import { sleep } from "k6";
import { resetStock, reserveOne, productSnapshot } from "./lib.js";

export const options = {
  vus: 20,
  duration: "15m",
};

export function setup() {
  resetStock(Number(__ENV.STOCK || 100));
}

export default function () {
  reserveOne();
  sleep(0.1);
}

export function teardown() {
  const res = productSnapshot();
  console.log("FINAL PRODUCT AFTER SOAK: " + res.body);
}
