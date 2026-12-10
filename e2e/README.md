# Browser end-to-end tests (optional)

These scripts drive real Chrome windows through the game as players would. They automate the browser checklist in [TESTING.md](../TESTING.md). They are optional: the required tests are the JUnit suite (`mvnw test`).

| Script | What it does |
|---|---|
| `e2e_match.py` | Two players register, queue for ranked easy, get the same puzzle, and one solves it (with a deliberate mistake, a pencil note and an undo). Checks the win/loss dialogs (+16 / −16), the live leaderboard, history, achievements and settings pages, and saves screenshots. |
| `e2e_shared.py` | Two players queue for ranked easy on a **shared board**. Checks that each sees the other's claimed cells, wrong entries and erasures; that you can't erase the opponent's entry but can type over it; that the board survives a reload; and the board-full result (score and ±16 rating). |
| `e2e_previews.py` | Two players in a casual match both **allow previews** (one with the button, one with the **Y** key). One previews the other's board (filled and wrong cells shown, numbers hidden), the other is notified, and the preview closes after 5 seconds. A second match where one player says no (the **N** key) has no previews. |
| `e2e_lifecycles.py` | Tab/Shift+Tab through every cell, quick Escape confirmation/cancellation, keyboard result actions, backdrop protection, return to lobby, and rapid leaderboard difficulty changes. |
| `e2e_flows.py` | Guest practice, then guest → account conversion (XP and history kept); a casual match with reload-and-resume and a forfeit; rebinding erase to Delete; forgot/reset password using the link printed in the server log; logout; mobile layout. |

## Running them

Requirements: Python 3.10+, Google Chrome, and a running Sudoku Online server on `http://localhost:8080`.

```
python -m venv .venv
.venv\Scripts\pip install playwright          (macOS/Linux: .venv/bin/pip install playwright)
.venv\Scripts\python e2e\e2e_match.py screenshots
.venv\Scripts\python e2e\e2e_flows.py screenshots path\to\server-log.txt
```

`e2e_flows.py` needs the server's console output saved to a file, because the password-reset "email" is printed there. For example, start the server with `java -jar target\sudoku-online.jar > server-log.txt`. The scripts create accounts with random names, so run them against a test database, not one with real players.

### Bundled Chromium (macOS/Linux)

All scripts retain Chrome as the default. To run without an installed Chrome browser:

```sh
python3 -m venv .venv
.venv/bin/pip install playwright
.venv/bin/python -m playwright install chromium
BASE=http://localhost:8080 BROWSER_CHANNEL=chromium .venv/bin/python e2e/e2e_lifecycles.py screenshots/lifecycles
```

Run the multiplayer scenarios one at a time: simultaneous scenarios can pair their test players
with each other. Use a separate demo/test database; the scenarios deliberately create accounts
and record matches. Pass the server log as the second argument to `e2e_flows.py`.
