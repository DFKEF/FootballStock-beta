# Final read-only integration review

## Scope and evidence

Reviewed the current working-tree diff and new production sources against `docs-brief.md`, `momentum-report.md` and `panic-report.md`: Momentum/Panic decisions and inputs, Factory, Engine, OrderService/OrderExecutor, TTL query/service/sweeper, stable provisioning/transition, four durable models and their repositories, and V1 DDL. Read the related behavioral tests. No production/test edits, Gradle execution, commits, or database mutations were performed.

Confirmed strengths: decision persistence cancels before saving new signals (`OrderService.java:167-183`); state/observations/fixed signals share the decision transaction; acknowledgement is registered after commit (`109-119`); separately transactional submission revalidates before admission and links the saved order before matching (`238-333`, `OrderExecutor.java:160-162`). Panic normal rejection ends the fixed opportunity; linked-order lookup failures propagate. Factory restores durable provider observations, restricts new events to one fixture, excludes replaced originals from fixture selection, and supplies terminal evidence for stored ancestors. TTL excludes managed active M/P orders and retains OFF/retirement cleanup. Stable horizon allocation preserves existing horizon values.

## Critical

None confirmed in this review.

## Important

### Retirement cancellation failure escapes the bot isolation boundary

- Location: `src/main/java/com/dfkef/footballstock/bot/engine/BotEngine.java:216-218`.
- Counterexample: a LOW Momentum/Panic bot has total holding zero. Its retirement-time `cancelActiveOrders()` fails with a repository, reservation-release or MM reconciliation exception. The call is outside both the cancellation catch at lines 196-203 and the decision catch starting at line 231, so the exception exits `tick()` and the remaining healthy bots are skipped. Previously the normal pre-retirement cancellation was caught per bot.
- Minimum fix: wrap this retirement cancellation in the same per-bot failure isolation, continue on failure, and execute `retire()`/save only after successful cancellation.
- Verification criterion: with a drained LOW M/P bot whose cancellation throws, it remains unretired and a later healthy bot in the same tick is still evaluated. No test was executed by this reviewer.

## Verification limits and assessment

The reported focused RED/GREEN evidence was read; this review did not independently rerun it. Real database verification remains unavailable: localhost:3307 refused the connection and localhost:3306 rejected the configured account authentication. Therefore transaction rollback, ORM mapping and V1/manual-DDL behavior against the actual database are unverified.

The finding above should be resolved before accepting the integration. This report is a review result, not a declaration that the overall task or deployment is complete.

## Follow-up review

The retirement cancellation finding is resolved in the revised code. `BotEngine.java:209-221` now catches failure around cancellation and retirement, and proceeds to the next bot. `BotEngineTest.java:366-384` asserts that cancellation failure does not escape the tick, does not retire/save the drained bot, and still evaluates the next healthy bot.

The revised Panic opposite-direction behavior also matches the clarified contract: `PanicStrategy.java:472-510` uses the separately supplied direction and invalidates opposing active evidence before LOW participation, zero-quantity and cap checks. Event-priority-suppressed rating opportunities remain excluded from that invalidation. `PanicStrategyTest.java:538-550` exercises zero holdings with both participation values and checks explicit old-remainder cancellation without a new order.

Read `BotOrderLifecycleTest.java` directly. It connects the real Factory, PanicStrategy, OrderService, OrderExecutor, MatchingEngine and TradeSettler with repository doubles. The assertions cover a 20-share BUY filling 7 shares, retaining the original order/price/createdAt/13-share remainder and reservation after 10/60/300/7200 seconds, and a later 6.0 rating canceling only that remainder without recreating a SELL or changing the 7 settled shares. This is meaningful behavioral integration evidence; it does not test database transactions or ORM persistence.

Read the saved test XML rather than rerunning tests: BotEngineTest has 15 tests, PanicStrategyTest 90 and BotOrderLifecycleTest 1, each with zero failures/errors/skips (timestamps around `2026-10-01T07:14:26-27Z`). The broader 289-test focused GREEN run is the implementer's reported evidence; this reviewer did not rerun it.

No additional Critical/Important issue was confirmed in these revisions. Import replacements inspected in Factory and OrderService resolve to the same domain/DTO/repository types. Updated Engine/Factory/OrderService and TTL class comments describe the durable decision and execution paths correctly. One nonblocking documentation remainder: `BotOrderTtlSweeper.tick()` still describes only TTL-old orders in its method summary/list, although its repository query also selects recent OFF/RETIRED orders. Its class-level explanation already reflects that behavior.

The earlier Important finding is closed; the database verification limitations above remain unchanged. This follow-up review does not declare the overall task or deployment complete.

## Final FT cleanup boundary review

Confirmed the final delta: `BotContextFactory.java:168-180` delegates the engine's one-argument loader to cleanup enabled and gates fixture cleanup behind `cleanupClosingFixtures`. `OrderService.java:273` uses the two-argument loader with `false` for single-bot pre-submission validation. The existing observation check (`BotContextFactory.java:971-990`) still blocks whole-fixture cleanup until the supplied complete active-bot set has observed all corresponding ratings. Production call-site search found only `BotEngine.java:108` (whole active list) and `OrderService.java:273` (single bot, cleanup disabled), besides Factory's overload delegation.

Read `BotOrderLifecycleTest.java:218-240`: the two-bot counterexample retains two FT rating inputs after the retention time, performs the first bot's real submission/revalidation path, and confirms both inputs remain available for the slower bot. Saved XML reports BotOrderLifecycleTest 2 tests, zero failures/errors/skips, timestamp `2026-10-01T07:24:58.790Z`. No test was rerun by this reviewer.

The single-bot FT cleanup defect is resolved in the reviewed code. No new Critical/Important issue was confirmed in this delta. Actual database verification and overall completion limitations remain as stated above.
