"""Search, concordance, Webster's dictionary, version comparison and the case for the KJV."""

from __future__ import annotations

import json

from gi.repository import Adw, Gio, GLib, Gtk, Pango

from . import ui
from .bible import base_strong, chapter_of, book_of, short_strong, verse_of, vid
from .paths import data_file
from .study import card, compare_block, definition_markup, strong_entry
from .worddiff import alt_markup, kjv_markup

SECTIONS = [("Whole Bible", 1, 66), ("Old Testament", 1, 39), ("New Testament", 40, 66), ("Law", 1, 5), ("History", 6, 17), ("Poetry", 18, 22),
            ("Major Prophets", 23, 27), ("Minor Prophets", 28, 39), ("Gospels", 40, 43), ("Paul’s Letters", 45, 57), ("General Letters", 58, 65)]


class BookChart(Gtk.DrawingArea):
    """How many verses each book has, as 66 small bars; click one to jump to that book."""

    def __init__(self, win, on_pick):
        super().__init__(content_height=64, hexpand=True, has_tooltip=True, margin_start=18, margin_end=18)
        self.win, self.on_pick, self.counts = win, on_pick, {}
        self.set_draw_func(self._draw)
        self.connect("query-tooltip", self._tip)
        click = Gtk.GestureClick()
        click.connect("released", lambda _g, _n, x, _y: self.counts.get(self._book(x)) and self.on_pick(self._book(x)))
        self.add_controller(click)

    def set_counts(self, counts):
        self.counts = counts
        self.set_visible(len(counts) > 1)
        self.queue_draw()

    def _book(self, x):
        return max(1, min(66, int(x / max(1, self.get_width()) * 66) + 1))

    def _tip(self, _w, x, _y, _kb, tip):
        b = self._book(x)
        tip.set_text(f"{self.win.bible.book(b).name}: {self.counts.get(b, 0):,}")
        return True

    def _draw(self, _a, cr, w, h):
        top = max(self.counts.values(), default=1)
        step = w / 66
        c = self.get_color()
        accent = self.win.theme.tint(1)
        base = h - 14
        for b in range(1, 67):
            n = self.counts.get(b, 0)
            x = (b - 1) * step
            if n:
                cr.set_source_rgba(accent.red, accent.green, accent.blue, 0.95 if b >= 40 else 0.6)
                bar = max(2, n / top * (base - 2))
                cr.rectangle(x + 0.5, base - bar, max(1.5, step - 1.5), bar)
            else:
                cr.set_source_rgba(c.red, c.green, c.blue, 0.12)
                cr.rectangle(x + 0.5, base - 1, max(1.5, step - 1.5), 1)
            cr.fill()
        cr.set_source_rgba(c.red, c.green, c.blue, 0.6)
        layout = self.create_pango_layout("Old Testament")
        layout.set_font_description(Pango.FontDescription("Inter 7.5"))
        from gi.repository import PangoCairo

        for text, x in (("Old Testament", 0), ("New Testament", 39 * step)):
            layout.set_text(text)
            cr.move_to(x, base + 2)
            PangoCairo.show_layout(cr, layout)


def count_books(verses):
    out = {}
    for v in verses:
        b = book_of(v)
        out[b] = out.get(b, 0) + 1
    return out


class SearchPage(Adw.Bin):
    name = "search"

    def __init__(self, win):
        super().__init__()
        self.win, self.bible = win, win.bible
        self.entry = Gtk.SearchEntry(placeholder_text="Words, a “quoted phrase”, or a reference", hexpand=True, search_delay=180)
        self.entry.connect("search-changed", lambda *_: self.fill())
        self.entry.connect("activate", self._enter)
        self.where = Gtk.DropDown.new_from_strings([s[0] for s in SECTIONS])
        self.where.set_tooltip_text("Where to search")
        self.where.connect("notify::selected", lambda *_: self.fill())
        bar = ui.header(win)
        bar.set_title_widget(Adw.Clamp(maximum_size=560, hexpand=True, child=self.entry))
        self.tools = ui.Tools(bar, self.where)
        self.count = ui.label("", "dim-label", margin_start=20, margin_top=10, wrap=False)
        self.chart = BookChart(win, self._jump)
        self.list = ui.VerseList(win)
        results = ui.vbox(Adw.Clamp(maximum_size=820, child=ui.vbox(self.count, self.chart)), self.list, spacing=4)
        self.stack = Gtk.Stack(transition_type=Gtk.StackTransitionType.CROSSFADE)
        self.stack.add_named(ui.status("system-search-symbolic", "Search the King James Bible", "Try faith hope charity, “the blood of Jesus”, or John 3:16."), "start")
        self.stack.add_named(ui.status("system-search-symbolic", "No Verses Found", "Words must all be in the same verse. Try fewer words, or part of a word."), "none")
        self.stack.add_named(results, "results")
        self.set_child(ui.page(bar, self.stack, self.tools.row))
        self.shown = []

    def set_narrow(self, narrow):
        self.tools.set_narrow(narrow)

    def open(self, arg=None):
        if arg is not None:
            self.entry.set_text(arg)
            self.fill()
        self.entry.grab_focus()

    def _enter(self, *_):
        ref = self.bible.parse(self.entry.get_text())
        if ref:
            self.win.open_reference(ref)

    def fill(self):
        q = self.entry.get_text().strip()
        if len(q) < 2:
            self.stack.set_visible_child_name("start")
            return
        _, lo, hi = SECTIONS[self.where.get_selected()]
        found = self.bible.search(q, lo, hi, 5000)
        ref = self.bible.parse(q)
        if ref and any(c.isdigit() for c in q):
            found = self.bible.passage(ref) if ref.verse else found or self.bible.passage(ref)
        import re
        phrases = [p for p in re.findall(r'"([^"]+)"', q)]
        loose = re.findall(r"[^\W_]+(?:'[^\W_]+)*", re.sub(r'"[^"]*"', " ", q))
        self.shown = found
        self.list.show(found, phrases + loose, prefix=True)
        total = len(found)
        self.count.set_text(f"{total:,} verse{'s' if total != 1 else ''}" + (" (the first 5,000)" if total == 5000 else ""))
        self.chart.set_counts(count_books(v.id for v in found))
        self.stack.set_visible_child_name("results" if found else "none")

    def _jump(self, book):
        scroll_to_book(self.list, self.shown, book)


def scroll_to_book(verse_list, verses, book):
    i = next((i for i, v in enumerate(verses) if getattr(v, "verse", v) and book_of(v.id if hasattr(v, "text") else v.verse.id) >= book), None)
    if i is not None and Gtk.get_minor_version() >= 12:
        verse_list.view.scroll_to(i, Gtk.ListScrollFlags.FOCUS, None)


START_WORDS = ("grace faith hope charity blood mercy truth righteousness salvation redemption covenant testament holy glory spirit word prayer peace joy "
               "wisdom love repent believe forgive resurrection kingdom heaven shepherd lamb light life").split()


class ConcordancePage(ui.ListDetail):
    """Every English word of the KJV, and every Hebrew and Greek word behind it."""

    name = "concordance"

    def __init__(self, win):
        super().__init__(win, "Concordance", "A word, or a number like G26")
        self.bible = win.bible
        self.mode = "word"
        switch = Gtk.Box(css_classes=["linked"], homogeneous=True, margin_bottom=6)
        self.by_word = Gtk.ToggleButton(label="English", active=True)
        self.by_strong = Gtk.ToggleButton(label="Hebrew & Greek", group=self.by_word)
        self.by_word.connect("toggled", self._mode)
        switch.append(self.by_word)
        switch.append(self.by_strong)
        self.side_extra.append(switch)
        self.refresh()
        self.show_detail(ui.status("kjv-concordance-symbolic", "Concordance", "Look up any word of the KJV: how often it is used, where, and the Hebrew or Greek behind it."))
        self.split.set_show_content(False)

    def _mode(self, *_):
        self.mode = "word" if self.by_word.get_active() else "strong"
        self.refresh()

    def refresh(self):
        q = self.entry.get_text().strip()
        import re
        if self.mode == "word" and re.fullmatch(r"[HhGg]\d{1,4}", q):
            self.by_strong.set_active(True)
            return
        if self.mode == "word":
            words = self.bible.vocab(q) if q else filter(None, map(self.bible.vocab_word, START_WORDS))
            self.set_items([(("word", w), w, f"{n:,} times in {v:,} verses") for w, n, v in words])
        elif q:
            self.set_items([(("strong", e.strong), f"\u200e{e.lemma}   {e.translit}", f"{short_strong(e.strong)} · {e.gloss}") for e in self.bible.search_lexicon(q)])
        else:
            self.set_items([(("strong", s), f"\u200e{e.lemma}   {e.translit}", f"{short_strong(s)} · {e.gloss}") for s in
                            ("H0430", "H3068", "H7307", "H2617", "H1285", "H4899", "G2316", "G2962", "G5547", "G0026", "G5485", "G4102", "G0129", "G3056")
                            if (e := self.bible.lexicon(s))])

    def activated(self, key):
        self.win.go("concordance", key)

    def open(self, arg=None):
        if arg is None:
            return
        kind, value = arg
        (self.by_word if kind == "word" else self.by_strong).set_active(True)
        self.select(arg)
        getattr(self, f"_{kind}")(value)

    def _results(self, title, head, verses, hits):
        lst = ui.VerseList(self.win)
        lst.show(*verses)
        chart = BookChart(self.win, lambda b: scroll_to_book(lst, hits, b))
        chart.set_counts(count_books((h.id if hasattr(h, "text") else h.verse.id) for h in hits))
        head_box = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, propagate_natural_height=True, max_content_height=330,
                                      child=Adw.Clamp(maximum_size=780, child=ui.vbox(*head, spacing=8, margin_start=18, margin_end=18, margin_bottom=8)))
        self.show_detail(ui.vbox(head_box, Adw.Clamp(maximum_size=820, child=chart), lst, spacing=4), title)

    def _word(self, word):
        info = self.bible.vocab_word(word)
        verses = self.bible.word_verses(word)
        behind = [(s, n, self.bible.lexicon(s)) for s, n in self.bible.strongs_for_word(word)]
        chips = [ui.chip(f"{e.lemma}  {short_strong(s)}  ×{n:,}", lambda s=s: self.win.go("concordance", ("strong", s)), tooltip=f"{e.translit}: {e.gloss}") for s, n, e in behind[:14] if e]
        head = self.bible.webster_word(word)
        meaning = None
        if head:
            meaning = ui.row(f"Webster’s 1828: {head}", self.bible.webster(head)[0].definition, lines=2, on_click=lambda: self.win.go("dictionary", head))
        self._results(word, [ui.label(word, "display"),
                             ui.label(f"{info[1]:,} times in {info[2]:,} verses" if info else f"{len(verses):,} verses", "dim-label"),
                             ui.WrapBox(*chips) if chips else None, ui.group(None, None, meaning) if meaning else None], (verses, [word]), verses)

    def _strong(self, strong):
        hits = self.bible.strong_hits(strong)
        self._results(short_strong(strong), [*strong_entry(self.win, strong), ui.heading(f"{len(hits):,} verses")], (hits,), hits)


class DictionaryPage(ui.ListDetail):
    name = "dictionary"

    def __init__(self, win):
        super().__init__(win, "Webster’s 1828", "Look up a word")
        self.bible = win.bible
        self.refresh()
        self.show_detail(ui.status("kjv-dictionary-symbolic", "Webster’s 1828 Dictionary", "What English words meant when the KJV’s language was still in daily use."))
        self.split.set_show_content(False)

    def refresh(self):
        q = self.entry.get_text().strip()
        words = self.bible.webster_search(q) if q else [
            (w, s[0].definition) for w in ("charity", "conversation", "prevent", "quicken", "peculiar", "suffer", "let", "meat", "bowels", "carriage", "communicate",
                                           "ensue", "froward", "leasing", "lucre", "propitiation", "quick", "sottish", "wist", "concupiscence") if (s := self.bible.webster(w))]
        self.set_items([(w, w, d[:90]) for w, d in words])

    def activated(self, key):
        self.win.go("dictionary", key)

    def open(self, word=None):
        if not word:
            return
        senses = self.bible.webster(word)
        if not senses:
            return
        self.select(word)
        parts = [ui.label(word, "display")]
        last = None
        for s in senses:
            if s.pos != last:
                parts.append(ui.label(s.pos, "heading", "accent", margin_top=10))
                last = s.pos
                if s.etymology:
                    parts.append(ui.label(s.etymology, "caption", "dim-label"))
            parts.append(ui.hbox(ui.label(f"{s.sense}.", "dim-label", "numeric", valign=Gtk.Align.START, width_chars=3, xalign=1), self._definition(s.definition), spacing=10))
        info = self.bible.vocab_word(word)
        if info:
            parts.append(ui.group(None, None, ui.row("In the KJV", f"{info[1]:,} times in {info[2]:,} verses", on_click=lambda: self.win.go("concordance", ("word", word)))))
        self.show_detail(ui.scrolled(ui.vbox(*parts, spacing=8), width=680, margin=8), word)

    def _definition(self, text):
        """The definition with its Bible references as links."""
        return linked(self.win, text, "verse-text")


def linked(win, text, *classes):
    out, last = [], 0
    for start, end, ref in win.bible.references_in(text):
        out += [ui.esc(text[last:start]), f'<a href="{ref.id}">{ui.esc(text[start:end])}</a>']
        last = end
    lab = ui.label("".join(out) + ui.esc(text[last:]), *classes, markup=True, selectable=True, hexpand=True)
    lab.connect("activate-link", lambda _l, uri: win.go("reader", int(uri)) or True)
    return lab


class ComparePage(Adw.Bin):
    """The KJV and a modern version in two columns, verse against verse."""

    name = "compare"

    def __init__(self, win):
        super().__init__()
        self.win, self.bible = win, win.bible
        self.at = None
        bar = ui.header(win)
        self.title = Adw.WindowTitle(title="Compare")
        prev = ui.button(icon="kjv-left-symbolic", tooltip="Previous chapter", on_click=lambda: self.step(-1))
        nxt = ui.button(icon="kjv-right-symbolic", tooltip="Next chapter", on_click=lambda: self.step(1))
        bar.set_title_widget(ui.hbox(prev, self.title, nxt, spacing=6))
        self.version = Gtk.DropDown.new_from_strings([v.name for v in self.bible.versions])
        self.version.set_selected(max(0, min(1, win.settings.get_int("compare-version") - 1)))
        self.version.connect("notify::selected", lambda *_: (win.settings.set_int("compare-version", self.version.get_selected() + 1), self.fill()))
        self.only = Gtk.ToggleButton(label="Only Changes", tooltip_text="Show only verses that lose a key word")
        self.only.connect("toggled", lambda *_: self.fill())
        self.tools = ui.Tools(bar, self.version, self.only)
        self.narrow = False
        self.body = Adw.Bin()
        self.set_child(ui.page(bar, self.body, self.tools.row))

    def set_narrow(self, narrow):
        """Two columns need room; without it the versions stand one above the other."""
        self.tools.set_narrow(narrow)
        if narrow != self.narrow:
            self.narrow = narrow
            self.fill()

    def open(self, v=None):
        if v is None:
            if self.at:
                return
            view = self.win.reader.view
            v = vid(view.book, view.chapter, 0)
        self.at = v
        self.fill()

    def step(self, by):
        ref = self.bible.step(book_of(self.at), chapter_of(self.at), by)
        if ref:
            self.win.go("compare", vid(*ref, 0))

    def fill(self):
        if not self.at:
            return
        book, chapter = book_of(self.at), chapter_of(self.at)
        ver = self.bible.versions[self.version.get_selected()]
        alts = self.bible.alt_chapter(ver.id, book, chapter)
        red = self.win.theme.red
        self.title.set_title(self.bible.label(vid(book, chapter, 0)))
        self.title.set_subtitle(f"KJV and {ver.code}")
        grid = Gtk.Grid(column_spacing=26, row_spacing=4)
        if not self.narrow:
            grid.attach(ui.label("King James Version", "heading", hexpand=True), 1, 0, 1, 1)
            grid.attach(ui.label(ver.name, "heading", hexpand=True), 2, 0, 1, 1)
        shown, target = 0, None
        for v in self.bible.chapter(book, chapter):
            alt = alts.get(v.verse + vid(book, chapter, 0))
            changed = alt is None or alt.changed
            if self.only.get_active() and not changed:
                continue
            shown += 1
            num = ui.button(str(v.verse), None, lambda v=v: self.win.open_verse(v.id), "flat", "circular", "numeric", valign=Gtk.Align.START, tooltip="Read this verse")
            left = ui.label(kjv_markup(v.text, alt, ver.code, red), "verse-text", markup=True, selectable=True, valign=Gtk.Align.START, margin_top=6, margin_bottom=6, width_chars=24)
            if alt is None or alt.missing:
                right = ui.label(f"Not in the {ver.code}", "error", "verse-text", valign=Gtk.Align.START, margin_top=6, width_chars=24)
            else:
                right = ui.label(alt_markup(alt, v.text, ver.code), "verse-text", markup=True, selectable=True, valign=Gtk.Align.START, margin_top=6, margin_bottom=6, width_chars=24)
            if self.narrow:
                right.add_css_class("dim-label")
                grid.attach(num, 0, 2 * shown, 1, 1)
                grid.attach(left, 1, 2 * shown, 1, 1)
                grid.attach(right, 1, 2 * shown + 1, 1, 1)
            else:
                for col, w in enumerate((num, left, right)):
                    grid.attach(w, col, shown, 1, 1)
            if v.id == self.at:
                target = left
                num.remove_css_class("flat")
                num.add_css_class("suggested-action")
        note = ("Red words are in the KJV but not in the ASV. Underlined words are the ASV’s own." if ver.code == "ASV" else
                f"Red marks the KJV’s key words (God, Lord, Jesus, Christ, blood and others) and whole verses that the {ver.code} leaves out.")
        if shown:
            content = ui.vbox(ui.label(note, "dim-label", "caption"), grid, ui.label(f"{ver.name}: {ver.about}", "dim-label", "caption", margin_top=18), spacing=14)
            scroller = ui.scrolled(content, width=1040, margin=14)
            self.body.set_child(scroller)
            if target:
                def jump():
                    ok, point = target.compute_point(content, _point())
                    if ok:
                        scroller.get_vadjustment().set_value(max(0, point.y - 90))
                    return False
                GLib.timeout_add(80, jump)
        else:
            self.body.set_child(ui.status("object-select-symbolic", "No Key Words Changed", f"The {ver.code} keeps every key word and verse in this chapter."))


def _point():
    from gi.repository import Graphene

    return Graphene.Point().init(0, 0)


CHANGE_WORDS = [("", "Removed verses"), ("blood", "blood"), ("jesus", "Jesus"), ("christ", "Christ"), ("lord", "Lord"), ("god", "God"), ("son", "Son"),
                ("begotten", "begotten"), ("firstborn", "firstborn"), ("spirit", "Spirit / Ghost"), ("father", "Father"), ("hell", "hell"), ("repent", "repent"),
                ("faith", "faith"), ("saved", "saved"), ("sins", "sins"), ("cross", "cross"), ("virgin", "virgin"), ("lucifer", "Lucifer")]


class DefensePage(ui.ListDetail):
    name = "defense"
    ICONS = {"why": "kjv-shield-symbolic", "texts": "kjv-concordance-symbolic", "history": "document-open-recent-symbolic", "changes": "system-search-symbolic"}

    def __init__(self, win):
        super().__init__(win, "Defending the KJV")
        self.bible = win.bible
        self.data = json.loads(data_file("defense.json").read_text(encoding="utf-8"))
        items = [("why", "Why the King James Bible", "Preserved, received, word for word"), ("changes", "Every Change", "Find each verse that loses a word")]
        items += [(t["key"], t["title"], f"{len(t['verses'])} passages") for t in self.data["topics"]]
        items += [("texts", "Two Greek Texts", "Where the versions come from"), ("history", "History", "From Wycliffe to today")]
        self.set_items(items)
        self.version, self.word = 0, ""

    def activated(self, key):
        self.win.go("defense", key)

    def open(self, key=None):
        key = key or "why"
        if isinstance(key, tuple):  # ("changes", word)
            key, self.word = key
        self.select(key)
        fn = getattr(self, f"_{key}", None)
        fn() if fn else self._topic(next(t for t in self.data["topics"] if t["key"] == key))

    def _refs(self, ids):
        return ui.WrapBox(*[ui.chip(self.bible.label(i), lambda i=i: self.win.open_verse(i)) for i in ids])

    def _why(self):
        counts = self.bible.change_counts(1)
        stats = Gtk.Box(spacing=12, homogeneous=True)
        for word, text in (("", "whole verses removed"), ("blood", "verses drop “blood”"), ("jesus", "verses drop “Jesus”")):
            b = Gtk.Button(css_classes=["card"], child=ui.vbox(ui.label(f"{counts.get(word, 0):,}", "title-1", "error", xalign=0.5),
                                                              ui.label(text, "caption", xalign=0.5, justify=Gtk.Justification.CENTER), spacing=2, margin_top=14, margin_bottom=14, margin_start=8, margin_end=8))
            b.connect("clicked", lambda _b, w=word: self.win.go("defense", ("changes", w)))
            stats.append(b)
        parts = [ui.label("Why the King James Bible", "display"), ui.label(self.data["intro"], "verse-text"), stats,
                 ui.label("Compared with the Berean Standard Bible, which follows the same Greek text as the NIV and ESV.", "caption", "dim-label")]
        for a in self.data["arguments"]:
            parts += [ui.label(a["title"], "title-3", margin_top=16), ui.label(a["text"], "verse-text"), self._refs(a["refs"]) if a["refs"] else None]
        self.show_detail(ui.scrolled(ui.vbox(*parts, spacing=10), width=680, margin=8), "Why the King James Bible")

    def _texts(self):
        self.show_detail(ui.scrolled(ui.vbox(ui.label("Two Greek Texts", "display"), *[ui.label(p, "verse-text") for p in self.data["two_texts"].split("\n\n")], spacing=14), width=680, margin=8), "Two Greek Texts")

    def _history(self):
        grid = Gtk.Grid(column_spacing=22, row_spacing=20)
        for i, h in enumerate(self.data["history"]):
            grid.attach(ui.label(h["year"], "heading", "accent", wrap=False, xalign=1, valign=Gtk.Align.START, margin_top=1), 0, i, 1, 1)
            grid.attach(ui.vbox(ui.label(h["title"], "heading"), ui.label(h["text"], "verse-text"), spacing=3, hexpand=True), 1, i, 1, 1)
        self.show_detail(ui.scrolled(ui.vbox(ui.label("History", "display"), grid, spacing=20), width=720, margin=8), "History")

    def _pick_version(self, then):
        d = Gtk.DropDown.new_from_strings([v.name for v in self.bible.versions])
        d.set_selected(self.version)
        d.set_halign(Gtk.Align.START)

        def changed(*_):
            self.version = d.get_selected()
            then()

        d.connect("notify::selected", changed)
        return d

    def _topic(self, t):
        ver = self.bible.versions[self.version]
        parts = [ui.label(t["title"], "display"), ui.label(t["intro"], "verse-text"), self._pick_version(lambda: self._topic(t))]
        for d in t["verses"]:
            verses = self.bible.range(d["id"], d["end"] or d["id"])
            alts = self.bible.alt_verses(ver.id, [v.id for v in verses])
            title = self.bible.range_label(d["id"], d["end"])
            first = compare_block(self.win, verses[0], alts[verses[0].id], ver)
            kids = [ui.label(title, "heading", "accent", margin_top=20), ui.label(d["title"], "title-3"), ui.label(d["note"], "verse-text"), first]
            if len(verses) > 1:
                more = Gtk.Expander(label=f"The rest of the passage ({len(verses) - 1} verses)")
                more.connect("notify::expanded", lambda e, _p, vs=verses[1:], a=alts: e.get_child() is None and e.set_child(
                    ui.vbox(*[ui.vbox(ui.label(self.bible.label(v.id), "caption-heading", "dim-label"), compare_block(self.win, v, a[v.id], ver)) for v in vs], spacing=10, margin_top=8)))
                kids.append(more)
            kids.append(ui.hbox(ui.button("Read", None, lambda i=d["id"]: self.win.open_verse(i), "flat"), ui.button("Compare Chapter", None, lambda i=d["id"]: self.win.go("compare", i), "flat")))
            parts.append(ui.vbox(*kids, spacing=6))
        self.show_detail(ui.scrolled(ui.vbox(*parts, spacing=10), width=720, margin=8), t["title"])

    def _changes(self):
        ver = self.bible.versions[self.version]
        counts = self.bible.change_counts(ver.id)
        chips = ui.WrapBox()
        for key, name in CHANGE_WORDS:
            if counts.get(key):
                b = ui.chip(f"{name}  {counts[key]:,}", lambda k=key: self.win.go("defense", ("changes", k)))
                if key == self.word:
                    b.add_css_class("suggested-action")
                chips.append(b)
        ids = self.bible.changes(ver.id, self.word)
        alts = self.bible.alt_verses(ver.id, ids)
        lst = ui.VerseList(self.win)
        red, items = self.win.theme.red, []
        for v in self.bible.verses(ids):
            alt = alts[v.id]
            text = kjv_markup(v.text, alt, "" if alt.missing else ver.code, red) if not alt.missing else ui.esc(v.text)
            other = f'<span foreground="{red}">Not in the {ver.code}</span>' if alt.missing else ui.esc(alt.text)
            items.append(ui.VerseItem(v.id, self.bible.label(v.id), f'{text}\n<span size="small" alpha="70%"><b>{ver.code}</b>  {other}</span>'))
        lst.store.splice(0, 0, items)
        head = Adw.Clamp(maximum_size=820, child=ui.vbox(ui.label("Every Change", "display"), ui.label("Verses where a modern version leaves out a word the KJV has.", "dim-label"),
                                                        self._pick_version(self._changes), chips, spacing=10, margin_start=18, margin_end=18, margin_bottom=10))
        self.show_detail(ui.vbox(head, lst, spacing=0), "Every Change")
