# ANSWERS

Every number here comes from the app's own engine (`:core`, `priceOrder`), not from hand calculation.

**Command that prints Q1–Q4 and Q6** (the output is copied below):

```bash
./gradlew :core:test --tests "*AnswersReport*" --rerun -i
```

The test is `core/src/test/kotlin/com/example/cafepos/core/AnswersReport.kt`. It prints the numbers and also asserts
them, so the answers can't silently drift. TC-18 checks the same day through Room and the real summary queries:
`app/src/test/java/com/example/first_cafe_pos_saiful/SummaryTest.kt`. The Summary screen shows the same values after
you tap **Seed day**.

All times are server time in Asia/Dhaka on 20 November 2026, priced with catalog v1 (Appendix A).

---

## Q1 — Payable of each Appendix B order, and the day's total

| Order | Time | Lines | Coupon | Exact total | **Payable** |
|---|---|---|---|---|---|
| O1 | 08:40 | Americano Regular x1; Croissant x1 | – | 346.50 | **347** |
| O2 | 15:10 | Latte Large + Oat x2; Brownie x3 | – | 875.70 | **876** |
| O3 | 16:59 | Iced Tea Large x3; Chicken Sandwich x2 | DEVS10 | 987.53 | **988** |
| O4 | 17:00 | Americano Large + Oat + Extra shot x2 + Hazelnut; Veg Wrap x2; Brownie x1; Croissant x2 | – | 1,212.75 | **1,213** |
| O5 | 11:20 | Latte Regular + Almond x1; Veg Wrap x1 | DEVS10 | 519.75 | **520** |
| O6 | 15:45 | Croissant x6; Americano Regular x2 | – | 970.20 | **970** |
| | | | | **Day total** | **4,914.00 BDT** |

Engine output:

```
O1  08:40  payable 347.00  (exact 346.50)
O2  15:10  payable 876.00  (exact 875.70)
O3  16:59  payable 988.00  (exact 987.53)
O4  17:00  payable 1,213.00  (exact 1,212.75)
O5  11:20  payable 520.00  (exact 519.75)
O6  15:45  payable 970.00  (exact 970.20)
Day total: 4,914.00
```

Two orders worth a second look:

- O4 is at 17:00:00, which is outside happy hour (the window ends before 17:00). It gets no P2, but its 3 bakery
  units earn P1 (one Brownie, 120 free), and T1 applies.
- O1 is 346.50, which rounds half-up to 347.

## Q2 — Cash total and card total for 20 November

Split payments are counted by their parts. O3 is card 500 + cash 488 (988 − 500).

| | Orders | **Total** |
|---|---|---|
| Cash | O1 347 + O3 488 + O5 520 + O6 970 | **2,325.00 BDT** |
| Card | O2 876 + O3 500 + O4 1,213 | **2,589.00 BDT** |
| Sum | | 4,914.00 BDT (equals the day total) |

## Q3 — Top item by units sold

**Croissant, 9 units** (O1 ×1 + O4 ×2 + O6 ×6). Free bakery units count as sold, so the 2 free croissants in O6 are
included. Next are Americano (4) and Brownie (4).

```
Total payable: 4,914.00 BDT
Orders: 6
Top item: Croissant (9 units)
Cash total: 2,325.00 BDT
Card total: 2,589.00 BDT
Not yet synced: 0
```

(The seeds are historical sales, so they are stored as already synced. That is why "not yet synced" shows 0.)

## Q4 — O3 step by step, every rounding shown

O3: 16:59, Iced Tea Large ×3, Chicken Sandwich ×2, coupon DEVS10. All amounts are in poisha (1 BDT = 100).

| Step | Working | Result |
|---|---|---|
| 1. Unit price | Iced Tea: base 12,000 + Large 3,000 = 15,000. Chicken Sandwich: 32,000 (no sizes or options) | 150.00 / 320.00 |
| 1. Line totals | 15,000 × 3 = 45,000; 32,000 × 2 = 64,000; sum 109,000 | 1,090.00 |
| 2. P1 Bakery 3-for-2 | 0 BAKERY units → floor(0/3) = 0 free | 0.00 |
| 3. P2 Happy hour | 16:59 is in [15:00, 17:00) → 10% of each BEVERAGE line: 45,000 × 1,000 / 10,000 = 4,500.0 → 4,500 (exact, so no rounding needed). The sandwich is FOOD, so it gets nothing | −45.00 |
| 4. Subtotal | 109,000 − 0 − 4,500 | 1,045.00 |
| 5. T1 | 104,500 ≥ 100,000 → 8,000 off | 80.00 |
| 5. C1 DEVS10 | 20 Nov 16:59 is before 1 Dec 00:00 → valid. 104,500 × 1,000 / 10,000 = 10,450.0 → 10,450. Below the 12,000 cap | 104.50 |
| 5. Pick one | C1 104.50 > T1 80.00 → C1. Discounted = 104,500 − 10,450 = 94,050 | 940.50 |
| 6. VAT 5% | 94,050 × 500 / 10,000 = **4,702.5** → half-up to the poisha → **4,703** (integer form: (94,050 × 500 + 5,000) / 10,000 = 4,703) | 47.03 |
| 6. Total | 94,050 + 4,703 = 98,753 | 987.53 |
| 6. Payable | Half-up to whole BDT: (98,753 + 50) / 100 = 988 | **988.00** |
| Payment | Card 500.00, then cash for the remaining 488.00 | |

Engine output:

```
Iced Tea Large: unit 150.00 x 3 = 450.00
Chicken Sandwich: unit 320.00 x 2 = 640.00
Lines total: 1,090.00
P1 Bakery 3-for-2: -0.00
P2 Happy hour 10%: -45.00
Subtotal: 1,045.00
eligible T1: 80.00
eligible C1: 104.50
Discount applied: C1 -104.50 (coupon APPLIED)
Discounted subtotal: 940.50
VAT 5%: 47.03
Total exact: 987.53
Payable: 988.00
```

## Q5 — Card payment of 1,077 BDT, second by second

Terminal behaviour for amounts ending in **77**: it sets the status to APPROVED (the money is taken), then never
calls back.

| Time | What the app does |
|---|---|
| **0.0 s** | The cashier taps **Charge card** with 1,077. `PaymentCoordinator.chargeCard` takes its mutex and checks: the sale is `OPEN`, no other attempt is `PENDING` or `UNKNOWN`, and 1,077 ≤ the remaining amount. It creates `ref = <clientId>-C1` and **inserts a `card_attempts` row as `PENDING` and commits it**. Only then does it launch the charge in the application scope. The UI (observing Room) shows "Waiting for terminal… Do not charge again", and every other tender is disabled. |
| **~0.0 s** | `CardPaymentGateway.charge` calls `terminal.charge(107700, ref, cb)` once, over AIDL to the `:terminal` process. The terminal sets `attempts(ref) = 1` and status `APPROVED`, then returns without scheduling a callback. |
| **0–15 s** | The wrapper waits on a `CompletableDeferred` inside `withTimeoutOrNull(15 s)`. Nothing arrives. A second tap on Charge card is rejected ("A card payment is in progress"). Rotating the screen changes nothing, because the job doesn't belong to the screen. If the process is killed now, the next launch runs `recover()`, which calls `queryStatus(ref)` (see TC-17). |
| **15.0 s** | Timeout. The wrapper calls **`queryStatus(ref)`** and nothing else first. The answer is `"APPROVED"` → `CardResult.Approved`. It does **not** call `charge()` again. |
| **~15.0 s** | `onCardResult` (under the mutex) changes the row `PENDING → APPROVED` (only if it is still `PENDING`). Then `completeIfCovered`: if 1,077 covers the payable, a single Room transaction writes the order + lines + payment + receipt number and closes the session, the cashier sees **Done**, and sync is enqueued. Otherwise the screen shows the remaining amount and the cashier closes with cash. |

**Charges at the terminal afterwards: exactly 1** (`attempts(ref) == 1`). The payment screen shows it as
"terminal charges: 1". Tested in `CardPaymentGatewayTest` (virtual time, exactly 15,000 ms) and in
`CheckoutFlowTest` TC-12 (real 15 s, order paid, `attempts == 1`).

## Q6 — TC-06 plus one more Brownie (20 Nov 15:30, DEVS10)

**Payable: 1,216 BDT.**

```
Latte Large, Oat, Extra shot, Vanilla: unit 410.00 x 2 = 820.00
Croissant: unit 150.00 x 2 = 300.00
Brownie: unit 120.00 x 3 = 360.00 (free units: 1)
Lines total: 1,480.00
P1 Bakery 3-for-2: -120.00
P2 Happy hour 10%: -82.00
Subtotal: 1,278.00
eligible T1: 80.00
eligible C1: 120.00          (10% = 127.80, capped at 120.00)
Discount applied: C1 -120.00
Discounted subtotal: 1,158.00
VAT 5%: 57.90
Total exact: 1,215.90
Payable: 1,216.00
```

**Why P1 did not change:** P1 frees floor(bakery units / 3) of the cheapest units. Going from 4 bakery units
(2 Croissant + 2 Brownie) to 5 still gives floor(5/3) = **1** free unit. The cheapest bakery unit is still a Brownie at
120.00, so P1 stays 120.00. A second free unit needs a 6th bakery unit. The extra Brownie is therefore paid in full,
and it also pushes C1 past its cap (127.80 → 120.00).
