# Momentum pure strategy report

Status: scoped pure strategy implemented and verified. Engine, Factory, OrderService persistence, allocation of 5/5/4 horizon bots and end-to-end execution remain root-owned; this report does not claim those paths complete.

## Changed paths

- `src/main/java/com/dfkef/footballstock/bot/strategy/MomentumStrategy.java`
- `src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java`
- `MomentumData.java`: unchanged; published record signatures preserved.

No commits, Docker, nested agents, engine/factory/schema changes or unrelated test edits were performed.

## RED and GREEN evidence

All Gradle runs used PowerShell with:

```powershell
$env:JAVA_HOME='C:/Users/Gunho/.jdks/ms-25.0.3'
./gradlew test --tests '*MomentumStrategyTest' --offline --console=plain
```

The first sandbox run could not read JDK `conf/security/java.security`; the same focused command was rerun with escalated tool access.

1. Existing focused baseline: BUILD SUCCESSFUL, 5 tests.
2. Behavioral RED against old tick implementation: 23 tests, 22 failures. In particular `buysFromFourConfirmedPivotsUsingActualTradeAndFeeBudget` expected BUY player 7 at 154pt for 5 shares using actual latest trade 150pt; the old implementation returned no orders because it used legacy tick price 10,200pt. `sellsFromFourDescendingPivots` similarly failed the actual-trade SELL assertion. Lifecycle tests also showed absent state/signal contracts.
3. Initial implementation: 23 tests, 2 failing assertions. Fixture corrections made NO_DIRECTION contain four actual pivots and opposite direction contain a genuinely new time identity; both fixtures had inadvertently described another case. Focused rerun: BUILD SUCCESSFUL, 23 tests.
4. Additional behavioral RED: 31 tests, 1 failure. `correctionCreatingEarlierPivotCannotCreateFreshOrderAfterFill` expected no order, but a correction that moved the latest pivot backward generated an order. Added chronological freshness against all consumed pivot evidence. Focused GREEN: BUILD SUCCESSFUL, 31 tests.
5. Final SELL symmetry and exact fee edge coverage: BUILD SUCCESSFUL, 34 tests, 0 failures, 0 errors, 0 skipped. XML evidence: `build/test-results/test/TEST-com.dfkef.footballstock.bot.strategy.MomentumStrategyTest.xml`, timestamp `2026-10-01T05:40:12.129Z`.

The focused command compiles the project's production and test sources; no full package test execution was run while root integrated separate files.

## Implementation map

`MomentumStrategy.evaluate()` was replaced with the approved pure input behavior:

- [State restoration and consumed chronological pivot evidence](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/MomentumStrategy.java:32>)
- [Complete original-range correction checks](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/MomentumStrategy.java:57>)
- [All chronological actual trades and first crossing](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/MomentumStrategy.java:74>)
- [Closed actual candles and distinct insufficient/no-direction reasons](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/MomentumStrategy.java:109>)
- [Opportunity consumption, monotonic active boundaries and opposite cancellations](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/MomentumStrategy.java:139>)
- [Exact 3% chase price, 8% asset budget and fee-inclusive BUY quantity](<D:/BackendStudy/Project Files/FootballStock/src/main/java/com/dfkef/footballstock/bot/strategy/MomentumStrategy.java:164>)

New named helpers keep independent domain calculations in the same strategy:

- `closedCandles()` filters exact supplied UTC range and interval close without widening/gap fill.
- `normalizedPivots()` requires strict preceding/following two actual closes; more extreme consecutive kind wins and equal candidate keeps the earlier pivot.
- `directionOf()` reads the final four normalized pivots only.
- `signalKey()` uses interval and original pivot time identities, excluding corrected prices.
- `basisStillValid()` filters complete reconstructed rows to each original basis range.
- `invalidate()` returns original-key INVALIDATED signal updates plus existing placed remainder cancellation IDs.

`MomentumStrategyTest` replaces superseded tick-specific tests with 34 behavior tests; core case links:

- [Actual prices and fee budget](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java:74>)
- [Crossing followed by recovery](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java:125>)
- [Tightening consumes the opportunity](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java:152>)
- [Retained original range and cache purge](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java:213>)
- [Normalization and tie chronology](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java:256>)
- [Earlier corrected pivot is not fresh](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java:300>)
- [All three exact supplied horizons](<D:/BackendStudy/Project Files/FootballStock/src/test/java/com/dfkef/footballstock/bot/strategy/MomentumStrategyTest.java:322>)

## Contract verification and integration prerequisites

All scoped strategy requirements are covered: actual closed candles; nine-candle floor; strict normalized last-four pivots; BUY/SELL symmetry; actual latest trade only; equality-preserving chronological trade invalidation; first crossing retained despite recovery; later-only tightened boundary; original basis and order evidence; fresh pivot reentry; no repeated same structure after pending/fill; one active order; consume without queue; opposite remainder cancellation; correction-resistant identities; complete reconstructed basis correction; exact Money calculations; LOW invalidation without pending creation; null Panic state and empty observations; and PENDING intents matching newOrders. No legacy tick fallback, TTL, DB or clock reads remain in MomentumStrategy.

Factory must provide chronological actual trades after the cursor and complete nonempty `retainedBasisCandles` covering the union of `State.basis` and active `Signal.momentumBasis` original ranges. Empty retained data is unknown, not cancellation evidence; the strategy does not catch reconstruction/read failures. Root confirmed it owns Trade reconstruction and propagates read failures.

Pending cancellation uses original-key `Signal(status=INVALIDATED, reason=...)`, as coordinated with root; placed cancellation additionally includes its actual order ID only when a remaining quantity exists. Filled shares are never modified by the pure strategy.

Unmet scoped requirements: none identified by the focused verification. Integration and actual order/FT/dividend paths are not verified by this strategy-only report.
