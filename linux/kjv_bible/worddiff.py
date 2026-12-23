"""Marks where another version's wording leaves the KJV."""

import re

from gi.repository import GLib

_WORD = re.compile(r"[A-Za-z0-9’']+")


def _norm(word):
    w = re.sub(r"[^a-z0-9]", "", word.lower())
    return {"ghost": "spirit", "jehovah": "lord"}.get(w, w)


def matched_words(a, b):
    """For each word of a, whether it also appears, in order, in b (longest common subsequence)."""
    x, y = [_norm(w) for w in a], [_norm(w) for w in b]
    n, m = len(x), len(y)
    dp = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n - 1, -1, -1):
        row, below = dp[i], dp[i + 1]
        for j in range(m - 1, -1, -1):
            row[j] = below[j + 1] + 1 if x[i] == y[j] else max(below[j], row[j + 1])
    out, i, j = [False] * n, 0, 0
    while i < n and j < m:
        if x[i] == y[j]:
            out[i] = True
            i, j = i + 1, j + 1
        elif dp[i + 1][j] >= dp[i][j + 1]:
            i += 1
        else:
            j += 1
    return out


def _mark(text, other, attrs, wanted=None):
    words = list(_WORD.finditer(text))
    same = matched_words([m[0] for m in words], _WORD.findall(other))
    out, last = [], 0
    for m, ok in zip(words, same):
        out.append(GLib.markup_escape_text(text[last : m.start()]))
        word = GLib.markup_escape_text(m[0])
        key = _norm(m[0])
        flag = not ok and (wanted is None or key in wanted or (key == "sin" and "sins" in wanted))
        out.append(f"<span {attrs}>{word}</span>" if flag else word)
        last = m.end()
    return "".join(out) + GLib.markup_escape_text(text[last:])


def kjv_markup(kjv, alt, code, color):
    """The KJV text with the words the other version leaves out marked. Against modern English only the key words
    are marked, because every "thee" would differ; the ASV keeps the old English, so there every word counts."""
    if alt is None:
        return GLib.markup_escape_text(kjv)
    wanted = None if code == "ASV" or alt.missing else set(alt.dropped)
    return _mark(kjv, "" if alt.missing else alt.text, f'foreground="{color}" weight="600"', wanted)


def alt_markup(alt, kjv, code):
    if code != "ASV":
        return GLib.markup_escape_text(alt.text)
    return _mark(alt.text, kjv, 'underline="single"')
