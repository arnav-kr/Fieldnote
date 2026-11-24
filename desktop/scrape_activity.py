"""Collect timestamped entries exposed by your own signed-in My Activity page."""
import argparse
import json
import os
import socket
import time
from pathlib import Path

from playwright.sync_api import sync_playwright


# Prefer structured dates paired with a title in the same UI item. Google's
# relative day headings are resolved in the signed-in browser timezone.
EXTRACT = r"""() => {
  const rows = [];
  for (const stamp of document.querySelectorAll('time[datetime], [data-timestamp]')) {
    const card = stamp.closest('[role="listitem"], article, li, [data-activity-id]');
    if (!card) continue;
    const raw = stamp.getAttribute('datetime') || stamp.dataset.timestamp;
    let date;
    if (/^\d{13}$/.test(raw)) date = new Date(Number(raw));
    else if (/^\d{10}$/.test(raw)) date = new Date(Number(raw) * 1000);
    else if (/^\d{4}-\d{2}-\d{2}T/.test(raw)) date = new Date(raw);
    if (!date || isNaN(date)) continue;
    const title = card.querySelector('h2,h3,[role="heading"],a')?.innerText?.trim();
    if (title) rows.push({time:date.toISOString(), title, header:'Google My Activity'});
  }
  // Some versions render dates as headings and times as plain English text.
  let day = null;
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const value = node.textContent.trim();
    if (!value || !node.parentElement?.getClientRects().length) continue;
    if (/^(Today|Yesterday)$/i.test(value)) {
      day = new Date();
      if (/Yesterday/i.test(value)) day.setDate(day.getDate() - 1);
      continue;
    }
    if (/^(?:[A-Za-z]+, )?[A-Za-z]+ \d{1,2}, \d{4}$/.test(value)) {
      const candidate = new Date(value);
      day = isNaN(candidate) ? null : candidate;
      continue;
    }
    const time = value.match(/^(\d{1,2}):(\d{2})\s*([AP]M)(?:\s*[·•].*)?$/i);
    if (!day || !time || +time[1] > 12 || +time[2] > 59) continue;
    let parent = node.parentElement, title;
    for (let depth = 0; parent && depth < 5; depth++, parent = parent.parentElement) {
      const lines = parent.innerText.split(/\n/).map(x => x.trim()).filter(Boolean);
      if (lines.length > 12) break;
      const labels = [...parent.querySelectorAll('a,h2,h3,[role="heading"]')].map(x => x.innerText.trim());
      title = [...labels, ...lines].find(x => /^(Viewed|Visited|Used|Searched for|Watched|Opened|Played)\s/i.test(x));
      if (title) break;
    }
    if (!title) continue;
    const at = new Date(day);
    at.setHours(+time[1] % 12 + (/pm/i.test(time[3]) ? 12 : 0), +time[2], 0, 0);
    rows.push({time: at.toISOString(), title, header: 'Google My Activity'});
  }
  return rows;
}"""


def push(entry):
    payload = {"operation": "import_google", "token": os.environ["FIELDNOTE_IMPORT_TOKEN"], "entry": entry}
    with socket.create_connection(("127.0.0.1", 43827), timeout=6) as conn:
        conn.sendall((json.dumps(payload) + "\n").encode())
        result = json.loads(conn.makefile("rb").readline())
    if "error" in result:
        raise RuntimeError(result["error"])
    return result["added"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", type=Path, default=Path.home() / ".fieldnote-browser")
    parser.add_argument("--interval", type=int, default=180)
    parser.add_argument("--once", action="store_true")
    parser.add_argument("--browser", choices=["msedge", "chrome"], default="msedge")
    args = parser.parse_args()
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch_persistent_context(str(args.profile), channel=args.browser, headless=False)
        page = browser.pages[0]
        page.goto("https://myactivity.google.com/")
        input("Sign in, open your activity list, then press Enter here. ")
        while True:
            found = {}
            for _ in range(6):
                for item in page.evaluate(EXTRACT):
                    found[(item["time"], item["title"])] = item
                page.mouse.wheel(0, 1200)
                page.wait_for_timeout(500)
            added = sum(push(item) for item in found.values())
            print(f"{len(found)} timestamped entries visible, {added} added." if found else
                  "No supported timestamped entries visible. Check sign-in or use a Google JSON export.", flush=True)
            if args.once:
                break
            time.sleep(max(30, args.interval))
            page.reload()
        browser.close()


if __name__ == "__main__":
    main()
