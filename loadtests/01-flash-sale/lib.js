import http from "k6/http";
import { check } from "k6";
import { uuidv4 } from "https://jslib.k6.io/k6-utils/1.4.0/index.js";

export const BASE_URL = __ENV.BASE_URL || "http://localhost:8088";
/** Which lab column to hit: v1 | v15 | v2 */
export const VERSION = __ENV.VERSION || "v1";

const LAB_HEADERS = {
  "Content-Type": "application/json",
  "X-Lab-Client": "k6",
};

function lab(path) {
  return `${BASE_URL}/api/lab/${VERSION}${path}`;
}

export function resetStock(stock) {
  const res = http.post(lab("/product/reset"), JSON.stringify({ stock: stock }), {
    headers: LAB_HEADERS,
  });
  check(res, { "reset 200": (r) => r.status === 200 });
}

export function reserveOne() {
  const key = uuidv4();
  const res = http.post(lab("/reservations"), null, {
    headers: {
      ...LAB_HEADERS,
      "Idempotency-Key": key,
    },
    tags: { name: "reserve", version: VERSION },
  });
//  console.log("libb "+res);
  check(res, {
    "reserve 201 or 409": (r) => r.status === 201 || r.status === 409,
  });
  return res;
}

export function productSnapshot() {
  return http.get(lab("/product"));
}
