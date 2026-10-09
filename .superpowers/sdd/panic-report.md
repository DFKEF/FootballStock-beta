# Panic pure strategy report

Status: scoped strategy implementation complete; focused suite GREEN with 87 tests, including all 54 existing legacy calculations. Factory, engine, database state persistence and actual order execution remain root-owned and are not claimed complete by this report.

## Changed paths

- `src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java`
- `src/test/java/com/dfkef/footballstock/bot/strategy/PanicStrategyTest.java`
- `src/main/java/com/dfkef/footballstock/bot/dto/PanicData.java`
- This requested report only; no other documentation changes.

No commits, new services/interfaces, DB/order-service calls, engine/factory/common DTO edits, Docker or nested agents.

## RED / GREEN evidence

All focused commands used PowerShell and the required offline JDK:

```powershell
$env:JAVA_HOME='C:/Users/Gunho/.jdks/ms-25.0.3'
./gradlew test --tests '*PanicStrategyTest' --offline --console=plain
```

Gradle commands used escalated tool execution because the same configured JDK required access to `conf/security/java.security`, as established in the Momentum baseline.

1. Legacy baseline: BUILD SUCCESSFUL, 54 tests, 0 failures/errors.
2. Behavioral RED with new `PanicData.Input`: 72 tests, 15 failures. Actual assertions showed BUY rating orders were not canceled at 6999/6800/6500 on LOW nonparticipating ticks, SELL was not canceled at 6500 without a new BUY stair, first 7800 rating created an order instead of establishing baseline, a cap of three existing BUY orders still created a new intent, and retained FT state/observations were absent. Existing 54 tests remained GREEN.
3. Initial new-input implementation: BUILD SUCCESSFUL, 72 tests.
4. Additional behavioral RED: 76 tests, 3 failures. Surviving already-consumed GOAL generated another order after its joint ASSIST basis was canceled; standalone null-fixture RETURN metadata caused a null exception; an original row corrected to VAR_CANCEL was masked by another identical GOAL.
5. Added minute/supersedes evidence tests; focused RED: 78 tests, 3 failures. The original-row case plus a later GOAL at a different minute and an explicit supersedes cancellation were incorrectly treated as valid old basis. Kept both existing five-argument and seven-argument EventBasis constructors while adding the full nine-field evidence record.
6. After original-ID/supersedes-first validation, minute-aware canonical matching and consumed-event filtering: BUILD SUCCESSFUL, 78 tests.
7. Additional first-rating/event coexistence, per-fixture baseline, pending cap and invalidation, LOW observation consumption, zero-assets SKIPPED, known-minute duplicate, opposite valid rating and VAR evidence checks: BUILD SUCCESSFUL, 86 tests.
8. Final focused behavioral RED:

```powershell
./gradlew test --tests '*PanicStrategyTest.standaloneNewsBasisDoesNotInheritRetainedFtFixture' --offline --console=plain
```

One test failed: news Basis.fixtureId expected null but inherited retained FT state fixture 10. Fixed event Basis.fixtureId from the actual event evidence, while preserving Panic State.fixtureId.

9. Final full focused GREEN: BUILD SUCCESSFUL, 87 tests, 0 failures, 0 errors, 0 skipped. XML: `build/test-results/test/TEST-com.dfkef.footballstock.bot.strategy.PanicStrategyTest.xml`, timestamp `2026-10-01T06:16:28.787Z`.

During root integration, two earlier attempts stopped before behavioral execution at unrelated compile errors: `BotContextFactoryTest.currentRatingMilli()` and `OrderService` calling private `OrderExecutor.referencePrice()`. Root resolved them; no edits to those files were made by this agent. No full package test execution was run during root integration.

## Code change map

`PanicStrategy`

- `evaluate()` replaced with a new-input decision path; null input delegates to unchanged legacy calculation.
  - [Restore fixture baseline and watermark state](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java:107>)
  - [Independent rating and original joint-event invalidation](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java:125>)
  - [Consumed event identities and original evidence](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java:148>)
  - [Keep existing orders and accept new direction opportunities under cap three](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java:193>)
  - [Suppressed or skipped rating consumption and watermark advancement](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java:206>)
- `calculateOrders()` contains the preexisting event/valve price, quantity, fee-budget, event priority and remaining-asset calculation with its comments and variable names preserved. Both old and new paths reuse it.
- [Original-ID and supersedes priority in `eventBasisStillValid()`](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java:441>)
- [Canonical minute/type/player/team comparison in `sameEventMeaning()`](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/PanicStrategy.java:461>)
- `acceptOpportunity()` returns fixed PENDING intents or consumes opportunities with null-intent SKIPPED; PENDING and active placed remainders count toward per-direction cap three.
- `invalidate()` returns original-key INVALIDATED signals plus explicit existing order IDs only for actual remaining quantities. Filled shares are not modified.

`PanicData.EventBasis`

- [Added durable superseded type/player, minute and supersedes event ID evidence](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/dto/PanicData.java:24>), preserving five- and seven-argument constructors.

`PanicStrategyTest`

- All 54 existing price/quantity/event/null-input tests preserved.
- [First valid rating and persistent state/observation cases](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/PanicStrategyTest.java:465>)
- [Independent BUY/SELL rating invalidation](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/PanicStrategyTest.java:499>)
- [Joint event correction and canonical evidence cases](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/PanicStrategyTest.java:574>)
- [LOW observation consumption and SKIPPED opportunities](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/PanicStrategyTest.java:680>)
- [FT state versus standalone news fixture evidence](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/PanicStrategyTest.java:766>)

## Factory input / persistence contract

- Context.ratingMilli is the newly exposed valid rating only; no new rating means null. Input.ratingSnapshotId and fixtureId identify that new rating. Stored State.lastRatingMilli supports independent existing-basis checks when no new rating is exposed. An absent or baselineSeen=false state establishes both watermarks at the first valid rating without a valve order. A state from another fixture establishes that fixture's separate baseline.
- Stored fixture state is not cleared at FT. State.lastRatingMilli, both watermarks and historical team context must be recoverable; Factory supplies Context.externalTeamId for the corresponding historical fixture. Null/new-rating absence does not reset state.
- Context.visibleEvents contains genuinely new exposed events; Input.activeEvents is the delayed DB current evidence used for old-basis revalidation, not only an in-memory new-event cache. Each new event's matching metadata row supplies its own actual fixture ID (null for standalone news), minute, superseded type/player and supersedesEventId.
- Revalidation must resolve original stored event IDs to visible current terminal evidence, including correction lineage across multiple supersedes steps. Explicit correction evidence must identify the stored basis event ID so another same-minute lookalike cannot hide the correction. Whole-empty activeEvents is treated as unknown and does not independently cancel orders; real canceled/changed original events require their current correction evidence.
- Provider canonical replacements preserve basis when fixture/minute/type/player/team meaning is unchanged; different-minute events cannot replace an original incident. Original five/seven-argument unit fixtures retain null-minute compatibility. Real production evidence should always carry actual available minute/lineage.
- State and all prior SignalSnapshot rows are supplied by DB, including PENDING, placed, filled, INVALIDATED and SKIPPED consumption evidence. NEW/PARTIALLY_FILLED placed rows are active only with real remaining quantity; PENDING is active before placement.
- Input.observations contains all newly exposed rating/events and canonical provider duplicate consumption records. The returned Decision forwards these unchanged, including LOW nonparticipating evaluations. Root persists them with the state and signal updates; no strategy-side observation or DB calls exist.
- Root must persist original-key INVALIDATED updates before accepting/retrying intents. NewOrders correspond exactly to returned PENDING signals. SKIPPED retains original basis and consumes an opportunity; retries of previously stored pending placement remain root-owned.

Unmet scoped requirements: none identified by focused verification. Factory reconstruction/lineage, transaction persistence and actual order execution require root integration validation.
