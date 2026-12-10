"""Black-box end-to-end test of ranked shared-board mode: two players fill one board and see each other's changes."""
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
sys.stdout.reconfigure(encoding="utf-8")  # dialogs contain characters like − and ·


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


def register(page, username):
    page.goto(f"{BASE}/#/register")
    page.get_by_label("unique username").fill(username)
    page.locator("input[name=new-password]").fill(PASSWORD)
    page.locator("input[name=confirm-password]").fill(PASSWORD)
    expect(page.get_by_text(f"{username} is available")).to_be_visible(timeout=5000)
    page.get_by_role("button", name="create account").click()
    expect(page.get_by_role("heading", name="edit profile")).to_be_visible(timeout=10000)


def cell(page, i):
    return page.locator(".board .cell").nth(i)


def enter(page, i, digit):
    cell(page, i).click()
    page.keyboard.press(str(digit))


with sync_playwright() as p:
    browser = p.chromium.launch(channel=os.environ.get("BROWSER_CHANNEL", "chrome"), headless=True)
    a = browser.new_context(viewport={"width": 1440, "height": 1000}).new_page()
    b = browser.new_context(viewport={"width": 1440, "height": 1000}).new_page()
    watch(a, "A")
    watch(b, "B")
    alice, bob = f"alice_{SUFFIX}", f"bob_{SUFFIX}"
    register(a, alice)
    register(b, bob)

    # --- lobby: Ranked -> Shared board -> easy
    for page in (a, b):
        page.goto(f"{BASE}/#/play")
        page.get_by_role("button", name="Ranked").click()
        expect(page.get_by_role("button", name="Individual boards")).to_be_visible()
        page.get_by_role("button", name="Shared board").click()
        expect(page.locator(".mode-blurb")).to_contain_text("each mistake costs a point")
        page.locator(".diff-card", has_text="easy").click()
    shot(a, "s01-lobby-shared")
    # the board choice is only offered for ranked
    a.get_by_role("button", name="Casual").click()
    expect(a.get_by_role("button", name="Shared board")).to_be_hidden()
    a.get_by_role("button", name="Ranked").click()
    a.get_by_role("button", name="find match").click()
    expect(a.locator(".search-meta")).to_contain_text("Ranked · shared board")
    shot(a, "s02-searching")
    b.get_by_role("button", name="find match").click()

    for page in (a, b):
        expect(page.locator(".board")).to_be_visible(timeout=10000)
        page.wait_for_function("() => !document.querySelector('.board-cover') || document.querySelector('.board-cover').hidden", timeout=10000)
    expect(a.locator(".scoreboard")).to_be_visible()

    texts = a.locator(".board .cell").all_inner_texts()
    givens = [int(t) if t.strip().isdigit() else 0 for t in texts]
    assert texts == b.locator(".board .cell").all_inner_texts(), "players received different boards"
    solution = solve(givens[:])
    empties = [i for i, g in enumerate(givens) if g == 0]
    c0, c1, c2 = empties[0], empties[1], empties[2]

    # 1. Alice claims a cell: Bob sees it, in the opponent's color, and can't change it.
    enter(a, c0, solution[c0])
    expect(cell(b, c0)).to_have_text(str(solution[c0]), timeout=5000)
    b.wait_for_function(f"() => document.querySelectorAll('.board .cell')[{c0}].classList.contains('theirs')", timeout=5000)
    a.wait_for_function(f"() => document.querySelectorAll('.board .cell')[{c0}].classList.contains('mine')", timeout=5000)
    enter(b, c0, 1 if solution[c0] != 1 else 2)
    time.sleep(0.3)
    expect(cell(b, c0)).to_have_text(str(solution[c0]))

    # 2. Bob makes a mistake: Alice sees the wrong number in red, outlined in Bob's color.
    wrong = next(d for d in range(1, 10) if d != solution[c1])
    enter(b, c1, wrong)
    expect(cell(a, c1)).to_have_text(str(wrong), timeout=5000)
    a.wait_for_function(f"() => {{ const c = document.querySelectorAll('.board .cell')[{c1}]; return c.classList.contains('wrong') && c.classList.contains('theirs'); }}", timeout=5000)
    expect(a.locator(".scoreboard .side.them .detail")).to_contain_text("1 ✗")
    shot(a, "s03-alice-sees-bobs-mistake")

    # 3. Alice can't erase Bob's entry, but she can type over it with the right number.
    cell(a, c1).click()
    a.keyboard.press("Backspace")
    expect(a.get_by_text("You can only erase your own entries")).to_be_visible(timeout=3000)
    expect(cell(a, c1)).to_have_text(str(wrong))
    a.keyboard.press(str(solution[c1]))
    expect(cell(b, c1)).to_have_text(str(solution[c1]), timeout=5000)
    b.wait_for_function(f"() => !document.querySelectorAll('.board .cell')[{c1}].classList.contains('wrong')", timeout=5000)

    # 4. Bob makes a mistake and erases it: the erase shows on Alice's board too.
    enter(b, c2, next(d for d in range(1, 10) if d != solution[c2]))
    a.wait_for_function(f"() => document.querySelectorAll('.board .cell')[{c2}].classList.contains('wrong')", timeout=5000)
    cell(b, c2).click()
    b.keyboard.press("Backspace")
    expect(cell(a, c2)).to_have_text("", timeout=5000)

    # 5. Reloading restores the shared board from Bob's side.
    b.reload()
    expect(b.locator(".board")).to_be_visible(timeout=10000)
    b.wait_for_function(f"() => document.querySelectorAll('.board .cell')[{c0}]?.classList.contains('theirs')", timeout=10000)
    shot(b, "s04-bob-after-reload")

    # 6. Fill the board (including the cell Bob erased): Bob takes 5 cells with 2 mistakes, Alice the rest.
    rest = empties[2:]
    for i in rest[:5]:
        enter(b, i, solution[i])
        expect(cell(a, i)).to_have_text(str(solution[i]), timeout=5000)
    for i in rest[5:]:
        enter(a, i, solution[i])

    try:
        expect(a.get_by_role("heading", name="You won!")).to_be_visible(timeout=15000)
    except AssertionError:
        shot(a, "fail-a")
        shot(b, "fail-b")
        board_a = a.locator(".board .cell").all_inner_texts()
        print("empty on A:", [i for i, t in enumerate(board_a) if not t.strip().isdigit()],
              "meta:", a.locator(".game-meta").inner_text())
        raise
    expect(b.get_by_role("heading", name="So close!")).to_be_visible(timeout=15000)
    win_text = a.locator(".modal").inner_text()
    print("winner dialog:", win_text.replace("\n", " | "))
    print("loser dialog:", b.locator(".modal").inner_text().replace("\n", " | "))
    assert "The board is full" in win_text, "result should explain the full board"
    assert "+16" in win_text, "shared-board matches are rated (+16 for equal ratings)"
    shot(a, "s05-result-winner")
    shot(b, "s06-result-loser")

    # 7. History labels the match.
    a.get_by_role("dialog").get_by_role("button", name="back to lobby").click()
    a.goto(f"{BASE}/#/profile/history")
    expect(a.locator("table.history")).to_contain_text("ranked · shared board", timeout=5000)
    shot(a, "s07-history")
    browser.close()

print("\nCONSOLE/PAGE ERRORS:" if errors else "\nNo console errors.")
for e in errors:
    print("  ", e)
print("E2E SHARED-BOARD TEST PASSED")
