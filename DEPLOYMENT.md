# Deploying Sudoku Online

Step-by-step instructions for running Sudoku Online on a new computer (the "host"); other computers on the same local network then play in their browsers. The steps follow the team's Deployment Document.

**Stack:** HTML/CSS/JavaScript front end · Java 21 + Spring Boot 4.1.2 (Spring Security, WebSocket, Spring JDBC with MySQL Connector/J) · MySQL 8.4 · Maven 3.9.11 through the included Maven Wrapper. Maven downloads every library automatically, and Spring Boot serves both the front end and the back end through embedded Tomcat.

**Host requirements:** 4 GB RAM, a dual-core processor, 2 GB free disk, and internet access the first time (to download Maven and the libraries). **Clients:** any modern browser on the same network.

---

## 1. Install Java and MySQL, and extract the project

1. **Java 21 (JDK).** Install a Java 21 JDK, such as [Eclipse Temurin 21](https://adoptium.net/temurin/releases/?version=21) or [Oracle JDK 21](https://www.oracle.com/java/technologies/downloads/). Open a **new** terminal and check that both commands report 21 or higher:
   ```
   java -version
   javac -version
   ```
   If an older Java appears, set `JAVA_HOME` to the JDK 21 folder.
2. **MySQL 8.4.** Install [MySQL Community Server 8.4 LTS](https://dev.mysql.com/downloads/mysql/). Set a **root password** during setup and leave the server running as a service. In a new terminal, check `mysql --version`. On Windows, if `mysql` isn't found, add `C:\Program Files\MySQL\MySQL Server 8.4\bin` to `PATH`, or pass `-MySql "<full path to mysql.exe>"` in step 3.
3. **Extract** the project to a writable folder and open a terminal **in the project folder** (the one containing `pom.xml`). Run every command below from there.

## 2. Create the database and run the automated checks

1. **Start clean.** Make sure no older copy of Sudoku Online is running (nothing else should be using port 8080). If you are re-deploying over an old database and want a fresh start, drop it first: `mysql -u root -p -e "DROP DATABASE IF EXISTS sudoku_online"`.
2. **Choose a database password** for the game's own MySQL account and put it in an environment variable. Avoid quotes and backslashes.
   - Windows (PowerShell): `$env:SUDOKU_DB_PASSWORD = "choose-a-password"`
   - macOS/Linux: `export SUDOKU_DB_PASSWORD='choose-a-password'`
3. **Create the database and account** (you will be asked for the MySQL *root* password):
   - Windows: `powershell -ExecutionPolicy Bypass -File .\scripts\setup-database.ps1`
     (the `-ExecutionPolicy Bypass` part lets Windows run this one script; add `-MySql "C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe"` if `mysql` isn't on your PATH)
   - macOS/Linux: `sh scripts/setup-database.sh`

   This runs `database/create-database.sql`. It creates the `sudoku_online` database (utf8mb4) and a `sudoku` account that can only use that database. To do it by hand instead, replace `__SUDOKU_DB_PASSWORD__` in that file with your password and run `mysql -u root -p < database/create-database.sql`.
4. **Create the tables** (optional here: the server also does this on first start):
   ```
   mysql -u sudoku -p sudoku_online < src/main/resources/schema.sql
   ```
5. **Verify the database.** Every check should say `OK`:
   ```
   mysql -u sudoku -p sudoku_online < database/verify.sql
   ```
6. **Run the regression tests.** They use their own in-memory test database, so they never touch your data:
   - Windows: `.\mvnw.cmd test`
   - macOS/Linux: `./mvnw test`

   The first run downloads Maven 3.9.11 and the libraries (a few minutes). Expect `Tests run: 157, Failures: 0, Errors: 0` and `BUILD SUCCESS`. These include the shared-board tests (`SharedBoardGameTest`, `SharedBoardMatchTest`) and the preview tests (`PreviewTest`).

## 3. Start the server

The database password is never stored in the project; it is read from `SUDOKU_DB_PASSWORD` at launch. Set it in every new terminal before starting (see step 2.2).

```
# Windows
$env:SUDOKU_DB_PASSWORD = "choose-a-password"
.\mvnw.cmd spring-boot:run

# macOS / Linux
export SUDOKU_DB_PASSWORD='choose-a-password'
./mvnw spring-boot:run
```

Alternatively, build once and run the jar: `.\mvnw.cmd package -DskipTests`, then `java -jar target\sudoku-online.jar`.

Wait for this banner (no errors above it):

```
  Sudoku Online is running.
    On this computer:      http://localhost:8080
    On your local network: http://192.168.1.23:8080
```

At startup the server creates any missing tables, marks matches interrupted by the previous shutdown as cancelled, and starts its matchmaker and puzzle-generator threads. Open **http://localhost:8080**, choose **create account**, and you'll land in the game. Stop the server with **Ctrl+C**.

## 4. Let other players join over the local network

1. Use the **"On your local network"** address from the banner. To look it up yourself, run `ipconfig` (Windows, "IPv4 Address") or `ipconfig getifaddr en0` (macOS) / `hostname -I` (Linux).
2. Send that address, for example `http://192.168.1.23:8080`, to the other players. They open it in a browser on the same Wi-Fi or LAN.
3. **Windows Firewall:** the first time the server starts, Windows asks whether Java may communicate on networks. Allow it on **private** networks. If you dismissed the prompt, allow inbound TCP port 8080 for Java in *Windows Defender Firewall → Advanced settings → Inbound Rules*.

## 5. Verify the deployment

1. Open **two browser windows** that don't share cookies (for example a normal and a private window) and **create a different account in each**.
2. In both, choose **Ranked → Individual boards → easy → find match**. Within a few seconds both are asked **"allow previews?"**. Click **allow previews** (or press **Y**) in both windows; the 3-second countdown then starts and both see the same board. Then check:
   - Starting numbers can't be changed; the number pad, keyboard digits and erase work.
   - A wrong number turns red and counts as a mistake; a right one stays in the accent color.
   - The other window's opponent minimap and progress bar move as you fill cells.
   - Pencil notes (pencil button or **N**), **undo** (Ctrl+Z) and **redo** (Ctrl+Y) work.
   - Reloading the page mid-match puts you back in the same game.
   - **Previews:** click **preview (3 left)**. For 5 seconds the opponent card shows the other board's starting numbers, filled cells (shaded) and wrong cells (red), never their numbers, and the other window shows "… previewed your board (2 left)". The button then reads **(2 left)**.
3. Finish the puzzle in one window: that player sees **You won!** (+16 rating), the other **So close!** (−16), and both leaderboards update.
4. **Shared board:** in both windows choose **Ranked → Shared board → easy → find match** (no previews question here). Each window shows the other's entries as they happen: correct numbers claim the cell in that player's color, wrong numbers appear in red for both, and erasing your own wrong entry clears it for both. The scoreboard counts *claimed − mistakes*. Fill the board: the higher score wins (+16 / −16).
5. **Restart the server** (Ctrl+C, then start it again as in step 3) and log back in. The profile still shows the match in *history*, the new rating, XP, achievements and any saved appearance or shortcut settings.
6. Optional: choose **play as guest** on the login page to try the guest experience (practice and casual only), then **sign up** from the guest session; the guest's XP and games carry over.

## Optional settings

| Environment variable | Default | Use |
|---|---|---|
| `PORT` | 8080 | Change the web port |
| `SUDOKU_DB_URL` | `jdbc:mysql://127.0.0.1:3306/sudoku_online?serverTimezone=UTC&characterEncoding=UTF-8` | Database on another host or port |
| `SUDOKU_DB_USER` | `sudoku` | Different MySQL account |
| `SUDOKU_SESSION_TIMEOUT` | `2h` | How long an idle sign-in lasts |
| `SUDOKU_PUBLIC_URL` | *(request host)* | Base URL put in password-reset links |
| `SUDOKU_PASSWORD_BLOCKLIST` | *(none)* | File of extra breached passwords to refuse |

**Game rules.** Match timing and previews can be changed without editing code, as command-line options or environment variables, for example `java -jar target\sudoku-online.jar --sudoku.match.preview-uses=5` or `SUDOKU_MATCH_PREVIEWVOTE=0s`:

| Setting | Default | Use |
|---|---|---|
| `sudoku.match.countdown` | `3s` | Countdown before the board appears |
| `sudoku.match.time-limit` | `30m` | Longest a match can last |
| `sudoku.match.reconnect-grace` | `20s` | Time a disconnected player has to come back |
| `sudoku.match.preview-vote` | `10s` | Time to answer "allow previews?" (`0s` = don't ask, no previews) |
| `sudoku.match.preview-uses` | `3` | Previews per player when both allow them |
| `sudoku.match.preview-length` | `5s` | How long one preview shows |

**Browser tests (optional).** The scripts in `e2e/` (`e2e_match.py`, `e2e_flows.py`, `e2e_shared.py`, `e2e_previews.py`) play through the game in real Chrome windows against a running server; see `e2e/README.md`.

**Password-reset email.** No mail server is needed. A reset link is written to the server window (look for `EMAIL ... To: ...`), and the host can pass it to the player.

**Zero-setup demo (not for grading).** `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"` runs the game on an embedded database stored in `./data`, without MySQL.

## Troubleshooting

| Symptom | Fix |
|---|---|
| `Access denied for user 'sudoku'` at startup | `SUDOKU_DB_PASSWORD` is missing or differs from the password used in step 2.3. Set it in *this* terminal, or re-run the setup script. |
| `Communications link failure` | MySQL isn't running, or not on port 3306. Start the MySQL service, or set `SUDOKU_DB_URL`. |
| `Port 8080 was already in use` | Another program (or another copy of the server) uses 8080. Stop it or set `PORT=8081`. |
| New features (Shared board, previews) are missing | An older copy of the server is still running on 8080 and answering the browser. Close its terminal (or press Ctrl+C there), then start the server again. |
| Other computers can't connect | Same network? Firewall allowed (step 4.3)? Use the LAN address, not `localhost`. |
| `mvnw` errors about `JAVA_HOME` | Point `JAVA_HOME` at a JDK 21 folder (not a JRE) and open a new terminal. |
| "Not connected to the game server yet" in the browser | The game WebSocket reconnects automatically. If it persists, check that the server is still running. |
