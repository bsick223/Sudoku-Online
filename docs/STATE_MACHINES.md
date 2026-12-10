# State machines and transition ownership

This inventory covers the Java server and all browser modules. It distinguishes lifecycle state
from data (digits, scores, selected difficulty) and independent settings (notes mode, timer,
password visibility). Independent settings remain booleans; combining them into a large enum
would create invalid coupling and make the app harder to change.

## Rules for changes

- The server decides moves, match outcomes, Elo, XP, and achievements. A browser transition never
  awards anything or changes the result.
- Each lifecycle has one owner. Shared client transition tables live in `state-machine.js`; small owner-specific tables and
  server lifecycle enums live beside their domain code. Do not restore direct assignments to client `game.status`.
- At external boundaries, unsupported/duplicate events are ignored. Internal Java match/practice
  transitions reject programming mistakes. Terminal states never restart the same session/worker.
- Inspect `machine.name`, `machine.state`, `machine.can(event)` and the immutable
  `machine.transitions` graph when debugging or changing a client flow.
- Keep state and effects separate: transition first, then send, render, schedule, or persist.
- Payloads such as a vote, selected shortcut action, request generation, or disconnect time are
  data attached to a state, not extra flags describing the same lifecycle.
- Preserve the HTTP/WebSocket names and database values. `match.state.outcome` and `outcomeFinal` are additive
  snapshot fields for completed results; existing clients can ignore it.
- Every asynchronous view request owns a generation. Only its latest live generation may render.
  Never use a response from an old socket/session identity to update the current one.

## Browser lifecycle inventory

| Flow / owner | States and transitions | Representation and boundary |
|---|---|---|
| Session identity / `store.js`, `app.js` | loading → anonymous / guest / registered; guest → registered; signed in → anonymous on expiry/logout | `sessionState()` derives from the authoritative session payload. No second identity flag. Session changes reset game/request state. Late refresh/profile-save replies cannot overwrite a different identity. |
| Boot / `app.js` | waiting for session + catalog → routed, or error → reload/retry | One `Promise.all` and the existing error screen. A partial boot never connects as a guessed identity. |
| Routing / `app.js` | hash route → auth guard → cleanup previous view/modal → render next view | `ROUTES` is the explicit finite set; route guards depend on identity. Render cleanup owns subscriptions/timers. |
| Socket / `socket.js` | closed → connecting → open → reconnecting → open; connecting/open/reconnecting → replaced or unauthorized; disconnect → closed | `connectionTransitions`. Replaced requires explicit takeover; unauthorized requires authentication. Every callback checks socket identity before effects. Reconnect timers/heartbeats are resources of this lifecycle. |
| Match/practice request / `game-state.js` | idle → joining / starting_practice / leaving → idle on reply, failure, or transport reset | `intent` machine; pending labels disable duplicate requests and choice changes. Actual queue membership is the server-acknowledged `queue` record. |
| Queue membership / `game-state.js` | absent → queued → absent on leave, error, pairing, snapshot, or identity reset | The nullable queue record is the source of truth; it also carries mode/difficulty/wait time. No redundant queued boolean. |
| Current game / `game-state.js` | countdown → playing → over; countdown → over for early forfeit/abandonment | `gameTransitions`; status is a getter. Duplicate finish/start and late board messages cannot mutate a finished game. A completed resume snapshot cannot become playable. |
| Result delivery / `game-state.js` | pending → provisional snapshot → final; pending → final is also allowed | Explicit delivery machine lets the final award message enrich a provisional snapshot exactly once. Result presentation waits for final data; duplicate final messages do not award or reopen anything. |
| Preview agreement / `game-state.js` | unavailable, or voting → enabled / disabled; game end disables it | `previewTransitions`; offered/voting/enabled are derived getters. Vote values stay nullable booleans because unanswered/no/yes are distinct. Resume hydrates the phase from server data. |
| Preview display / `game-state.js` | hidden → requesting → visible → hidden on expiry; rejection → hidden; game end → hidden | `previewDisplayTransitions`; repeated presses while awaiting a reply cannot spend multiple previews. The visible preview record carries the deadline. |
| Opponent presence / `game-state.js`, `views/game.js` | connected ↔ reconnect grace; grace expiry is decided by the server | Server messages own the connection flag and deadline. The UI only counts down; it never declares a forfeit locally. |
| Cell synchronization / `game-state.js` | confirmed → pending value → confirmed / rejected rollback | `confirmed[]` and nullable `sent[]` carry the protocol state. Newest-value matching prevents an older reply overwriting a newer optimistic entry. Snapshot hydration clears pending moves. |
| Cell content / `board.js`, `game-state.js` | given (fixed), empty/notes, correct/incorrect user entry; shared correct entry → permanently claimed | Derived from givens, board, wrong set, and owners. These axes remain separate: pending is independent of correctness; ownership is independent of visual highlighting. `canEdit` gates mutations by game phase and ownership. |
| Undo/redo / `game-state.js` | new edit pushes history and clears future; undo transfers history → future; redo transfers future → history | Explicit stack operations; claimed shared cells are skipped and new games reset stacks. No duplicate undo-enabled flag. |
| Result presentation / `views/game.js` | not shown → shown once per game → dismissed via explicit action | `shownResultFor` is the presented game identity. The modal owns dismissal; an incoming refresh does not reopen dismissed results. |
| Modal dismissal / `dom.js` | open → escape_held → confirmation_pending → confirming → open on cancel / closed on accept; direct action → closed | `modalTransitions`. Native confirmation opens after key release. Closing cancels queued confirmation, removes listeners, and restores focus. Results reject backdrop dismissal and contain Tab focus. |
| Form submission / `forms.js` | idle → submitting → succeeded / failed; another submission creates a new lifecycle | A per-button machine in a `WeakMap` shares the in-flight promise. Label, disabled state, and `aria-busy` are restored even on rejection. |
| Leaderboard / `views/leaderboard.js` | idle/ready/error → loading → ready/error; any live state → disposed | `createRequestState()`. Latest difficulty/page wins, disposed views ignore replies, pager uses settled state rather than remaining permanently disabled. |
| Profile overview/history / `views/profile.js` | same request lifecycle; filters launch a new generation | Overview replaces its old alive flag; history rejects stale filter/page responses. Other single-use, detached section elements cannot replace the new route. |
| Appearance draft / `views/profile.js` | clean ↔ dirty; saving persists a captured draft; disposal restores persisted preferences | Explicit draft machine with terminal disposed state. Editing after save becomes dirty again; leaving while a save is pending cannot reapply an old preview. |
| Shortcut capture / `views/profile.js` | idle → recording → idle on supported key/cancel/reset; disposal → disposed | Explicit capture machine plus action ID. Conflicts are derived from bindings and movement keys and keep save disabled. |
| Username availability / auth and profile views | debounce → pending lookup → current-value hint, or ignored late response | Existing input-value check is the authority; validation errors remain attached to fields. This is separate from form submission state. |
| Preference toggles and selections | on/off (notes, timer, reveal password), or finite catalog choice | Existing booleans/catalog IDs are already explicit, independent states. They do not need generic lifecycle machinery. |

## Server lifecycle inventory

| Flow / owner | States and transitions | Representation and boundary |
|---|---|---|
| Match / `CompetitiveMatch` | WAITING → IN_PROGRESS → FINISHED / ABANDONED; WAITING may end early; active → CANCELLED on worker interruption/error | `MatchStatus.canTransitionTo` and one match-thread transition method. Existing database values remain unchanged. Cancellation cleanup stops boards and unregisters the match; startup still cancels interrupted database rows. |
| Match outcome / `CompetitiveMatch` | undecided → one immutable result | Existing atomic compare-and-set is the transition authority. Finishing, disconnect, forfeit and time limit still enter one event queue; result persistence stays transactional/idempotent. Lifecycle status does not replace outcome arbitration. |
| Result recording / `CompetitiveMatch` | PENDING → RECORDING → READY | `ResultPhase` separates a decided result from finished persistence. Snapshot `outcomeFinal` is true only when result details are ready, even if persistence failed gracefully and no awards are available. |
| Preview agreement / `CompetitiveMatch` | NOT_OFFERED, or VOTING → ENABLED / DISABLED | `PreviewStatus` replaces offered/open/enabled flags. First vote per player wins; both yes enables, timeout/unanswered disables; countdown follows the decision. Uses remain counters owned by the match thread. |
| Practice / `PracticeSession` | CREATED → PLAYING → FINISHING → SOLVED; PLAYING → LEFT / ABANDONED; nonterminal → STOPPED on interruption/error | One volatile `Status` replaces accepting/over flags. No moves during recording, no restart, cleanup always stops the board. Protocol status strings remain compatible. |
| Board worker / `WorkerLifecycle` | READY → RUNNING → STOPPED, or READY → STOPPED | Atomic lifecycle shared by individual/shared workers. Exactly one consumer may start; interruption and failure also stop admission. READY accepts queued moves for compatibility with executor startup. |
| Puzzle completion / `SudokuGame` | EDITING → SOLVED | `PuzzleStatus` is independent of the worker lifecycle: a solved board stays solved after its thread stops. Direct test/game-engine calls preserve existing rules. |
| Shared board completion / `SharedBoardGame` | incomplete → full | Derived from the immutable snapshot's filled/total counts. Owners make claims irreversible; wrong-entry values/authorship remain editable under the existing rules. |
| Matchmaking worker / `MatchmakingService` | NEW → RUNNING → STOPPED, or NEW → STOPPED | Explicit lifecycle; synchronized start/stop make repeated application events idempotent and prevent reopening a stopped service. |
| Matchmaking membership / `MatchmakingService` | absent → waiting → reserved pair (removed under lock) → registered match, or queue.error | Existing locked maps are the ownership state. A second queued boolean would create inconsistent states. Database queue rows remain a best-effort mirror, not matchmaking authority. |
| Session ownership / `MatchRegistry` | unregistered → registered for all players → unregistered | Existing synchronized register/unregister and by-player/by-ID maps. A game cannot register only one of its players or overwrite an active game. |
| Puzzle refill / `PuzzlePool` | IDLE → REFILLING → IDLE, per difficulty | Explicit atomic `RefillState`. One worker refills each difficulty; rejected execution returns ownership to IDLE. Executor shutdown owns overall service termination. |
| Player connection / `ConnectionRegistry`, `ClientConnection` | absent → connected; replacement closes old connection; close removes only matching connection | Existing connection identity checks and WebSocket ready state own this machine. Match disconnect-grace timing is separate and owned by the match/practice thread. |
| Authentication / Spring Security, `SessionService` | anonymous → guest / registered; guest → registered; logout/expiry → anonymous | Existing security context/session-ID rotation and roles are authoritative. No new parallel auth state or security bypass. |
| Login throttle / `LoginThrottle` | allowed → blocked after 10 recent failures; pruning expiry/success → allowed | Derived from synchronized failure timestamps and the clock. Threshold and window remain unchanged. |
| Password reset / `ResetTokenRepository`, `PasswordResetService` | issued → usable → used, or expired; unknown token → invalid | Existing database predicates (`used_at IS NULL`, `expires_at > now`) define usability; password/token updates remain in the existing transaction. No second in-memory token status. |
| Guest conversion / `AccountService` | guest → registered with transferred progress | Existing database transaction and unique-account checks own the conversion. Registration failure rolls back all conversion effects. |
| Result persistence / `MatchService`, `MatchRepository` | waiting → in_progress → completed/abandoned; restart → cancelled | Existing conditional SQL and transactions prevent duplicate awards. Ratings/XP/achievements commit together; broadcasts happen after commit. |
| Achievement / `AchievementService` | locked/progressing → earned | Earned status and progress derive from persisted statistics and achievement rows. Existing uniqueness guards persist an award once. |

## Verification

- `sh ./mvnw test`: all server unit, integration, concurrency, persistence and security tests.
- `npm ci && npm test`: client transition, stale-socket/reply, request, submission, modal,
  focus and board navigation regression tests. Node dependencies are for tests only; the browser
  still runs native ES modules with no build step or runtime package dependency.
- The four existing `e2e/e2e_*.py` scenarios run against a separate demo database. Set
  `BROWSER_CHANNEL=chromium` to use Playwright's bundled Chromium instead of installed Chrome.
- The browser lifecycle regression scenario `e2e/e2e_lifecycles.py` checks real Escape tap/release
  behavior, Tab traversal, results protection and fast difficulty changes.
