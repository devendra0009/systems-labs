/**
 * Chaos helper: generate load while you manually kill the app container.
 * k6 run loadtests/01-flash-sale/chaos.js
 *
 * In another terminal: docker kill systems-lab-flashsale-v1
 * Then restart and check idempotency / data.
 */
import { sleep } from "k6";
import { reserveOne, productSnapshot } from "./lib.js";

export const options = {
  vus: 40,
  duration: "2m",
};

export default function () {
  reserveOne();
  sleep(0.05);
}

export function teardown() {
  const res = productSnapshot();
  console.log("PRODUCT AFTER CHAOS WINDOW: " + res.body);
}
