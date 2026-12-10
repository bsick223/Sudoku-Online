"""Black-box end-to-end test of previews: the start-of-match vote, and peeking at the opponent's board."""
import math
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
WIDTH = int(os.environ.get("WIDTH", "1440"))  # browser window width, to check narrow layouts
sys.stdout.reconfigure(encoding="utf-8")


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


def queue_casual(*pages):
    for page in pages:
        page.goto(f"{BASE}/#/play")
        page.get_by_role("button", name="Casual").click()
        page.locator(".diff-card", has_text="easy").click()
        page.get_by_role("button", name="find match").click()
    for page in pages:
        expect(page.get_by_role("heading", name="allow previews?")).to_be_visible(timeout=10000)


def wait_playing(page):
    page.wait_for_function("() => document.querySelector('.board-cover')?.hidden", timeout=15000)


with sync_playwright() as p:
    browser = p.chromium.launch(channel=os.environ.get("BROWSER_CHANNEL", "chrome"), headless=True)
    a = browser.new_context(viewport={"width": WIDTH, "height": 1000}).new_page()
    b = browser.new_context(viewport={"width": WIDTH, "height": 1000}).new_page()
    watch(a, "A")
    watch(b, "B")
    alice, bob = f"alice_{SUFFIX}", f"bob_{SUFFIX}"
    register(a, alice)
    register(b, bob)

    # --- match 1: both allow previews
    queue_casual(a, b)
    expect(a.locator(".vote-prompt")).to_contain_text("never their numbers")
    shot(a, "p01-vote-prompt")
    a.get_by_role("button", name="allow previews").click()
    expect(a.locator(".vote-prompt .status")).to_contain_text("You said yes. Waiting for")
    shot(a, "p02-waiting-for-opponent")
    expect(b.locator(".vote-prompt .key-hint")).to_have_text(["N", "Y"])
    b.keyboard.press("y")  # keyboard shortcut for "allow previews"
    expect(a.get_by_text("Previews are on")).to_be_visible(timeout=5000)
    wait_playing(a)
    wait_playing(b)
    expect(a.get_by_role("button", name="preview (3 left)")).to_be_enabled()
    shot(a, "p02b-before-preview")

    texts = a.locator(".board .cell").all_inner_texts()
    givens = [int(t) if t.strip().isdigit() else 0 for t in texts]
    solution = solve(givens[:])
    empties = [i for i, g in enumerate(givens) if g == 0]

    # Bob fills one cell correctly and one wrongly.
    b.locator(".board .cell").nth(empties[0]).click()
    b.keyboard.press(str(solution[empties[0]]))
    b.locator(".board .cell").nth(empties[1]).click()
    b.keyboard.press(str(next(d for d in range(1, 10) if d != solution[empties[1]])))
    b.wait_for_selector(".board .cell.wrong", timeout=5000)

    # Alice previews Bob's board.
    board_top = a.locator(".board").bounding_box()["y"]
    a.get_by_role("button", name="preview (3 left)").click()
    grid = a.locator(".preview-grid")
    expect(grid).to_be_visible(timeout=5000)
    assert grid.locator("rect.filled").count() == 1, "one correct cell should be shaded"
    assert grid.locator("rect.wrong").count() == 1, "one wrong cell should be red"
    shown = [t for t in grid.locator("text").all_inner_texts()]
    assert len(shown) == sum(1 for g in givens if g), "only starting numbers are shown, never the opponent's"
    expect(a.locator(".preview-tag")).to_contain_text("preview ·")
    # while it shows, the card shows only the preview: no button, name row, rating or progress bar
    expect(a.locator(".opp-card .preview-btn")).to_be_hidden()
    expect(a.locator(".opp-card .grow")).to_be_hidden()
    expect(a.locator(".preview-info")).to_contain_text(f"{bob}'s board")
    expect(a.locator(".preview-pct")).to_have_text(f"{math.floor(100 / len(empties) + 0.5)}%")  # 1 cell correct
    shot(a, "p03-preview-showing")
    assert a.locator(".board").bounding_box()["y"] == board_top, "the board moved when the preview opened"
    expect(b.get_by_text(f"{alice} previewed your board (2 left)")).to_be_visible(timeout=5000)
    shot(b, "p04-bob-notified")

    # After 5 seconds the preview closes and the minimap is back.
    expect(grid).to_be_hidden(timeout=7000)
    assert a.locator(".board").bounding_box()["y"] == board_top, "the board moved when the preview closed"
    expect(a.locator(".minimap")).to_be_visible()
    expect(a.get_by_role("button", name="preview (2 left)")).to_be_enabled()

    # --- match 2: Bob says no, so nobody gets previews
    a.get_by_role("button", name="forfeit match").click()
    a.get_by_role("dialog").get_by_role("button", name="forfeit").click()
    expect(a.get_by_role("heading", name="So close!")).to_be_visible(timeout=5000)
    a.get_by_role("dialog").get_by_role("button", name="back to lobby").click()
    expect(b.get_by_role("heading", name="You won!")).to_be_visible(timeout=5000)
    b.get_by_role("dialog").get_by_role("button", name="back to lobby").click()

    queue_casual(a, b)
    a.get_by_role("button", name="allow previews").click()
    b.keyboard.press("n")  # keyboard shortcut for "no thanks"; must not also turn on notes
    expect(a.get_by_text("Previews are off: your opponent said no.")).to_be_visible(timeout=5000)
    wait_playing(b)
    expect(b.get_by_text("notes on")).to_have_count(0)
    wait_playing(a)
    expect(a.locator(".opp-card")).to_contain_text("previews off")
    assert a.get_by_role("button", name="preview").count() == 0, "no preview button when previews are off"
    shot(a, "p05-previews-off")
    browser.close()

print("\nCONSOLE/PAGE ERRORS:" if errors else "\nNo console errors.")
for e in errors:
    print("  ", e)
print("E2E PREVIEWS TEST PASSED")
