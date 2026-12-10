# Testing Sudoku Online

The automated suite implements the team's **Testing Plan**. Each JUnit test's display name starts with the Testing Plan case ID it covers (for example `A04`, `G37`, `MM10`), so test reports read like the plan.

## Running the tests

```
.\mvnw.cmd test                                  # Windows: the whole suite
./mvnw test                                      # macOS / Linux
.\mvnw.cmd test -Dtest=MatchmakingServiceTest    # one class
```

- **Environment:** Java 21 and JUnit Jupiter 6.0.3 (the version Spring Boot 4.1.2 manages), with AssertJ and Mockito.
- **Separate test database:** integration tests run the whole application against an in-memory H2 database in MySQL compatibility mode. It is created fresh and emptied before every test, so tests never touch the real MySQL data and need no MySQL server.
- **Regression:** the suite runs on every `mvnw test` and `mvnw package`. When a defect is found, it is reproduced as a test before it is fixed.

**Latest result:** 163 server tests and 25 client tests, 0 failures or errors. The five browser scenarios also pass with bundled Chromium (see `e2e/README.md`).

## Client lifecycle regression tests

The front end still uses plain ES modules with no build step. Node and jsdom are needed only for
the browser unit tests:

```sh
npm ci
npm test
```

These checks cover transition legality, terminal game states, stale sockets/replies, reconnect and
session takeover, exclusive queue/practice requests, preview request ownership, profile save
identity, appearance drafts, leaderboard request ordering/pagination, duplicate form submissions,
result confirmation/focus cleanup, and Tab/Shift+Tab through all 81 cells. See
[the state-machine inventory](docs/STATE_MACHINES.md) for ownership and invariants.

`WorkerLifecycleTest` and `LifecycleTest` add server checks for one-shot board workers, stopping
before startup, terminal match/practice states, failed match startup, and accepting no moves while
practice results are being recorded. The original game, persistence, security and concurrency
suites continue to run unchanged.

## Test types

| Type | Where |
|---|---|
| Unit | `SudokuSolverTest`, `PuzzleGeneratorTest`, `SudokuGameTest`, `SudokuValidatorTest`, `EloRatingServiceTest`, `LeaderBoardTest`, `CredentialPolicyTest`, `MatchmakingServiceTest` |
| White box | Validator branches (G27–G31); matchmaking selection rules (MM10–MM13); `FaultInjectionIntegrationTest` (W01, W03–W05) spies on the repository to check which branches write |
| Black box | REST behavior through MockMvc (`AccountIntegrationTest`, `ProfileIntegrationTest`), real sockets in `GameSocketIntegrationTest`, plus the browser checklist below |
| Integration / game sync | `CompetitiveMatchTest` runs the real match and game threads; `MatchPersistenceIntegrationTest`, `RestartPersistenceTest` and `GameSocketIntegrationTest` (real server on a random port, real HTTP sign-in and WebSockets) |
| Concurrency | A08 and N03 (barrier-synchronized requests), G26 and G37 (`CyclicBarrier`), and 40 threads joining matchmaking at once |
| Performance | N01 (registration < 5 s each), N02 (profile save < 300 ms each, measured to commit) |
| Regression | The whole suite, every build |

## Coverage of the Testing Plan

### 1. Player Accounts and Profiles

| IDs | Test class |
|---|---|
| A01, A04, A08, S01–S07, W02, W06, N01, N03 | `AccountIntegrationTest` |
| A02, A03, A05, A06, A07 | `CredentialPolicyTest` (unit) and `AccountIntegrationTest` (through the API) |
| P01–P08, S08, N02, D06, D07 | `ProfileIntegrationTest` (P07 also in `CredentialPolicyTest`) |
| W01, W03, W04, W05, N05 | `FaultInjectionIntegrationTest`: database failures are injected with a Mockito spy |
| D01, D02, D05 | `MatchPersistenceIntegrationTest` |
| D03 | `RestartPersistenceTest`: the application is stopped and started again on the same database files |
| D04, N04 | Browser checklist below (local storage and autofill are browser features) |

S06 note: session expiry is enforced by the server's `server.servlet.session.timeout` (default 2 h). The test checks that an expired (invalidated) session is refused and changes nothing.

### 2. Sudoku Gameplay Mechanics

| IDs | Test class |
|---|---|
| G01, G15, G16, G34, G35 | `PuzzleGeneratorTest` |
| G02–G14, G20, G24, G25, G32, G33, G39 | `SudokuGameTest` |
| G09–G11, G27–G31 | `SudokuValidatorTest` |
| G26, G36–G41 | `CompetitiveMatchTest` (engine threads), with G36–G41 again end-to-end in `GameSocketIntegrationTest` |
| G17–G19, G21–G23 | Browser checklist below |

### 3. Puzzles and Difficulty Levels

| IDs | Test class |
|---|---|
| PD01, PD02 | `SudokuSolverTest`: published unique puzzles return 1, ambiguous boards return more than 1 |
| PD03–PD05 | `PuzzleGeneratorTest`: 10 puzzles per difficulty, each in its clue range and uniquely solvable |
| Difficulty selector (white box, stress) | Browser checklist below |

### 4. Matchmaking and Game Modes

| IDs | Test class |
|---|---|
| MM01–MM13 | `MatchmakingServiceTest` |
| MM14–MM16 | `CompetitiveMatchTest` and `GameSocketIntegrationTest` |
| MM17 | `MatchPersistenceIntegrationTest` |

### 5. Leveling and Competitive Ranking

| IDs | Test class |
|---|---|
| LR01, LR04, LR05 | `MatchPersistenceIntegrationTest` (LR05 also `GameSocketIntegrationTest`) |
| LR02, LR03, LR06 | `EloRatingServiceTest` (LR06 sweeps every rating pair from 400 to 2400) |

### 6. Leaderboard

| Case | Test |
|---|---|
| Sort by rank, filter difficulty entries, current-player branch | `LeaderBoardTest` |
| Match completion branch, update after match, isolate difficulty updates, refresh pinned entry, sync connected players | `MatchPersistenceIntegrationTest` (`leaderboardUpdates`) and `GameSocketIntegrationTest` (`leaderboard.updated` broadcast) |
| Display, pin current player, preserve original entry, switch difficulty | Browser checklist below |

## Browser checklist (black box, run before each submission)

Open two browser windows that don't share cookies (a normal and a private window) at `http://localhost:8080`.

| # | Steps | Expected |
|---|---|---|
| 1 | Register in each window; log out and back in | Accounts work; header shows name, avatar and level |
| 2 | Choose Ranked, click easy/medium/hard quickly, then find match (difficulty selector, stress) | The last difficulty clicked is the one searched |
| 3 | Both windows: Ranked · easy · find match (G17) | Same board in both after the countdown, well under 10 s |
| 4 | Click cells (G21) | Selected cell, its row, column and box, and matching digits are highlighted |
| 5 | Enter a right and a wrong number (G18, G19) | The right one in the accent color; the wrong one red with a pink cell; mistakes count up |
| 6 | Try to change or erase a starting number (G20) | Nothing changes |
| 7 | Watch the other window while filling cells (G22, G23) | Opponent minimap and progress bar update; no numbers revealed |
| 8 | Notes (pencil or N), undo (Ctrl+Z), redo (Ctrl+Y) | Notes appear in small digits; undo and redo restore the board |
| 9 | Reload a window mid-match | Back in the same match with the same entries |
| 10 | Finish the puzzle | "You won!" (+16) and "So close!" (−16); both leaderboards update without reloading |
| 11 | Leaderboard tab (display, pin, preserve, switch) | Your row pinned on top and highlighted in the list; switching difficulty switches standings |
| 12 | Profile → appearance: Midnight; then start a game (P05) | The board uses the Midnight theme |
| 13 | Profile → gameplay: rebind erase to Delete (P06) | Delete erases your entries but not starting numbers; Backspace no longer erases |
| 14 | Close and reopen the browser (D04) | Your theme shows immediately, but you must log in again unless "keep me signed in" was ticked |
| 15 | Use the browser's password manager on login and register, and paste a password (N04) | Fields autofill (they declare `username`, `current-password`, `new-password`); pasting works; passwords stay masked |
| 16 | Play as guest → practice → sign up | Guest XP and games appear on the new account |

These steps were automated with Playwright (two isolated Chrome profiles plus a mobile-sized one) during development. The scripts are in `e2e/` for anyone who wants to rerun them.
