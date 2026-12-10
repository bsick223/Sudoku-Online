"""Black-box end-to-end test: two players register, get matched, and one solves the puzzle."""
import os
import random
import sys
import time

from playwright.sync_api import sync_playwright, expect

BASE = os.environ.get("BASE", "http://localhost:8080")
OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
SUFFIX = str(random.randint(1000, 9999))
PASSWORD = "cedar river moon lantern"
errors = []


def solve(grid):
    """Plain backtracking solver over a flat 81-int list."""
    def ok(i, d):
        r, c = divmod(i, 9)
        for k in range(9):
            if grid[r * 9 + k] == d or grid[k * 9 + c] == d:
                return False
        br, bc = r - r % 3, c - c % 3
        return all(grid[(br + y) * 9 + bc + x] != d for y in range(3) for x in range(3))

    def go():
        try:
            i = grid.index(0)
        except ValueError:
            return True
        for d in range(1, 10):
            if ok(i, d):
                grid[i] = d
                if go():
                    return True
                grid[i] = 0
        return False

    assert go(), "unsolvable"
    return grid


def shot(page, name):
    page.screenshot(path=os.path.join(OUT, f"{name}.png"), full_page=False)


def watch(page, who):
    page.on("console", lambda m: errors.append(f"[{who}] console.{m.type}: {m.text}") if m.type in ("error", "warning") else None)
    page.on("pageerror", lambda e: errors.append(f"[{who}] pageerror: {e}"))


def register(page, username, email):
    page.goto(f"{BASE}/#/register")
    page.get_by_label("email (optional, for password resets)").fill(email)
    page.get_by_label("unique username").fill(username)
    page.locator("input[name=new-password]").fill(PASSWORD)
    page.locator("input[name=confirm-password]").fill(PASSWORD)
    expect(page.get_by_text(f"{username} is available")).to_be_visible(timeout=5000)
    return page


with sync_playwright() as p:
    browser = p.chromium.launch(channel=os.environ.get("BROWSER_CHANNEL", "chrome"), headless=True)
    ctx_a = browser.new_context(viewport={"width": 1440, "height": 1000})
    ctx_b = browser.new_context(viewport={"width": 1440, "height": 1000})
    a, b = ctx_a.new_page(), ctx_b.new_page()
    watch(a, "A")
    watch(b, "B")

    # --- login page + registration
    a.goto(BASE)
    expect(a.get_by_role("heading", name="log in")).to_be_visible()
    shot(a, "01-login")
    alice, bob = f"alice_{SUFFIX}", f"bob_{SUFFIX}"
    register(a, alice, f"{alice}@example.com")
    shot(a, "02-register-filled")
    a.get_by_role("button", name="create account").click()
    expect(a.get_by_role("heading", name="edit profile")).to_be_visible(timeout=10000)
    shot(a, "03-edit-profile-after-register")
    # choose an avatar and save
    a.get_by_role("radio", name="Owl").click()
    a.get_by_role("button", name="save changes").click()
    expect(a.get_by_text("Profile saved")).to_be_visible()

    register(b, bob, f"{bob}@example.com")
    b.get_by_role("button", name="create account").click()
    expect(b.get_by_role("heading", name="edit profile")).to_be_visible(timeout=10000)

    # --- lobby: ranked easy for both
    for page in (a, b):
        page.goto(f"{BASE}/#/play")
        page.get_by_role("button", name="Ranked").click()
        page.locator(".diff-card", has_text="easy").click()
    shot(a, "04-lobby")
    a.get_by_role("button", name="find match").click()
    expect(a.get_by_role("button", name="searching…")).to_be_visible()
    shot(a, "05-searching")
    b.get_by_role("button", name="find match").click()

    # --- match found -> countdown -> playing
    for page in (a, b):
        expect(page.locator(".board")).to_be_visible(timeout=10000)
    # both answer the start-of-match "allow previews?" question (previews are tested in e2e_previews.py)
    for page in (a, b):
        page.get_by_role("button", name="no thanks").click()
    shot(a, "06-countdown")
    a.wait_for_function("() => !document.querySelector('.board-cover') || document.querySelector('.board-cover').hidden", timeout=10000)

    cells = a.locator(".board .cell")
    texts = cells.all_inner_texts()
    givens = [int(t) if t.strip().isdigit() else 0 for t in texts]
    clue_count = sum(1 for g in givens if g)
    print("clues on board:", clue_count)
    assert 36 <= clue_count <= 45, f"easy puzzle should have 36-45 clues, got {clue_count}"
    # both players received the same puzzle
    texts_b = b.locator(".board .cell").all_inner_texts()
    assert texts == texts_b, "players received different puzzles"
    solution = solve(givens[:])
    empties = [i for i, g in enumerate(givens) if g == 0]

    # Bob fills a few correct cells so Alice's minimap/progress moves.
    for i in empties[-6:]:
        b.locator(".board .cell").nth(i).click()
        b.keyboard.press(str(solution[i]))

    # Alice: one deliberate mistake first, then fix it.
    first = empties[0]
    wrong = next(d for d in range(1, 10) if d != solution[first])
    cells.nth(first).click()
    a.keyboard.press(str(wrong))
    a.wait_for_selector(".board .cell.wrong", timeout=5000)
    # try to overwrite a fixed number (should be ignored client-side)
    fixed = next(i for i, g in enumerate(givens) if g)
    cells.nth(fixed).click()
    a.keyboard.press("1" if givens[fixed] != 1 else "2")
    assert cells.nth(fixed).inner_text().strip() == str(givens[fixed]), "fixed number changed!"
    # notes mode: pencil a candidate, then undo it
    cells.nth(empties[1]).click()
    a.keyboard.press("n")
    a.keyboard.press("4")
    a.wait_for_selector(".board .cell .notes")
    shot(a, "07-game-in-progress")
    a.keyboard.press("n")
    a.keyboard.press("Control+z")
    # fill in everything except the last cell
    for i in empties[:-1]:
        cells.nth(i).click()
        a.keyboard.press(str(solution[i]))
    a.wait_for_function("() => !document.querySelector('.board .cell.wrong')", timeout=5000)
    time.sleep(0.4)
    shot(b, "08-opponent-view")
    # last cell -> win
    cells.nth(empties[-1]).click()
    a.keyboard.press(str(solution[empties[-1]]))

    expect(a.get_by_role("heading", name="You won!")).to_be_visible(timeout=10000)
    expect(b.get_by_role("heading", name="So close!")).to_be_visible(timeout=10000)
    shot(a, "09-result-winner")
    shot(b, "10-result-loser")
    win_text = a.locator(".modal").inner_text()
    lose_text = b.locator(".modal").inner_text()
    print("winner dialog:", win_text.replace("\n", " | "))
    print("loser dialog:", lose_text.replace("\n", " | "))
    assert "1016" in win_text and "+16" in win_text, "winner should be 1016 (+16)"
    assert "984" in lose_text, "loser should be 984"

    # --- leaderboard (live) + history
    a.get_by_role("dialog").get_by_role("button", name="back to lobby").click()
    a.goto(f"{BASE}/#/leaderboard")
    expect(a.locator(".lb-row.me").first).to_be_visible()
    time.sleep(0.5)
    shot(a, "11-leaderboard")
    lb = a.locator(".lb-list").first.inner_text()
    print("leaderboard pinned:", lb.replace("\n", " | "))

    a.goto(f"{BASE}/#/profile")
    expect(a.get_by_role("heading", name="Recent Games")).to_be_visible()
    time.sleep(0.4)
    shot(a, "12-profile-overview")
    a.goto(f"{BASE}/#/profile/history")
    expect(a.locator("table.history")).to_be_visible()
    shot(a, "13-history")
    a.goto(f"{BASE}/#/profile/achievements")
    expect(a.get_by_text("First Victory")).to_be_visible()
    shot(a, "14-achievements")
    a.goto(f"{BASE}/#/profile/appearance")
    a.get_by_role("radio", name="Midnight").click()
    shot(a, "15-appearance")
    a.get_by_role("button", name="save changes").click()
    expect(a.get_by_text("Saved to your profile")).to_be_visible()
    a.goto(f"{BASE}/#/profile/gameplay")
    expect(a.get_by_role("heading", name="gameplay")).to_be_visible()
    shot(a, "16-gameplay")

    browser.close()

print("\nCONSOLE/PAGE ERRORS:" if errors else "\nNo console errors.")
for e in errors:
    print("  ", e)
print("E2E MATCH TEST PASSED")
