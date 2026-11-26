# Offline-First Café POS

An Android point-of-sale app for a café. It prices orders to the poisha, never charges a card twice, and never loses
a sale when the network, the clock or the process misbehaves.

Kotlin · minSdk 24 · MVVM · Coroutines + Flow · Room · Hilt · WorkManager · Jetpack Compose · JUnit + MockK + Robolectric

- **[DECISIONS.md](DECISIONS.md)**: D1–D6 and C1–C4 (read this first)
- **[ANSWERS.md](ANSWERS.md)**: Q1–Q6, produced by the engine
- **Debug APK**: [`apk/cafe-pos-debug.apk`](apk/cafe-pos-debug.apk)

---

## Setup

Requirements: Android Studio (AGP 8.13), JDK 17+, Android SDK 36.

```bash
./gradlew test             # every unit test: :core (plain JVM) + :app (Robolectric)
./gradlew assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
./gradlew :core:test --tests "*AnswersReport*" --rerun -i   # prints the ANSWERS.md numbers
```

On first launch the app fetches the catalog from the in-app fake API, retrying until it succeeds. That call also
anchors server time. The Appendix B orders are seeded once. On the **Summary** tab, tap **Seed day** to see
20 November.

### Driving the scenarios on a device (Hooks tab)

| To test | Do this |
|---|---|
| TC-06…08 time-dependent pricing | Hooks → enter `2026-11-20 15:30` (or `17:00`, `2026-12-01 15:30`) → **Set + re-sync** |
| TC-09 / C4 | Set the server time as above, then change the phone's date to 19 Nov. Sell still says 20 Nov |
| TC-10 split | Checkout 1,094 → card `600` → cash `500` → change 6 |
| TC-11 / 12 / 13 | Card amounts ending in **13** (declined), **77** (no callback; resolved after 15 s), **55** (duplicate callback) |
| TC-14 offline | Airplane mode (or **Simulate offline**) → sell → "Waiting to sync" → network back → synced in order |
| TC-15 | **Lose response**, then sell. Sync retries and the server answers `duplicate = true` |
| TC-16 | **Fail next 5**, then sell. After 5 attempts the order is FAILED → **Retry** in Orders |
| TC-17 | Charge `77`, rotate, or kill the app process (`adb shell run-as com.example.first_cafe_pos_saiful kill -9 <pid>`), relaunch → **Resume**. Shows APPROVED by RECOVERY, terminal charges: 1 |
| D5 | **Bump to v2** (Latte 240). Open sales and unsynced orders keep their v1 prices |

Turn **Random failures** off on the Hooks tab for deterministic demos. It is on by default, as Appendix C specifies.

---

## Architecture

```
┌──────────────────────────── :app (Android) ─────────────────────────────┐
│ ui/        Compose screens + @HiltViewModel (Sell, Payment, Orders,     │
│            Summary, Board, Hooks). State = StateFlow from Room Flows.   │
│ payment/   PaymentCoordinator: every payment state change, one mutex,   │
│            runs card charges in an @ApplicationScope.                   │
│ sync/      OrderSyncer (ordered, idempotent) + SyncWorker (WorkManager, │
│            CONNECTED constraint, exponential backoff).                  │
│ data/      Room (PosDatabase, DAOs), repositories, Seeder,              │
│            ServerTimeKeeper anchor in SharedPreferences.                │
│ terminal/  TerminalService (:terminal process, AIDL) hosting the        │
│            unchanged LegacyCardTerminal; RemoteCardTerminal client.     │
│ di/        Hilt AppModule: DB, DAOs, fake API, clocks, gateway, scope.  │
└──────────────────────────────────┬──────────────────────────────────────┘
                                   │ implementation(project(":core"))
┌─────────────────────── :core (pure Kotlin/JVM) ─────────────────────────┐
│ catalog/   Catalog model (JSON) + validate()       ← Part A             │
│ pricing/   priceOrder(), Long poisha, half-up      ← Part B             │
│ payment/   CardPaymentGateway (suspend wrapper), CardTerminal seam      │
│ time/      ServerTimeKeeper (monotonic anchor), BusinessDay             │
│ api/       PosApi + DTOs, FakePosApi, FakeServerClock, FakeOrderSocket  │
│ summary/   pure summarize(); seed/ Appendix B; receipt/ numbering       │
│ com.devsstream.terminal.LegacyCardTerminal (Java, unchanged)            │
└─────────────────────────────────────────────────────────────────────────┘
```

- **Modules.** `:core` has no Android dependency. Rules, pricing, the card wrapper, time keeping and the fake backend
  all run in plain JVM tests (this is the bonus "pure Kotlin module"). `:app` adds persistence, scheduling, DI and UI.
- **Data-driven.** Product ids, prices, limits, rules, promotions, VAT and the time zone exist only in
  `FakeCatalogData` (the "server" side). The engine and UI read whatever catalog the API returns. One test prices
  with a different catalog (v2), and another builds a one-product test catalog, without code changes.
- **DI.** Hilt. `AppModule` provides the singletons. `SyncWorker` is a `@HiltWorker`. `PosApp` supplies the
  `HiltWorkerFactory`, and the default WorkManager initializer is removed in the manifest.
- **Flow of a sale.** Sell (cart priced live, every second) → **Checkout** writes a `checkout_sessions` row (`clientId`
  plus the frozen breakdown) → Payment: card attempts are written as `PENDING` *before* `charge()`, and cash is the
  closing tender → one transaction writes `orders` + `order_lines` + `payments` + receipt number → **Done** →
  `SyncWorker` uploads in `localId` order.
- **Server time.** It is never read from the device clock. `ServerTimeKeeper` = last server reading + elapsed
  `elapsedRealtime` (D1).

## Tests (`./gradlew test`)

| Section 8 | Test |
|---|---|
| TC-01…04 | `core/…/ValidationTest` |
| TC-05…08, Q6, rounding, ties | `core/…/PricingEngineTest`, `MoneyAndReceiptTest` |
| TC-09 / C4 | `core/…/ServerTimeKeeperTest`, `app/…/CheckoutFlowTest` (end to end) |
| TC-10, 11, 12, 13 | `app/…/CheckoutFlowTest` (real terminal, real Room); `core/…/CardPaymentGatewayTest` |
| TC-14, 15, 16 | `app/…/SyncTest`, `core/…/FakePosApiTest` |
| TC-17 | `app/…/CheckoutFlowTest` (rotation + process death), `app/…/TerminalServiceTest` |
| TC-18, Q1–Q4 | `app/…/SummaryTest`, `core/…/AnswersReport` |
| WorkManager setup | `app/…/SyncSchedulerTest` (unique work, CONNECTED constraint) |

There are 82 tests (54 in `:core`, 28 in `:app`). GitHub Actions runs `./gradlew test` on every push (`.github/workflows/test.yml`).

## Trade-offs

- **The fake server lives on the phone.** Its order store is a JSON file and its clock anchor sits in its own
  preferences, so it outlives our process (TC-15 needs that). Its clock re-reads the wall clock only after a device
  reboot, which a real server would never do.
- **The terminal runs in a separate process.** The SDK must be "a separate device" for process-death recovery to
  mean anything. Killing only the app process keeps the terminal alive. Force-stopping the whole package kills both;
  recovery then sees `NOT_FOUND` → UNKNOWN, and the cashier must resolve it ("Check again" / "Mark not charged").
  The app never charges again by itself.
- **A FAILED order leaves the sync queue.** Strict creation order holds for everything still pending. A poison order
  would otherwise block the till forever. Retry puts it back.
- **One open sale at a time.** This keeps resume and recovery simple for a single-cashier till.
- **Seeds are stored as SYNCED,** because they are historical. They are priced with v1, the prices in force on
  20 November.
- **After a reboot while offline, time is ESTIMATED** (wall clock + last offset, never earlier than the last server
  reading). Such orders are tagged, and the next server response re-anchors.
- **Card UNKNOWN can be voided only when the terminal says NOT_FOUND,** so an actual charge can't be thrown away.
  There are no refunds: a sale with approved card money can't be cancelled.

## Unfinished / out of scope

- Refunds and voids of approved card payments; receipt printing (receipts are shown on screen).
- No instrumented or UI tests: all tests are JVM or Robolectric. Compose screens were checked by hand on an
  API 36 emulator.
- The fake WebSocket board is in-process (`SharedFlow`) and doesn't simulate disconnects.
- Older Android (API 24–25) was not run on a device. java.time comes from core library desugaring.

## Hours spent

_Fill in honestly before submitting._
