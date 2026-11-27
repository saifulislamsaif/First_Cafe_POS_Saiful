# Café POS: ANSWERS and DECISIONS

A simple-English explanation of ANSWERS.md and DECISIONS.md.

These two files describe your café POS (Point of Sale) app.

- **ANSWERS.md** gives the results: how much each order costs, the day's totals, and similar numbers.
- **DECISIONS.md** explains *why* the app is built the way it is.

---

# Part 1: ANSWERS.md

The app has a pricing engine (the code that calculates prices). All the numbers in this file come from that engine, not from hand calculation. One test file prints the answers and also checks them, so if the code changes and a number becomes wrong, the test fails.

## Q1: How much does each order cost?

There are 6 orders (O1 to O6) on 20 November 2026. The day's total is **4,914 BDT**.

Each order has an "exact total" like 346.50. The customer pays a whole number, so the app rounds it:
- .50 or more rounds **up** (346.50 → 347)
- less than .50 rounds **down** (970.20 → 970)

Two orders need extra care:
- **O4 is at exactly 17:00.** Happy hour ends *before* 17:00, so this order gets no happy hour discount.
- **O1 is 346.50.** It is exactly at the middle, so it rounds up to 347.

## Q2: How much was paid by cash and how much by card?

- Cash: **2,325 BDT**
- Card: **2,589 BDT**
- Together: 4,914 BDT, which matches the day's total.

O3 was a split payment: 500 by card and 488 by cash. Each part is counted in its own group.

## Q3: Which item sold the most?

**Croissant, 9 pieces.** Free croissants (from the "buy 3, get 1 free" offer) are still counted as sold.

## Q4: O3 calculated step by step

The app does not use decimal numbers for money. It uses **poisha** (1 taka = 100 poisha). So 150 taka is stored as 15,000.

The steps for O3:
1. **Item prices:** Iced Tea Large is 150 × 3 = 450. Chicken Sandwich is 320 × 2 = 640. Total 1,090.
2. **Bakery offer (P1):** there are no bakery items, so 0 off.
3. **Happy hour (P2):** 16:59 is inside happy hour (15:00 to 17:00). Drinks get 10% off: 450 × 10% = 45 off. The sandwich is food, so it gets nothing.
4. **Subtotal:** 1,090 − 45 = **1,045**
5. **Choose one discount.** Only the bigger one is used:
   - T1: 80 off (because the order is over 1,000)
   - DEVS10 coupon: 10% of 1,045 = 104.50 (the cap is 120, so it is not limited)
   - The coupon is bigger, so the app uses it: 1,045 − 104.50 = **940.50**
6. **VAT 5%:** 940.50 × 5% = 47.025, which rounds up to **47.03**
7. **Total:** 940.50 + 47.03 = 987.53, which rounds to **988 taka** payable.

## Q5: A card payment of 1,077 BDT that gets no reply

The test card terminal behaves badly for amounts ending in **77**. It takes the money but **never tells the app**. This is what happens:

| Time | What happens |
|---|---|
| 0 s | The cashier taps "Charge card". **Before** contacting the terminal, the app saves a note in its database: "card payment PENDING". |
| 0 s | The app asks the terminal to charge, **only once**. The terminal takes the money but sends no reply. |
| 0–15 s | The app waits. If the cashier taps "Charge" again, the app refuses. Rotating the screen does not break anything. |
| 15 s | Time is up. The app does **not** charge again. It asks the terminal: "What happened to this payment?" The terminal says "APPROVED". |
| After that | The app marks the payment approved and finishes the order. |

**Result: the customer is charged exactly 1 time.** This is the main point. A bad app would charge again and take the money twice.

## Q6: TC-06 with one more Brownie

The payable is **1,216 BDT**.

Why didn't the bakery discount go up? The offer is "for every 3 bakery items, the cheapest one is free":
- Before: 4 bakery items, and 4 ÷ 3 = 1 free item
- After: 5 bakery items, and 5 ÷ 3 = still 1 free item
- You need 6 items to get 2 free.

So the extra Brownie is paid at full price. The coupon also hits its 120 taka limit (10% would have been 127.80).

---

# Part 2: DECISIONS.md

## C1: Why money is not stored as `Double`

`Double` (a decimal number type) **cannot store most decimal numbers exactly**. For example, 47.025 is really stored as 47.024999… When the app rounds it, it can get 47.02 when the right answer is 47.03. A 1-poisha mistake can change the final taka amount.

**Solution:** store all money as whole numbers in poisha (`Long`), and store percentages as "basis points" (5% = 500). Whole-number math is always exact.

## C2: The card terminal reply comes once, twice, never, or too late

The app sends the charge once and waits up to 15 seconds.
- **(a) Reply comes once:** this is the normal case. The app saves the result.
- **(b) Reply comes twice:** the second reply is ignored, so there is never a double order or double payment.
- **(c) Reply never comes:** after 15 seconds the app **asks** the terminal for the status. It never charges again. If the terminal says "I don't know", the cashier can tap "Check again" or "Mark not charged".
- **(d) The app is closed or crashes while waiting:** when it opens again, it finds the PENDING payment and asks the terminal what happened. The terminal runs as a separate process (like a real card machine), so it still remembers the charge.

## C3: The order was sent to the server, but the app died before reading the reply

1. The order is already saved on the phone as "waiting to sync".
2. The server receives it and saves it.
3. The app dies, so it never learns that the server got it.
4. When the app starts again, it sends the same order again with the **same ID** (`clientOrderId`).
5. The server sees that ID and says "I already have this one" (`duplicate = true`). It does not create a second copy.
6. The app marks the order as synced.

**Result: the server has exactly one copy.** This is called **idempotency**: sending the same thing twice has the same effect as sending it once.

## C4: The phone says 19 November, but the real date is 20 November

The app **never trusts the phone's clock**, because the cashier can change it. Every time the app talks to the server, it saves the server's time together with a counter that keeps running even if someone changes the phone clock (`elapsedRealtime`).

Current time = saved server time + time passed since then.

So even when offline, the app knows it is 20 November in Dhaka.

---

## D1: Keeping server time when offline or after a restart

This is the same idea as C4, saved so it survives an app restart. If the phone reboots, the counter resets. Then the app estimates the time and marks the order as "ESTIMATED" until it can check with the server again.

## D2: The states (stages) of a sale

- **Checkout:** OPEN → COMPLETED or CANCELLED. You cannot cancel while card money is approved or still pending.
- **Card payment:** PENDING → APPROVED, DECLINED, or UNKNOWN
- **Order sync:** waiting to sync (orange) → SYNCED (green). After 5 failures it becomes FAILED (red), and the cashier can tap Retry.
- Nothing is ever deleted.

## D3: When the IDs are created

- When the cashier taps **Checkout**, the app creates a unique ID for the sale and saves it right away.
- Each card attempt gets an ID like `<saleID>-C1`, `<saleID>-C2`, and so on. It is saved **before** the terminal is asked to charge.
- So after any crash, the app knows every payment that *might* have happened and can ask the terminal about it.

## D4: Split payment rule

**Card first, cash last.** Cash is recorded only at the end, and it must cover everything that is left. If a card is declined, no cash has been recorded yet, so there is nothing to refund in the app.

Example (TC-10): card 600 is approved. 494 is left. The customer gives 500 cash, so the change is 6.

## D5: Prices change while orders are not yet synced

Each order **keeps the prices from the moment it was sold**. If the Latte price changes later, old orders still send the old price to the server, because that is what the customer actually paid.

## D6: Database tables and data format

This is a reference list:
- the **tables** on the phone (orders, order lines, payments, card attempts, receipt numbers, and so on), with all money stored as poisha
- the **JSON format** the app uses to talk to the server (getting the catalog and sending orders)

---

## The main ideas in one list

1. **Money is whole numbers (poisha)**, so calculations are exact.
2. **Never charge a card twice.** Save first, then ask the terminal for the status. Never retry the charge.
3. **Never create a duplicate order on the server.** Always send the same ID.
4. **Use server time, not phone time.**
5. **Save everything before doing anything risky**, so a crash never loses information.
