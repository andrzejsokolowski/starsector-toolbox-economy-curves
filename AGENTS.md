# Toolbox Economy Curves

These instructions apply to this repository, including when it is opened without the parent mod workspace.
The workspace `AGENTS.md` one folder up still governs releases, packaging, Git identity and communication.

## Venolio

Tasks, history and test lists: the **Toolbox Economy Curves board** in the author's Venolio app
(space Local files, page Starsector mods), database `eca111db-10ea-4752-8a64-cccc77fe2791`. Working
rules and game API notes: **Claude Information** (database `403b0ef6-5c01-4432-a3d3-5e6384ec98c2`),
starting with "Start here: working on Starsector mods through Venolio". Ticket ids start with TEC.
Update the board during the work, not only at release time. Venolio shows no ticket numbers yet, so
find a ticket by its title. Read the board with `query_database` on the database id above, and open
a ticket with `fetch` or `get_page`. Notion is no longer used (since 2026-12-08). The Venolio tools
(`mcp__venolio__*`) are deferred: load them with ToolSearch first.

## Build

`./gradlew releaseZip test` compiles against the game, LunaLib and Theory of Toolbox 2.0.1 or newer
(`gradle.properties` names the game folder; a Theory of Toolbox copy without a `mod_info.json` is skipped), runs the checks and tests, and writes
`ToolboxEconomyCurves.zip` in this folder.

## Layout

- `src/toolboxeconomycurves/Curve` - the size curve, no game classes, tested in `test/`.
  `factor(size)` replaces Theory of Toolbox's 2^(size - 1). Every shape but Theory of Toolbox's
  own is pinned to it at the anchor size.
- `src/toolboxeconomycurves/CurveScript` - transient script. Runs a pass once a second of real time (`PassTimer`,
  1 s; also while paused; at once after a game load or a save), not every frame. Theory of
  Toolbox only reads the amounts on its economy step every 3 game days, and our multipliers survive
  its reapply, so they only go stale when a colony really changes. Adds a multiplier under
  `tec_size_curve` on top of Theory of Toolbox's `aotd_new_scale` (colony food and goods demand)
  and `aotd_toolbox_food_prod` (farm food flat, farm machinery mult), equal to wanted / theirs.
  Divides out Colonial Hypergrowth's `aar_toolbox_cap`. Producers (Light and Heavy Industry) get `tec_size_curve_producers`.
  Buildings whose output follows the curve get upkeep multiplier `tec_size_curve_upkeep`
  (`Curve.upkeep`, never below 1).
  Waits while Theory of Toolbox's worker threads run (the pass stays due).
- The ledger is OddiszCommons' `oddiszcommons.ledger.Ledger` (a required mod since 1.0.3): every
  multiplier with its undo, swept after each pass and released before every save. This mod's ledger only
  collects changed colonies (`reapplyColonies` false, threshold 0.001) and never applies them itself.
- `src/toolboxeconomycurves/IncomeGuard` - hidden colony condition `tec_income_guard`
  (`data/campaign/market_conditions.csv`). Each curve pass keeps it last on every colony (conditions
  apply in list order), where it drops NaN and endless flat/percent/mult entries from the colony's
  income and upkeep multipliers and every building's income and upkeep. Cause: at stability 0 the
  income multiplier is x0 while Theory of Toolbox's trade income is not multiplied, so Corrupt.Officials
  divides its penalty by 0 and Industrial Evolution's corruption turns the NaN income into x NaN.
  Taken off every colony before a save (`suspend`), so saves never hold it.
- `src/toolboxeconomycurves/raids` - swaps Theory of Toolbox's commodity raid targets for
  `FairCommodityRaid` at listener priority 1.
- `src/toolboxeconomycurves/contracts` - contract auto-accept (`tec_contracts_auto`, off by default),
  ported from Auto Colonies' `CAContracts` (Mjolniar; any use but selling). `ContractAutoAccept` is a
  transient script with one pass a game day, never while paused (Theory of Toolbox's contract window
  breaks if an offer disappears while it is open). `ContractLedger` holds the rules and what running
  contracts were signed on, no game classes, tested; its map of strings and numbers is the one thing
  this mod keeps in a save (`$tec_contract_ledger` in the persistent data).
- `src/toolboxeconomycurves/Settings` - LunaLib reads with defaults.
- `src/toolboxeconomycurves/fork` - Theory of Toolbox Scheduler Fork support. `SchedulerFork` finds the
  fork by its version ("spp") or name and, after each pass, reports the colonies whose multipliers moved
  (`Ledger.takeChangedColonies`). `ForkBridge` is the only class naming the fork
  (`MarketRegistry.markDirty`, flags DIRTY_INDUSTRIES | DIRTY_DERIVED_ECONOMY), compiled against the
  stand-in in `stubs/`, which is never packaged.

Why a multiplier and not a replaced class: Theory of Toolbox's economy step reapplies every colony
and reads the amounts right after, and a replaced industry class would not reach colonies already
in a save. A modifier under our own id survives the reapply.
