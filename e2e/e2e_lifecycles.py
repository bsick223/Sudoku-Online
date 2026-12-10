"""Browser regressions for board focus, result dismissal and asynchronous view changes.
Usage: e2e_lifecycles.py <screenshot directory>
"""
import os
import sys
from playwright.sync_api import sync_playwright, expect

BASE = os.environ.get("BASE", "http://localhost:8080")
OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)


def solve(grid):
    def go():
        if 0 not in grid:
            return True
        best, choices = None, None
        for i, value in enumerate(grid):
            if value:
                continue
            row, col = divmod(i, 9)
            used = {grid[row * 9 + k] for k in range(9)} | {grid[k * 9 + col] for k in range(9)}
            used |= {grid[(row // 3 * 3 + r) * 9 + col // 3 * 3 + c] for r in range(3) for c in range(3)}
            candidates = set(range(1, 10)) - used
            if not candidates:
                return False
            if choices is None or len(candidates) < len(choices):
                best, choices = i, candidates
        for value in choices:
            grid[best] = value
            if go():
                return True
        grid[best] = 0
        return False
    assert go()
    return grid


with sync_playwright() as p:
    browser = p.chromium.launch(channel=os.environ.get("BROWSER_CHANNEL", "chrome"), headless=True)
    page = browser.new_page(viewport={"width": 1280, "height": 1000})
    errors = []
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.goto(BASE)
    page.get_by_role("button", name="play as guest").click()
    page.get_by_role("button", name="Practice", exact=True).click()
    page.get_by_role("button", name="start puzzle").click()
    cells = page.locator(".board .cell")
    expect(cells).to_have_count(81)
    cells.nth(0).click()
    for i in range(1, 81):
        page.keyboard.press("Tab")
        expect(cells.nth(i)).to_be_focused()
    for i in range(79, -1, -1):
        page.keyboard.press("Shift+Tab")
        expect(cells.nth(i)).to_be_focused()
    givens = cells.evaluate_all("els => els.map(el => Number(el.textContent.trim()) || 0)")
    solution = solve(givens[:])
    for i, value in enumerate(givens):
        if value == 0:
            cells.nth(i).click()
            page.keyboard.press(str(solution[i]))
    modal = page.get_by_role("dialog", name="Puzzle solved!")
    expect(modal).to_be_visible(timeout=10000)
    page.locator(".modal-backdrop").click(position={"x": 2, "y": 2})
    expect(modal).to_be_visible()
    confirmations = []

    def cancel(dialog):
        confirmations.append(dialog.message)
        dialog.dismiss()

    page.on("dialog", cancel)
    for _ in range(3):
        page.keyboard.press("Escape")
        expect(modal).to_be_visible()
        page.wait_for_timeout(50)
    assert len(confirmations) == 3, confirmations
    modal.get_by_role("button", name="back to lobby").focus()
    page.keyboard.press("Enter")
    expect(modal).to_be_visible()
    assert len(confirmations) == 4
    page.screenshot(path=os.path.join(OUT, "50-results-retained.png"))
    page.remove_listener("dialog", cancel)
    page.once("dialog", lambda dialog: dialog.accept())
    page.keyboard.press("Escape")
    expect(modal).not_to_be_visible()
    page.get_by_role("button", name="back to lobby").click()
    expect(page.get_by_role("button", name="start puzzle")).to_be_visible()
    page.goto(f"{BASE}/#/leaderboard")
    for difficulty in ["medium", "easy", "hard"]:
        page.get_by_role("button", name=difficulty, exact=True).click()
    expect(page.get_by_role("button", name="hard", exact=True)).to_have_attribute("aria-pressed", "true")
    expect(page.locator(".lb-list[aria-label='Leaderboard']")).to_have_attribute("aria-busy", "false")
    assert not errors, errors
    browser.close()
print("E2E LIFECYCLE TEST PASSED: Tab/Shift+Tab, quick Escape cancellation/acceptance, backdrop protection, keyboard action confirmation, lobby return, rapid difficulty changes.")
