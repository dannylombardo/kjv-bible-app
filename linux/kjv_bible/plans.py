"""Reading plans: a list of days, each a list of (book, chapter)."""

from __future__ import annotations

import datetime
from dataclasses import dataclass, field

TEMPLATES = [
    ("year", "Bible in a Year", "Genesis to Revelation in 365 days, about 85 verses a day."),
    ("old_new", "Old & New Testament", "A year of daily readings from both testaments side by side."),
    ("nt90", "New Testament in 90 Days", "Matthew to Revelation in three months."),
    ("gospels", "The Gospels in 30 Days", "Matthew, Mark, Luke and John in a month."),
    ("wisdom", "Psalms & Proverbs", "Psalms and Proverbs in two months."),
]


def today() -> int:
    return (datetime.date.today() - datetime.date(1970, 1, 1)).days


@dataclass
class Plan:
    id: int
    name: str
    about: str
    start: int  # days since 1970 of day 1
    days: list
    done: set = field(default_factory=set)

    @property
    def total(self):
        return len(self.days)

    @property
    def done_count(self):
        return sum(1 for d in self.done if 0 <= d < self.total)

    @property
    def finished(self):
        return self.done_count >= self.total

    @property
    def next_day(self):
        return next((i for i in range(self.total) if i not in self.done), self.total)

    @property
    def scheduled(self):
        return today() - self.start

    @property
    def behind(self):
        """Days before today still unread. Today's reading doesn't count yet."""
        return max(0, min(self.scheduled, self.total) - self.done_count)

    @property
    def done_today(self):
        return self.next_day > self.scheduled

    def date_of(self, day) -> datetime.date:
        return datetime.date(1970, 1, 1) + datetime.timedelta(days=self.start + day)


def encode(days) -> str:
    return "|".join(",".join(str(b * 1000 + c) for b, c in day) for day in days)


def decode(text: str) -> list:
    return [[(int(n) // 1000, int(n) % 1000) for n in day.split(",") if n] for day in text.split("|")] if text else []


def spread(chapters, size, days: int) -> list:
    """Splits chapters, in order, into readings of about equal length, never leaving a day empty."""
    if not chapters:
        return []
    n = max(1, min(days, len(chapters)))
    total = sum(size(c) for c in chapters)
    out = [[] for _ in range(n)]
    acc, day = 0.0, 0
    for i, c in enumerate(chapters):
        w = size(c)
        if out[day] and day < n - 1 and (acc + w / 2 > total * (day + 1) / n or len(chapters) - i <= n - day - 1):
            day += 1
        out[day].append(c)
        acc += w
    return [d for d in out if d]


def parallel(a, b) -> list:
    return [(a[i] if i < len(a) else []) + (b[i] if i < len(b) else []) for i in range(max(len(a), len(b)))]


def build(key: str, bible) -> list:
    size = lambda c: bible.sizes[c]
    of = lambda lo, hi: [c for c in bible.chapters if lo <= c[0] <= hi]
    if key == "year":
        return spread(bible.chapters, size, 365)
    if key == "old_new":
        return parallel(spread(of(1, 39), size, 365), spread(of(40, 66), size, 365))
    if key == "nt90":
        return spread(of(40, 66), size, 90)
    if key == "gospels":
        return spread(of(40, 43), size, 30)
    if key == "wisdom":
        return spread(of(19, 20), size, 60)
    raise KeyError(key)


def reading_label(day, bible) -> str:
    """"Genesis 1–3", "Genesis 50; Exodus 1–2"."""
    runs = []
    for b, c in day:
        if runs and runs[-1][0] == b and runs[-1][2] == c - 1:
            runs[-1][2] = c
        else:
            runs.append([b, c, c])
    return "; ".join(f"{bible.book(b).name} {x}" + (f"–{y}" if y > x else "") for b, x, y in runs)
