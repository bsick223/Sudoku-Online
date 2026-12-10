"""End-to-end checks of guest play, guest conversion, casual matches, resume, forfeit, keybinds,
password reset and logout. Usage: e2e_flows.py <screenshot dir> <server log file>"""
import os
import random
import re
import sys
import time

from playwright.sync_api import sync_playwright, expect

BASE = os.environ.get("BASE", "http://localhost:8080")
OUT, LOG = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
SUFFIX = str(random.randint(1000, 9999))
PASSWORD = "maple harbor quiet lantern"
errors = []


def solve(grid):
    def ok(i, d):
        r, c = divmod(i, 9)
        if any(grid[r * 9 + k] == d or grid[k * 9 + c] == d for k in range(9)):
            return False
        br, bc = r - r % 3, c - c % 3
        return all(grid[(br + y) * 9 + bc + x] != d for y in range(3) for x in range(3))

    def go():
        if 0 not in grid:
            return True
        i = grid.index(0)
        for d in range(1, 10):
            if ok(i, d):
                grid[i] = d
                if go():
                    return True
        grid[i] = 0
        return False

    assert go()
    return grid


def board_values(page):
    return [int(t) if t.strip().isdigit() else 0 for t in page.locator(".board .cell").all_inner_texts()]


def wait_playing(page):
    expect(page.locator(".board")).to_be_visible(timeout=10000)
    page.wait_for_function("() => { const c = document.querySelector('.board-cover'); return !c || c.hidden; }", timeout=10000)


def decline_previews(*pages):
    """Answers the start-of-match "allow previews?" question for each player (see e2e_previews.py)."""
    for page in pages:
        expect(page.get_by_role("heading", name="allow previews?")).to_be_visible(timeout=10000)
        page.get_by_role("button", name="no thanks").click()


def shot(page, name):
    page.screenshot(path=os.path.join(OUT, f"{name}.png"))


def watch(page, who):
    page.on("console", lambda m: errors.append(f"[{who}] {m.type}: {m.text}") if m.type in ("error",) else None)
    page.on("pageerror", lambda e: errors.append(f"[{who}] pageerror: {e}"))


def register(page, username, email=None):
    page.goto(f"{BASE}/#/register")
    if email:
        page.get_by_label("email (optional, for password resets)").fill(email)
    page.get_by_label("unique username").fill(username)
    page.locator("input[name=new-password]").fill(PASSWORD)
    page.locator("input[name=confirm-password]").fill(PASSWORD)
    page.get_by_role("button", name="create account").click()
    expect(page.get_by_role("heading", name="edit profile")).to_be_visible(timeout=10000)


with sync_playwright() as p:
    browser = p.chromium.launch(channel=os.environ.get("BROWSER_CHANNEL", "chrome"), headless=True)

    # ------------------------------------------------------------ 1. guest: practice, profile, convert
    g_ctx = browser.new_context(viewport={"width": 1280, "height": 900})
    g = g_ctx.new_page()
    watch(g, "guest")
    g.goto(BASE)
    g.get_by_role("button", name="play as guest").click()
    expect(g.get_by_role("button", name="Ranked")).to_be_disabled()
    guest_name = g.locator(".user-chip .name").inner_text()
    print("guest name:", guest_name)
    shot(g, "20-guest-lobby")
    g.get_by_role("button", name="Practice").click()
    g.locator(".diff-card", has_text="easy").click()
    g.get_by_role("button", name="start puzzle").click()
    wait_playing(g)
    givens = board_values(g)
    sol = solve(givens[:])
    for i, v in enumerate(givens):
        if v == 0:
            g.locator(".board .cell").nth(i).click()
            g.keyboard.press(str(sol[i]))
    expect(g.get_by_role("heading", name="Puzzle solved!")).to_be_visible(timeout=10000)
    practice_text = g.locator(".modal").inner_text()
    assert "+20" in practice_text, practice_text
    shot(g, "21-guest-practice-solved")
    g.get_by_role("dialog").get_by_role("button", name="back to lobby").click()
    g.goto(f"{BASE}/#/profile")
    expect(g.get_by_text("You are playing as a guest.")).to_be_visible()
    shot(g, "22-guest-profile")
    # guests cannot reach private profile data on the server
    status = g.evaluate("() => fetch('/api/profile').then(r => r.status)")
    assert status == 403, f"guest /api/profile should be 403, got {status}"

    # ------------------------------------------------------------ 2. casual match guest vs registered, resume, forfeit
    u_ctx = browser.new_context(viewport={"width": 1280, "height": 900})
    u = u_ctx.new_page()
    watch(u, "user")
    carol = f"carol_{SUFFIX}"
    register(u, carol, f"{carol}@example.com")
    for page in (g, u):
        page.goto(f"{BASE}/#/play")
        page.get_by_role("button", name="Casual").click()
        page.locator(".diff-card", has_text="medium").click()
        page.get_by_role("button", name="find match").click()
    decline_previews(g, u)
    wait_playing(g)
    wait_playing(u)
    clues = sum(1 for v in board_values(u) if v)
    assert 27 <= clues <= 35, f"medium should have 27-35 clues, got {clues}"
    # the registered player enters two answers, then reloads mid-match
    vals = board_values(u)
    sol_m = solve(vals[:])
    empties = [i for i, v in enumerate(vals) if v == 0]
    for i in empties[:2]:
        u.locator(".board .cell").nth(i).click()
        u.keyboard.press(str(sol_m[i]))
    time.sleep(0.5)
    u.reload()
    wait_playing(u)
    after = board_values(u)
    assert all(after[i] == sol_m[i] for i in empties[:2]), "entries were not restored after reload"
    print("resume after reload: OK")
    shot(u, "23-resumed-after-reload")
    # guest forfeits
    g.get_by_role("button", name="forfeit match").click()
    g.get_by_role("dialog").get_by_role("button", name="forfeit").click()
    expect(u.get_by_role("heading", name="You won!")).to_be_visible(timeout=10000)
    assert "forfeited" in u.locator(".modal").inner_text()
    assert "Rating" not in u.locator(".modal").inner_text(), "casual match should not change rating"
    shot(u, "24-casual-win-by-forfeit")
    u.get_by_role("dialog").get_by_role("button", name="back to lobby").click()

    # ------------------------------------------------------------ 3. guest converts to an account
    g.get_by_role("dialog").get_by_role("button", name="back to lobby").click()
    g.goto(f"{BASE}/#/register")
    expect(g.get_by_text("will move to your new account")).to_be_visible()
    dave = f"dave_{SUFFIX}"
    g.get_by_label("unique username").fill(dave)
    g.locator("input[name=new-password]").fill(PASSWORD)
    g.locator("input[name=confirm-password]").fill(PASSWORD)
    g.get_by_role("button", name="create account").click()
    expect(g.get_by_role("heading", name="edit profile")).to_be_visible(timeout=10000)
    g.goto(f"{BASE}/#/profile/history")
    expect(g.locator("table.history")).to_be_visible()
    history = g.locator("table.history").inner_text()
    assert "practice puzzle" in history and carol in history, history
    level_xp = g.evaluate("() => fetch('/api/session').then(r => r.json()).then(s => s.user.level.totalXp)")
    assert level_xp == 20, f"guest XP should carry over (20), got {level_xp}"
    print("guest conversion kept history and XP:", level_xp)
    shot(g, "25-converted-history")

    # ------------------------------------------------------------ 4. keybinding: erase -> Delete (P06)
    g.goto(f"{BASE}/#/profile/gameplay")
    g.get_by_role("button", name="Change shortcut for Erase cell").click()
    g.keyboard.press("Delete")
    g.get_by_role("button", name="save changes").click()
    expect(g.get_by_text("Preferences saved to your profile")).to_be_visible()
    g.reload()
    expect(g.locator(".keycap", has_text="Delete")).to_be_visible()
    g.goto(f"{BASE}/#/play")
    g.get_by_role("button", name="Practice").click()
    g.get_by_role("button", name="start puzzle").click()
    wait_playing(g)
    vals = board_values(g)
    empty = vals.index(0)
    cell = g.locator(".board .cell").nth(empty)
    cell.click()
    g.keyboard.press("5")
    expect(cell).to_have_text("5")
    g.keyboard.press("Backspace")  # no longer bound
    time.sleep(0.3)
    expect(cell).to_have_text("5")
    g.keyboard.press("Delete")
    expect(cell).to_have_text("")
    fixed = next(i for i, v in enumerate(vals) if v)
    g.locator(".board .cell").nth(fixed).click()
    g.keyboard.press("Delete")
    expect(g.locator(".board .cell").nth(fixed)).to_have_text(str(vals[fixed]))
    print("rebound erase key works; fixed clue protected")
    g.get_by_role("button", name="leave puzzle").click()
    g.get_by_role("dialog").get_by_role("button", name="leave puzzle").click()

    # ------------------------------------------------------------ 5. forgot / reset password
    r_ctx = browser.new_context(viewport={"width": 1280, "height": 900})
    r = r_ctx.new_page()
    watch(r, "reset")
    r.goto(f"{BASE}/#/forgot")
    r.get_by_label("email").fill(f"{carol}@example.com")
    r.get_by_role("button", name="send reset link").click()
    expect(r.get_by_role("heading", name="check your email")).to_be_visible()
    shot(r, "26-check-email")
    time.sleep(0.5)
    with open(LOG, encoding="utf-8", errors="replace") as f:
        links = re.findall(r"http://[^\s]+/#/reset\?token=[A-Za-z0-9_-]+", f.read())
    assert links, "reset link not found in server log"
    r.goto(links[-1].replace("http://localhost:8080", BASE))
    new_password = "a brand new evening passphrase"
    r.locator("input[autocomplete=new-password]").nth(0).fill(new_password)
    r.locator("input[autocomplete=new-password]").nth(1).fill(new_password)
    r.get_by_role("button", name="save new password").click()
    expect(r.get_by_role("heading", name="password updated")).to_be_visible()
    r.get_by_role("link", name="log in").click()
    r.get_by_label("email or username").fill(carol.upper())  # case-insensitive username
    r.locator("input[name=password]").fill(new_password)
    r.get_by_role("button", name="log in").click()
    expect(r.get_by_role("button", name="find match")).to_be_visible(timeout=10000)
    print("password reset + case-insensitive login: OK")

    # ------------------------------------------------------------ 6. logout invalidates the session (S04)
    r.locator(".user-chip .icon-btn").click()
    expect(r.get_by_role("heading", name="log in")).to_be_visible()
    status = r.evaluate("() => fetch('/api/profile').then(r => r.status)")
    assert status == 401, f"after logout /api/profile should be 401, got {status}"
    r.goto(f"{BASE}/#/profile")
    expect(r.get_by_role("heading", name="log in")).to_be_visible()
    print("logout: OK")

    # ------------------------------------------------------------ 7. mobile layout
    m_ctx = browser.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2, is_mobile=True, has_touch=True)
    m = m_ctx.new_page()
    watch(m, "mobile")
    m.goto(BASE)
    shot(m, "27-mobile-login")
    m.get_by_role("button", name="play as guest").click()
    m.get_by_role("button", name="Practice").click()
    m.get_by_role("button", name="start puzzle").click()
    wait_playing(m)
    m.locator(".board .cell").nth(board_values(m).index(0)).tap()
    shot(m, "28-mobile-game")
    overflow = m.evaluate("() => document.documentElement.scrollWidth > window.innerWidth")
    assert not overflow, "horizontal scroll on mobile"
    print("mobile: no horizontal overflow")

    browser.close()

print("\nCONSOLE/PAGE ERRORS:" if errors else "\nNo console errors.")
for e in errors:
    print("  ", e)
print("E2E FLOWS TEST PASSED")
