# Sudoku Online

A browser-based competitive Sudoku game. Two players get the same puzzle and race to solve it on their own boards; the first correct board wins. Ratings go up and down like chess Elo, players level up with XP, earn achievements, and climb a leaderboard for each difficulty.

<p align="center"><img src="docs/screenshot.png" alt="Sudoku Online game screen" width="320"></p>

<p align="center"><img src="docs/two-player-match.png" alt="Two players in a live match" width="640"></p>

**Team:** Alex Luo, Alon Fauni, Brendan Sick, Elias-Michael Geller, Karl Revale, Lucas Wang, Michelle Fosu, Om Chachad

| | |
|---|---|
| Front end | HTML, CSS and plain JavaScript (ES modules, no framework, no build step) |
| Back end | Java 21, Spring Boot 4.1.2 (Spring MVC, Spring Security 7, WebSocket, Spring JDBC) |
| Database | MySQL 8.4 (H2 in MySQL mode for automated tests) |
| Build | Maven 3.9.11 through the included Maven Wrapper (`mvnw` / `mvnw.cmd`) |

- **Run it:** see [DEPLOYMENT.md](DEPLOYMENT.md) (short version below).
- **Tests:** see [TESTING.md](TESTING.md) for server, client-state and browser regression suites.
- **State machines:** [lifecycle inventory and transition ownership](docs/STATE_MACHINES.md).

---

## Quick start

**Easiest:** after the one-time database setup (step 1 below), double-click **`start.cmd`** (Windows) or run `sh start.sh` (macOS/Linux). It asks for the database password and starts the server. With no MySQL installed, `start.cmd demo` runs on a built-in database.

```powershell
# 1. One time: create the database and its account (needs MySQL 8.4 and Java 21)
$env:SUDOKU_DB_PASSWORD = "choose-a-password"
powershell -ExecutionPolicy Bypass -File .\scripts\setup-database.ps1

# 2. Every time: start the server (tables are created automatically on first start)
$env:SUDOKU_DB_PASSWORD = "choose-a-password"
.\mvnw.cmd spring-boot:run
```

Open **http://localhost:8080**. Other computers on the same network use the address printed in the server window (for example `http://192.168.1.23:8080`).

No MySQL handy? `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"` runs the same game on an embedded database stored in `./data`.

---

## Features

### Accounts and guests
- **Register** with a username (3–30 letters, digits, underscores; unique ignoring case), an optional email, and a password. Passwords follow NIST guidance: 15+ characters, no forced symbols (passphrases and Unicode welcome), and known-breached passwords are refused.
- **Log in** with username (any capitalization) or email. Optionally stay signed in for 14 days. Ten failed attempts lock that login for 15 minutes.
- **Forgot password:** a single-use link that expires in 30 minutes. With no mail server configured, the "email" is printed in the server window.
- **Play as guest:** guests can practise, play casual matches and browse the leaderboard. Ranked play, profiles and the leaderboard listing need an account. When a guest signs up, their XP and match history move to the new account.

### Playing
- **Modes:** *Ranked* (rated 1-on-1, accounts only), *Casual* (unrated 1-on-1, open to guests) and *Practice* (solo). Ranked is played on **individual boards** or on a **shared board**.
- **Shared board (ranked):** both players fill in one board and see every change the other makes: claimed cells, wrong entries and erasures. The first correct entry in a cell claims it for that player and locks it. A wrong entry stays on the board, in red, until either player types over it or the player who made it erases it. **Score = cells claimed − mistakes.** When the board is full (or at the time limit) the higher score wins, then fewer mistakes, otherwise it's a draw. Ratings change exactly as in individual-board ranked matches. Shared wins don't count toward Fast & Focused, Flawless, Daily Streak or best time, which need a puzzle solved alone.
- **Difficulties:** easy (36–45 clues), medium (27–35) and hard (22–26). Every puzzle is generated on the server and verified to have exactly one solution. Both players in a match get the same puzzle.
- **Matchmaking:** join or leave a queue before the match. Ranked pairs the closest rating within a window (±400, widening by 100 every 10 seconds of waiting); ties go to whoever has waited longest.
- **The board:** starting numbers are locked. Enter, change and erase answers with the mouse, touch or keyboard. Every entry is checked against the solution on the server and wrong ones turn red. Also: pencil notes, undo/redo, highlighting of the row, column, box and matching digits, a number pad that dims finished digits, and a timer.
- **Opponent preview:** a minimap shows which of your opponent's rows, columns and boxes are complete, plus their progress bar. Their numbers are never shown.
- **Previews (individual boards, ranked and casual):** when a match is found, both players are asked "allow previews?" (answer with the buttons or the **Y** / **N** keys; 10 seconds to answer; no answer counts as no). Only if both say yes, each player can peek at the opponent's board **3 times, 5 seconds each**. A preview shows the starting numbers and which cells the opponent has filled (shaded) or got wrong (red), never their numbers. The opponent is told each time ("alice previewed your board (2 left)"). Shared-board matches don't ask, since both players already see the whole board. The vote time, number of previews and length are settings (`sudoku.match.preview-*`).
- **Fair endings:** the first correct board wins. A player who disconnects has 20 seconds to come back (reloading the page resumes the game exactly); otherwise they forfeit. You can forfeit on purpose. After 30 minutes, the player with more correct cells wins.

### Progress
- **Elo ratings** per difficulty, starting at 1000 (K = 32: equal players move ±16).
- **XP and levels:** a win earns 2× the difficulty's base XP (easy 40, medium 60, hard 80), a loss 1×, a practice solve ½×. Level *n* to *n+1* costs 100·*n* XP.
- **Achievements:** First Victory, Flawless, Fast & Focused, Expert Solver, Daily Streak, Rising Star, 100 Wins and Perfect Month, each with a progress bar.
- **Leaderboards** for easy, medium and hard. Your own row is pinned on top and highlighted in place, with a "jump to my position" control. Standings refresh live when any ranked match ends.
- **Profile:** overview, edit profile (display name, username, avatar), match history with filters and paging, achievements, appearance (Classic / Paper / Midnight board themes plus four accent colors) and gameplay (keybind preset, rebindable shortcuts with conflict detection, timer on/off).

---

## How the course requirements are met

| Requirement | Where |
|---|---|
| Login authenticated against a central server | Spring Security on the Java server: `AuthController`, `SecurityConfig`, `SessionService`. Server-side sessions with salted PBKDF2 password hashes. |
| Different experience for authenticated users and guests; guests can register | Guests: practice, casual play, read-only leaderboard. Accounts: ranked play, ratings, profile, history, achievements, saved preferences. `POST /api/auth/register` from a guest session converts the guest (`AccountService.register`). |
| Aesthetically pleasing GUI (no command-line program) | Browser UI built from the team's mockups (`src/main/resources/static`). |
| Multi-threading (beyond chat) | Every match runs on its own thread (`CompetitiveMatch implements Runnable`), and so does each player's board (`SudokuGame implements Runnable`). A dedicated **matchmaker** thread pairs players, and background **puzzle-generator** threads keep boards ready (`PuzzlePool`). Thread-safety comes from `BlockingQueue` hand-offs, a `ReentrantLock` around the queues, `ConcurrentHashMap` registries, atomic outcome decisions and `ConcurrentWebSocketSessionDecorator`. See *Concurrency* below. |
| Networking (beyond chat) | REST over HTTP plus a WebSocket game protocol over the LAN. The server listens on all interfaces and prints its LAN address. |
| Back-end logic written in Java | All game rules, generation, matchmaking, ratings and persistence are Java (`src/main/java`). |
| No Java UX, no JSP | The front end is static HTML/CSS/JS. |

### The team's High-Level Requirements

| # | Requirement | Status |
|---|---|---|
| 1 | Accounts and profiles: username, avatar, match results, ranks, achievements, board theme, keybinds | Done |
| 2 | Sudoku rules; enter/change/erase; fixed starting numbers; first solver wins | Done |
| 3 | Easy/medium/hard, exactly one solution, same puzzle for everyone in a match | Done |
| 4 | Choose a mode; join/leave matchmaking; one-on-one matches | Done |
| 5 | XP and levels; rating changes with results; view level, progress and rank | Done |
| 6 | Leaderboard by rank with username, position and rank; find your own standing | Done |
| 7 | *Optional* shared-board mode | Done (a ranked option: one board, live entries and mistakes, score = claimed − mistakes) |
| 8 | *Optional* board skins | Done (Classic, Paper, Midnight plus accent colors) |
| 9 | *Optional* opponent progress preview | Done (minimap plus progress bar; plus opt-in board previews, 3 × 5 s, when both players allow them) |
| 10–12 | *Optional* chat, friends, private lobbies | Not implemented |

---

## Architecture

```
Browser (HTML/CSS/JS)                         Java server (Spring Boot, embedded Tomcat)
  views: login, play, game, leaderboard,  ──HTTPS/HTTP──▶  REST controllers ──▶ services ──▶ repositories ──▶ MySQL
         profile tabs                     ◀── JSON ───      (Auth, Profile, Leaderboard, Catalog, Session)
  game-state.js  ◀── WebSocket /ws (JSON) ──▶  GameSocketHandler
                                                    │  queue.join / move / erase / forfeit
                                                    ▼
                                    MatchmakingService ── matchmaker thread ──▶ MatchService.createMatch
                                    PuzzlePool ── puzzle-generator threads          │
                                                                                     ▼
                                    CompetitiveMatch (match thread) ──▶ SudokuGame ×2 (one thread per player)
                                         │ decides the outcome once                 │ applies + checks moves
                                         ▼                                          ▼
                                    MatchService.recordResult (one DB transaction: result, Elo, XP, achievements)
```

### Packages (`src/main/java/edu/usc/sudoku`)

| Package | Classes (from the Detailed Design) |
|---|---|
| `puzzle` | `Difficulty`, `SudokuPuzzle`, `SudokuSolver` (bitmask backtracking with the fewest-candidates heuristic), `PuzzleGenerator` (the design's algorithm), `PuzzlePool` |
| `game` | `Cell`, `SudokuBoard`, `SudokuValidator`, `SudokuGame` (Runnable), `MoveResult`, `BoardProgress` |
| `player` | `Player` (abstract), `RegisteredPlayer`, `GuestPlayer` |
| `match` | `CompetitiveMatch` (Runnable, with `MatchStatus` WAITING / IN_PROGRESS / FINISHED / ABANDONED), `MatchResult`, `PracticeSession`, `MatchService`, `MatchRegistry`, `MatchRepository` |
| `matchmaking` | `MatchmakingService` (`findOpponent`, `createMatch`), `QueueEntry`, `QueueRepository` |
| `rating` | `EloRatingService` (K = 32), `LevelService`, `LevelInfo` |
| `leaderboard` | `LeaderBoard` (`getTopPlayers`, `getPlayerRank`) |
| `achievement` | `Achievement`, `AchievementService`, `PlayerStats` |
| `account` | `AccountService`, `CredentialPolicy`, `PasswordBlocklist`, `ProfileCatalog`, `Keybinds`, `GuestService`, `PasswordResetService`, `ProfileService`, repositories |
| `security` | `SecurityConfig`, `UserPrincipal`, `GuestPrincipal`, `SessionService`, `LoginThrottle` |
| `web` | REST controllers, `GameSocketHandler`, `ConnectionRegistry`, `ApiExceptionHandler` |

### Concurrency

- **Per-player game threads.** Each `SudokuGame` owns its board and is the only thread that touches it. WebSocket threads hand moves over through a bounded `BlockingQueue`, so both players' moves are applied in parallel without locks. Other threads read only immutable, `volatile` snapshots.
- **One decider per match.** Solved boards, forfeits, disconnects and the clock all arrive as events on the match thread's queue. The first event decides the result (`AtomicReference.compareAndSet`), so even simultaneous finishes yield exactly one winner. This is tested with a `CyclicBarrier`.
- **Matchmaker thread.** Joins and leaves (WebSocket threads) and pairing passes (matchmaker thread) share one `ReentrantLock`. A player can't be paired twice or after leaving; a test races 40 joining threads against the matchmaker. Matches are created outside the lock.
- **Producer/consumer puzzles.** Generator threads fill an `ArrayBlockingQueue` per difficulty; the matchmaker takes from it.
- **Virtual threads (Java 21)** run matches and games, so a waiting game costs almost nothing.

### WebSocket protocol (`/ws`, JSON)

| Client → server | Server → client |
|---|---|
| `queue.join {mode, difficulty}` · `queue.leave` | `queue.joined` · `queue.left` · `queue.error` |
| `practice.start {difficulty}` · `practice.leave` | `match.found` · `match.started` · `practice.started` |
| `move {row, col, value}` · `erase {row, col}` | `move.result {correct, mistakes, ...}` · `move.rejected` |
| `forfeit` · `resume` · `ping` | `opponent.progress` · `opponent.status` · `match.over` · `practice.over` |
| | `match.state` (resume after reload) · `leaderboard.updated` · `welcome` · `error` |

### Security
Server-side sessions with session-ID rotation at login. A CSRF token is required on every state-changing request. The WebSocket accepts only same-origin connections. Every SQL value is a bound parameter. The front end inserts player text only as text, never as HTML. A content security policy is set. Passwords are stored as salted PBKDF2-HMAC-SHA256, and logins are throttled after 10 failures. Profile edits check ownership before writing, so a player can't change someone else's profile by editing an ID.

### Database
The schema in `src/main/resources/schema.sql` extends the Detailed Design's three tables:

- **`users`:** adds preferences, XP and a case-insensitive username key.
- **`matches`:** adds mode, guest players, end reason, mistakes, XP and duration.
- **`matchmaking_queue`:** kept from the design.
- **New tables:** `guests`, `user_achievements`, `password_reset_tokens` and `app_settings`.

---

## Where this differs from the earlier team documents

These choices resolve conflicts between documents, mostly in favor of the newest one (the Testing Plan):

| Topic | Earlier document | Implemented | Why |
|---|---|---|---|
| Password rule | Mockup: 8+ chars, uppercase, number | 15–128 chars, no composition rule, breached-password check | Testing Plan A05–A07 |
| Username length | Mockup: 3–20 | 3–30 | Testing Plan A03 and the schema's VARCHAR(30) |
| Hard clue range | Tech Spec: 17–25 | 22–26 | Detailed Design and Testing Plan |
| Email | Login mockup asks for email | Email optional; log in with username **or** email | Testing Plan registers with username + password only |
| Persistence API | Deployment doc mentions JPA entities | Spring JDBC (`JdbcClient`) | The deployment doc's stack line says Spring JDBC; SQL stays visible and simple |
| Test framework | Testing Plan: JDK 17, JUnit 5.11.4 | Java 21, JUnit Jupiter 6.0.3 | Versions managed by Spring Boot 4.1.2 |
| Theme IDs | Mockup names Classic/Paper/Midnight | IDs `light` / `paper` / `dark` (labels unchanged) | Testing Plan uses "light"/"dark" |
| Timer | "Timer? Or infinite play" (open question) | Elapsed-time clock; 30-minute safety limit | Prevents matches that never end |
| Avatar photo upload | Mockup | Not implemented: 8 built-in avatars | Scope; required feature is "customize avatar" |

## Configuration
All settings live in `src/main/resources/application.properties` and can be overridden with environment variables:

| Variable | Default | Purpose |
|---|---|---|
| `SUDOKU_DB_PASSWORD` | *(required)* | MySQL password for the `sudoku` account |
| `SUDOKU_DB_USER` | `sudoku` | MySQL user |
| `SUDOKU_DB_URL` | `jdbc:mysql://127.0.0.1:3306/sudoku_online?...` | JDBC URL |
| `PORT` | `8080` | HTTP port |
| `SUDOKU_SESSION_TIMEOUT` | `2h` | Idle session expiry |
| `SUDOKU_PUBLIC_URL` | *(request host)* | Base URL used in reset links |
| `SUDOKU_PASSWORD_BLOCKLIST` | *(none)* | Extra breached-password list, one per line |

Game timings (`sudoku.match.*`, `sudoku.matchmaking.*`) are in the same file.

## Project layout
```
sudoku-online/
├─ pom.xml, mvnw, mvnw.cmd, .mvn/       Maven build (wrapper pins Maven 3.9.11)
├─ database/create-database.sql         creates the database and the least-privilege "sudoku" account
├─ database/verify.sql                  checks a deployed database
├─ scripts/setup-database.ps1 / .sh     runs create-database.sql with your chosen password
├─ src/main/java/edu/usc/sudoku/        Java back end
├─ src/main/resources/
│  ├─ application.properties            configuration
│  ├─ schema.sql                        database schema (idempotent)
│  └─ static/                           front end: index.html, css/, js/, fonts/ (Figtree, OFL)
├─ src/test/java/edu/usc/sudoku/        Java gameplay, integration and lifecycle tests
└─ tests/client/                       Browser state and interaction regression tests
```
