# DECISIONS

Decision points (D1–D6) and checkpoints (C1–C4). Each one was written before the part it covers was built.

---

## Checkpoints

### C1 — Why not a `Double`, and how 47.025 BDT is rounded

A `Double` is a binary fraction. Most decimal amounts can't be stored exactly in one.
`1,094.31` is really stored as `1094.30999999999994543…`, and `47.025` as `47.02499999999999857…`.
Each addition or multiplication adds a small error. The real danger is at a rounding boundary, where the answer
depends on which rounding method you happen to use (all checked in `jshell`):
`BigDecimal(47.025).setScale(2, HALF_UP)` gives **47.02**, because the stored value is just below the `.5`, while
`Math.round(47.025 * 100) / 100.0` gives 47.03. In the same way, `1.015 * 100` is `101.49999999999999`, so
`Math.round(1.015 * 100) / 100.0` gives **1.01** instead of 1.02. One poisha wrong on the VAT moves the payable
across a whole-taka boundary on some orders, and the totals stop matching the server or the tax report.
So all money is a `Long` count of poisha (1 BDT = 100 poisha), and percentages are basis points (5% = 500 bp).
Every calculation is exact integer arithmetic.

By hand, O3 (VAT 5% on a discounted subtotal of 940.50 BDT):

```
940.50 BDT                    = 94,050 poisha
VAT = 94,050 x 500 / 10,000   = 4,702.5 poisha        (exact value is 47.025 BDT)
half-up to the nearest poisha: 4,702.5 -> 4,703      (.5 rounds up)
VAT                           = 47.03 BDT
integer form: (94,050 x 500 + 5,000) / 10,000 = 47,030,000 / 10,000 = 4,703   (integer division drops the rest)
Total = 94,050 + 4,703 = 98,753 poisha = 987.53 BDT
Payable: half-up to whole BDT: (98,753 + 50) / 100 = 988 -> 988 BDT
```

### C2 — Card wrapper (`CardPaymentGateway.charge`) when the callback comes…

The wrapper creates a `CompletableDeferred<CardResult>`, calls `terminal.charge(amount, ref, cb)` **once**, and then
waits on the deferred for at most 15 s with `withTimeoutOrNull`. The caller has already saved the `ref` as a
`PENDING` card attempt in Room.

- **(a) once** — the callback (on the terminal's background thread) calls `deferred.complete(Approved/Declined)`.
  The wrapper returns that result. `PaymentCoordinator` updates the attempt row (only if it is still `PENDING`),
  and if the payable is now covered it writes the paid order.
- **(b) twice** — the second `complete()` returns `false` and is ignored (it is only counted for diagnostics).
  On top of that, the attempt is resolved under a mutex, and only while its row is still `PENDING`.
  Completing the order checks that the session is still `OPEN`. So a duplicate can never create a second payment
  or a second order (TC-13).
- **(c) never** — `withTimeoutOrNull(15 s)` returns `null`. The wrapper then calls `queryStatus(ref)` and does
  nothing else first. `APPROVED` → Approved, `DECLINED` → Declined, `NOT_FOUND` → Unknown. It never calls
  `charge()` again for that ref (TC-12: `attempts(ref) == 1`). An Unknown attempt blocks the other tenders.
  The cashier can either "Check again" (another `queryStatus`) or, if the terminal shows no charge,
  "Mark not charged" (we query once more first; this is allowed only while the status is still `NOT_FOUND`).
- **(d) after the coroutine was cancelled** — the wrapper stops waiting. A later callback completes a deferred that
  nobody awaits, which is harmless: no crash, no state change. The charge runs in an application-scoped coroutine,
  not `viewModelScope`, so rotating the screen does not cancel it. Only process death can. On the next launch,
  `PaymentCoordinator.recover()` finds every attempt still `PENDING` and resolves it with `queryStatus(ref)`,
  never with `charge()`. The unchanged `LegacyCardTerminal` runs in its own `:terminal` process behind AIDL, the way
  a real terminal is a separate device. So after our process dies, the terminal still remembers the charge and
  `queryStatus` returns the true answer (`APPROVED`), not `NOT_FOUND`.

### C3 — POST reached the server, app killed before reading the response

1. Before the kill, the order is already in Room as `PENDING_SYNC`. It was written in one transaction before "Done".
2. `SyncWorker` posts it. The fake server stores it under its `clientOrderId` (say `S-000007`) and persists that.
   Then our process dies, so the response is never read.
3. Room has not changed. We mark `SYNCED` only after reading a response, and we bump the attempt counter only on
   a failure we actually observed.
4. Next launch: WorkManager still holds the unique `order-sync` work and reschedules it, and `PosApp.onCreate`
   enqueues it as well (`APPEND_OR_REPLACE`). It runs once the network constraint is met.
5. The worker reads the `PENDING_SYNC` orders in `localId` (creation) order and rebuilds the same `OrderDto` from Room,
   with the same `clientOrderId`.
6. The server finds that `clientOrderId` and returns the same `serverOrderNo` with `duplicate = true`.
   It creates nothing new.
7. The app marks the order `SYNCED` with `S-000007`. The server still has exactly one order (TC-15).

### C4 — Phone says 19 November, app offline: which day?

The sale belongs to the **server's** business day: 20 November in TC-09. The app never reads the wall clock for
business logic. `ServerTimeKeeper` saved an anchor from the last API response: `(serverTime, elapsedRealtime, bootCount)`.
Now = `anchor.serverTime + (elapsedRealtime() − anchor.elapsedRealtime)`. `elapsedRealtime` is monotonic and does not
change when the cashier changes the clock, so the result is the server time even with no network. The business day is
that instant's date in `Asia/Dhaka` (the time zone comes from the catalog). The receipt number uses the same date.

---

## Decision points

### D1 — Server time, offline and across restarts

Every API response carries `serverTime`. I add half the round-trip time and pin it to `SystemClock.elapsedRealtime()`.
The anchor `(serverTime, elapsedRealtime, BOOT_COUNT, wallAtSync)` is saved in SharedPreferences.
`now = serverTime + (elapsed now − elapsed at sync)`. This survives app restarts and ignores changes to the phone's
clock. After a reboot `elapsedRealtime` resets. Then I estimate wall clock + the last known offset, never earlier than
the last server reading, and tag the order `ESTIMATED` until the next sync re-anchors.

### D2 — States, transitions, and what the cashier sees

- Checkout session: `OPEN` (payment screen, plus a "Payment in progress — Resume" banner on Sell) → `COMPLETED`
  (Done screen: receipt number and change) or `CANCELLED` (allowed only if no card money is approved, pending or unknown).
- Card attempt: `PENDING` ("Waiting for terminal…", other tenders locked) → `APPROVED` / `DECLINED` (reason shown) /
  `UNKNOWN` ("Check again" / "Mark not charged") → `VOIDED`.
- Order: `PENDING_SYNC` (orange "Waiting to sync") → `SYNCED` (green, server number). After 5 failed uploads it becomes
  `FAILED` (red, "Retry"). Retry → `PENDING_SYNC` with attempts reset to 0. No row is ever deleted.

### D3 — When the client id and the card ref are created and stored

The `clientId` (UUID) is created when the cashier taps **Checkout**. It is saved right then, in the
`checkout_sessions` row together with the frozen price breakdown, before any tender. For each card tap, the ref is
`<clientId>-C<n>`. It is inserted as a `PENDING` `card_attempts` row, and that write commits **before** `charge()` is
called. So after any crash we know every ref that might have been charged, and we only ever `queryStatus` it.
Once the payable is covered, one transaction writes `orders` + `order_lines` + `payments` with the same `clientId`,
and only then does the cashier see "Done".

### D4 — Split payment order, and a decline after cash

Card first, cash last. The app records cash only as the **closing** tender, and it must cover the whole remaining
amount. A card decline therefore never leaves recorded cash that would need a refund. If the cashier already took cash
physically and the card is then declined, nothing has been recorded. The remaining amount is still the full unpaid
balance, so they try another card or enter the cash tendered for all of it (the app shows the change).
TC-10: card 600 approved, then cash tendered 500 against the remaining 494 → change 6, one order, two payments.

### D5 — Catalog changes while 3 orders are unsynced

Each sale keeps the prices it was sold at. At Checkout the full breakdown is computed and frozen with the catalog in
force at that server time. The order rows store names, unit prices, modifiers, every total and the `catalogVersion`.
Sync sends exactly those stored values plus `catalogVersion`, and receipts print them. A new catalog (for example v2,
Latte 240) only affects carts priced after it arrives. The 3 unsynced orders upload with their v1 prices, which are
what the customer actually paid.

### D6 — Room schema and JSON shapes

Room (`PosDatabase`, all money as `Long` poisha; nothing is ever deleted):

| table | key columns |
|---|---|
| `catalog_cache` | `id=0`, `version`, `json` (whole catalog JSON), `fetchedAtServer` |
| `checkout_sessions` | `id` PK, `clientId` UNIQUE, `status`, `createdAtServer`, `businessDay`, `timeSource`, `catalogVersion`, `couponCode`, `cartJson`, `breakdownJson`, `payable`, `orderLocalId?` |
| `card_attempts` | `id` PK, `ref` UNIQUE, `sessionClientId` (index), `amount`, `status`, `authCode?`, `declineReason?`, `resolvedBy?`, `createdAtServer`, `resolvedAtServer?` |
| `orders` | `localId` PK autoincrement (= creation order), `clientId` UNIQUE, `receiptNo` UNIQUE, `businessDay` (index), `createdAtServer`, `completedAtServer`, `timeSource`, `catalogVersion`, `couponCode?`, `couponStatus`, `linesTotal`, `promotionsJson`, `promotionTotal`, `subtotal`, `discountId?`, `discountAmount`, `vat`, `totalExact`, `payable`, `syncStatus`, `syncAttempts`, `lastSyncError?`, `serverOrderNo?`, `syncedAtServer?` |
| `order_lines` | `id` PK, `orderLocalId` FK (index), `lineNo`, `productId`, `productName`, `category`, `sizeId?`, `sizeName?`, `modifiersJson`, `unitPrice`, `quantity`, `lineTotal`, `freeUnits`, `promotionDiscount` |
| `payments` | `id` PK, `orderLocalId` FK (index), `method` (CASH/CARD), `amount` (applied), `tendered?`, `change?`, `cardRef?` UNIQUE, `authCode?` |
| `receipt_sequences` | `businessDay` PK, `lastSeq` (bumped in the order transaction, so numbers are never reused) |

JSON (kotlinx.serialization, `"type"` discriminator for rules, promotions and discounts):

```json
// GET catalog
{"catalog":{"version":1,"timeZone":"Asia/Dhaka","currency":"BDT","vatBasisPoints":500,
  "products":[{"id":"latte","name":"Latte","category":"BEVERAGE","basePrice":22000,
               "sizes":[{"id":"regular","name":"Regular","price":0},{"id":"large","name":"Large","price":5000}],
               "groupIds":["milk","shots","syrup"]}],
  "modifierGroups":[{"id":"syrup","name":"Syrup","min":0,"max":null,"maxDistinct":2,"maxPerOption":1,
               "options":[{"id":"vanilla","name":"Vanilla","price":3000}]}],
  "rules":[{"type":"requires","id":"R1","option":"hazelnut","anyOf":["oat","almond"]},
           {"type":"excludes","id":"R2","option":"almond","excluded":["caramel"]}],
  "promotions":[{"type":"cheapest_free","id":"P1","name":"Bakery 3-for-2","category":"BAKERY","groupSize":3},
                {"type":"happy_hour","id":"P2","name":"Happy hour 10%","category":"BEVERAGE","percentBp":1000,"start":"15:00:00","end":"17:00:00"}],
  "orderDiscounts":[{"type":"threshold","id":"T1","name":"80 BDT off 1,000+","minSubtotal":100000,"amountOff":8000},
                    {"type":"coupon","id":"C1","name":"DEVS10","code":"DEVS10","percentBp":1000,"cap":12000,"validUntil":"2026-12-01T00:00"}]},
 "serverTime":1795080600000}

// POST order (idempotency key: clientOrderId)
{"clientOrderId":"6f1c…","receiptNo":"T1-20261120-0007","terminalId":"T1","businessDay":"2026-11-20",
 "createdAtServer":1795080600000,"catalogVersion":1,"couponCode":"DEVS10",
 "lines":[{"lineNo":1,"productId":"latte","productName":"Latte","category":"BEVERAGE","sizeId":"large","sizeName":"Large",
           "modifiers":[{"optionId":"oat","name":"Oat","unitPrice":6000,"quantity":1}],
           "unitPrice":41000,"quantity":2,"lineTotal":82000,"freeUnits":0,"promotionDiscount":8200}],
 "totals":{"linesTotal":136000,"promotions":[{"id":"P1","name":"Bakery 3-for-2","amount":12000},{"id":"P2","name":"Happy hour 10%","amount":8200}],
           "subtotal":115800,"discountId":"C1","discountAmount":11580,"vat":5211,"totalExact":109431,"payable":109400},
 "payments":[{"method":"CARD","amount":60000,"cardRef":"6f1c…-C1","authCode":"AUTH-12345"},
             {"method":"CASH","amount":49400,"tendered":50000,"change":600}]}

// response
{"serverOrderNo":"S-000007","serverTime":1795080612345,"duplicate":false}
```
