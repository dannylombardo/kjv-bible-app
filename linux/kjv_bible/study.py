"""The study pane: everything about the verse you clicked, beside the text."""

from __future__ import annotations

import re

from gi.repository import Adw, Gdk, Gtk, Pango

from . import morph, ui
from .bible import base_strong, chapter_of, short_strong, verse_of, vid
from .themes import HIGHLIGHTS
from .worddiff import alt_markup, kjv_markup


class VerseActions(Gtk.Box):
    """Highlight colors, copy, bookmark, note."""

    def __init__(self, win, verses):
        super().__init__(spacing=4)
        self.win, self.verses = win, verses
        self.append(self.swatches(win, verses))
        self.append(Gtk.Separator(orientation=Gtk.Orientation.VERTICAL, margin_start=4, margin_end=4))
        self.append(self._icon("edit-copy-symbolic", "Copy (Ctrl+C)", lambda: win.copy_verses(verses())))
        self.mark = self._icon("kjv-bookmark-symbolic", "Bookmark (Ctrl+D)", lambda: win.toggle_bookmark(verses()))
        self.append(self.mark)
        self.append(self._icon("kjv-note-symbolic", "Write a note", lambda: win.write_note(verses())))

    @staticmethod
    def _icon(icon, tip, fn):
        return ui.button(None, icon, fn, "flat", "circular", tooltip=tip)

    @staticmethod
    def swatches(win, verses, then=None):
        box = Gtk.Box(spacing=6, valign=Gtk.Align.CENTER)

        def pick(color):
            win.user.set_highlight(verses(), color)
            if then:
                then()

        for i, (name, _) in enumerate(HIGHLIGHTS):
            box.append(ui.button(" ", None, lambda i=i: pick(i), "swatch", f"swatch{i}", tooltip=f"Highlight {name.lower()}", valign=Gtk.Align.CENTER))
        box.append(ui.button(None, "edit-clear-symbolic", lambda: pick(None), "flat", "circular", tooltip="Remove highlight"))
        return box

    def refresh(self):
        ids = self.verses()
        on = bool(ids) and all(i in self.win.user.bookmarks for i in ids)
        self.mark.set_icon_name("kjv-bookmark-filled-symbolic" if on else "kjv-bookmark-symbolic")
        self.mark.set_tooltip_text("Remove bookmark (Ctrl+D)" if on else "Bookmark (Ctrl+D)")


def definition_markup(text):
    """Lexicon text uses <i>, <b>, <br>, <ref=...> and stray markup; keep the italics and bold, drop the rest."""
    text = re.sub(r"<br\s*/?>", "\n", text)
    parts = re.split(r"(</?[ib]>)", text)
    out, open_tags = [], []
    for p in parts:
        if re.fullmatch(r"<[ib]>", p):
            open_tags.append(p[1])
            out.append(p)
        elif re.fullmatch(r"</[ib]>", p):
            if open_tags and open_tags[-1] == p[2]:
                open_tags.pop()
                out.append(p)
        else:
            p = re.sub(r"<[^>]*>", "", p)
            out.append(ui.esc(re.sub(r"(?m)^ *(_+) *", lambda m: "\u2003" * (len(m[1]) // 2), p)))
    out += [f"</{t}>" for t in reversed(open_tags)]
    return "".join(out).strip().lstrip(":").strip()


def plain_gloss(gloss):
    """The data marks words English leaves out as <the>."""
    return re.sub(r"<([^>]*)>", r"(\1)", gloss)


def is_hebrew(strong):
    return strong.startswith("H")


class StudyPane(Adw.Bin):
    TABS = [("words", "Words"), ("refs", "References"), ("versions", "Versions"), ("more", "More")]

    def __init__(self, win, reader):
        super().__init__()
        self.win, self.bible, self.user, self.reader = win, win.bible, win.user, reader
        self.nav = Adw.NavigationView()
        self.set_child(self.nav)
        self.root = Adw.Bin()
        self.nav.add(Adw.NavigationPage(title="Study", child=self.root, tag="root"))
        self.tab = "words"
        self._shown = None

    def show(self, view):
        state = (view.book, view.chapter, tuple(view.selected), view.clicked_word)
        fresh = state != self._shown
        self._shown = state
        if fresh:
            self.nav.pop_to_tag("root")
        scroll = getattr(self, "scroller", None)
        at = 0 if fresh or not scroll else scroll.get_vadjustment().get_value()
        self.root.set_child(self._verse(view) if view.selected else self._chapter(view))
        if at:
            ui.GLib.idle_add(lambda: (self.scroller.get_vadjustment().set_value(at), False)[1])

    def _page(self, *children, top=()):
        box = ui.vbox(*children, spacing=10, margin_start=14, margin_end=14, margin_top=12, margin_bottom=30)
        self.scroller = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, child=box, vexpand=True)
        return ui.vbox(*top, self.scroller, spacing=0)

    # ------------------------------------------------------------------ Nothing selected: about the chapter

    def _chapter(self, view):
        book, chapter = view.book, view.chapter
        here = vid(book, chapter, 0)
        title = self.bible.label(here)
        marked = here in self.user.bookmarks
        rows = []
        events = [e for e in self.bible.timeline_for_chapter(book, chapter) if e.kind == "event"]
        if events:
            from .bible import year_label
            rows.append(ui.group("When it happened", None, *[
                ui.row(e.title, year_label(e.start), on_click=lambda e=e: self.win.go("timeline", e.id)) for e in events[:6]]))
        places = self.bible.places_for(book, chapter)
        if places:
            chips = ui.WrapBox(*[ui.chip(p.name, lambda p=p: self.win.go("atlas", ("place", p.id)), "kjv-pin-symbolic") for p in places[:24]])
            rows += [ui.heading("Places"), chips]
            if len(places) > 1:
                rows.append(ui.button("Show All on the Map", None, lambda: self.win.go("atlas", ("chapter", here)), halign=Gtk.Align.START))
        journeys = self.bible.journeys_for_chapter(book, chapter)
        if journeys:
            rows.append(ui.group("Journeys", None, *[
                ui.row(j.name, j.about, on_click=lambda j=j: self.win.go("atlas", ("journey", j.id))) for j in journeys[:4]]))
        notes = [n for n in self.user.notes if n.verse and n.verse // 1000 == here // 1000]
        if notes:
            rows.append(ui.group("Your notes", None, *[self._note_row(n) for n in notes]))
        return self._page(
            ui.label(title, "title-2"),
            ui.label("Click a verse to study it. Click a word to look it up. Ctrl or Shift selects several verses.", "dim-label"),
            ui.WrapBox(
                ui.button("Bookmarked" if marked else "Bookmark Chapter", "kjv-bookmark-filled-symbolic" if marked else "kjv-bookmark-symbolic",
                          lambda: self.win.toggle_bookmark([here])),
                ui.button("Compare", "kjv-compare-symbolic", lambda: self.win.go("compare", here)), spacing=8),
            *rows)

    def _note_row(self, n):
        first = ui.esc(n.body.strip().split("\n")[0][:120])
        return ui.row(n.title or self.bible.range_label(n.verse, n.end), first, lines=2, on_click=lambda: self.win.go("notes", n.id))

    # ------------------------------------------------------------------ A verse

    def _verse(self, view):
        ids = view.selected
        actions = VerseActions(self.win, lambda: view.selected)
        actions.refresh()
        actions.set_halign(Gtk.Align.CENTER)
        head = ui.vbox(ui.label(self.bible.selection_label(ids), "title-3", xalign=0.5), actions, spacing=6, margin_top=10, margin_bottom=4, margin_start=10, margin_end=10)
        switch = Gtk.Box(css_classes=["linked"], halign=Gtk.Align.CENTER, margin_top=4, margin_bottom=6)
        first = None
        for key, name in self.TABS:
            b = Gtk.ToggleButton(label=name, active=key == self.tab)
            if first:
                b.set_group(first)
            first = first or b
            b.connect("toggled", self._tab_toggled, key, view)
            switch.append(b)
        self.body = Adw.Bin()
        out = ui.vbox(head, switch, Gtk.Separator(), self.body, spacing=0)
        self._fill(view)
        return out

    def _tab_toggled(self, button, key, view):
        if button.get_active() and key != self.tab:
            self.tab = key
            self._fill(view)

    def _fill(self, view):
        v = view.clicked_word[0] if view.clicked_word else view.selected[0]
        self.body.set_child(self._page(*getattr(self, f"_tab_{self.tab}")(v, view)))

    def _tab_words(self, v, view):
        out = []
        words = self.bible.words(v)
        clicked = view.clicked_word[1] if view.clicked_word else None
        if clicked:
            out.append(self._word_card(clicked))
        hebrew = bool(words) and is_hebrew(words[0].strong)
        out.append(ui.heading("Hebrew, word by word" if hebrew else "Greek, word by word"))
        box = Gtk.ListBox(css_classes=["boxed-list"], selection_mode=Gtk.SelectionMode.NONE)
        wanted = {base_strong(s) for s in clicked.strongs} if clicked else set()
        for w in words:
            box.append(self._word_row(w, base_strong(w.strong) in wanted))
        out.append(box)
        return out

    def _word_row(self, w, mark):
        gloss = ui.label(plain_gloss(w.gloss), "heading")
        sub = ui.label(" · ".join(filter(None, (w.translit, short_strong(w.strong)))), "caption", "dim-label")
        original = ui.label(w.original, "original", wrap=False, xalign=1, valign=Gtk.Align.CENTER)
        line = ui.hbox(ui.vbox(gloss, sub, spacing=0, hexpand=True, valign=Gtk.Align.CENTER), original, spacing=10, margin_top=7, margin_bottom=7, margin_start=12, margin_end=12)
        r = Gtk.ListBoxRow(child=line, activatable=True, tooltip_text=morph.describe(w.morph, is_hebrew(w.strong)))
        if mark:
            gloss.add_css_class("accent")
        click = Gtk.GestureClick()
        click.connect("released", lambda *_: self.show_strong(w.strong, w))
        r.add_controller(click)
        key = Gtk.EventControllerKey()
        key.connect("key-pressed", lambda _c, k, *_: k in (Gdk.KEY_Return, Gdk.KEY_space) and (self.show_strong(w.strong, w) or True))
        r.add_controller(key)
        return r

    def _word_card(self, token):
        word = re.sub(r"[^\w'’-]", "", token.word)
        rows = []
        for s in dict.fromkeys(token.strongs):
            e = self.bible.lexicon(s)
            if e:
                rows.append(ui.row(f"{e.lemma}  <small>{e.translit}</small>", f"{short_strong(s)} · {e.gloss}",
                                   on_click=lambda s=s: self.show_strong(s)))
        head = self.bible.webster_word(word)
        if head:
            sense = self.bible.webster(head)[0]
            rows.append(ui.row("Webster’s 1828", sense.definition, lines=3, on_click=lambda: self.win.go("dictionary", head)))
        count = self.bible.vocab_word(word)
        if count:
            rows.append(ui.row("Concordance", f"{count[1]:,} times in {count[2]:,} verses", on_click=lambda: self.win.go("concordance", ("word", word.lower()))))
        about = "Added by the translators to complete the sense" if token.italic and not token.strongs else None
        return ui.group(f"“{word}”", about, *rows)

    def show_strong(self, strong, word=None):
        self.nav.push(self.strong_page(strong, word))

    def strong_page(self, strong, word=None):
        e = self.bible.lexicon(strong)
        bar = Adw.HeaderBar(show_end_title_buttons=False, show_start_title_buttons=False)
        body = ui.vbox(*strong_entry(self.win, strong, word), ui.button(
            "Every Verse With This Word", None, lambda: self.win.go("concordance", ("strong", base_strong(strong))), "pill", halign=Gtk.Align.CENTER, margin_top=8),
            spacing=8, margin_start=14, margin_end=14, margin_bottom=30)
        view = Adw.ToolbarView(content=Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, child=body))
        view.add_top_bar(bar)
        return Adw.NavigationPage(title=short_strong(strong) if e else strong, child=view)

    def _tab_refs(self, v, view):
        refs = self.bible.cross_refs(v)
        if not refs:
            return [ui.label("No cross references for this verse.", "dim-label")]
        box = Gtk.ListBox(css_classes=["boxed-list"], selection_mode=Gtk.SelectionMode.NONE)
        for r in refs:
            box.append(ui.row(self.bible.range_label(r.start, r.end), r.text, lines=4,
                              on_click=lambda r=r: self.win.go("reader", list(range(r.start, r.end + 1)) if r.end // 1000 == r.start // 1000 else r.start),
                              suffix=[]))
        return [box]

    def _tab_versions(self, v, view):
        kjv = self.bible.verse(v)
        out = []
        for ver in self.bible.versions:
            alt = self.bible.alt_verses(ver.id, [v])[v]
            out.append(compare_block(self.win, kjv, alt, ver))
        out.append(ui.button("Compare the Whole Chapter", None, lambda: self.win.go("compare", v), halign=Gtk.Align.START, margin_top=6))
        return out

    def _tab_more(self, v, view):
        out = []
        notes = {n.id: n for i in view.selected for n in self.user.notes_for(i)}
        out.append(ui.group("Your notes", None, *[self._note_row(n) for n in notes.values()],
                            ui.row("Write a note", icon="list-add-symbolic", on_click=lambda: self.win.write_note(view.selected))))
        places = self.bible.places_for(view.book, view.chapter, verse_of(v))
        if places:
            out.append(ui.group("Places", None, *[
                ui.row(p.name, p.description, lines=2, icon="kjv-pin-symbolic", on_click=lambda p=p: self.win.go("atlas", ("place", p.id))) for p in places]))
        out.append(ui.group("Ask", None, ui.row("Ask about this verse", "The study assistant answers offline", icon="kjv-ask-symbolic", on_click=lambda: self.win.go("ask", v))))
        return out


def strong_entry(win, strong, word=None):
    """A lexicon entry: the word, its form in this verse, what it means and how the KJV translates it."""
    bible = win.bible
    e = bible.lexicon(strong)
    out = []
    if word:
        out.append(ui.label(word.original, "original-large", xalign=0.5))
        out.append(ui.label(f"“{plain_gloss(word.gloss)}”", "title-4", xalign=0.5))
        out.append(ui.label(morph.describe(word.morph, is_hebrew(word.strong)), "dim-label", xalign=0.5, justify=Gtk.Justification.CENTER))
    if not e:
        out.append(ui.label("No lexicon entry for this number.", "dim-label"))
        return out
    if not word:
        out.append(ui.label(e.lemma, "original-large", xalign=0.5))
    g = ui.group(None, None,
                 ui.row(e.lemma if word else e.translit, f"{e.translit} · {short_strong(e.strong)}" if word else short_strong(e.strong)),
                 ui.row(e.gloss, "Meaning"))
    out.append(g)
    out.append(ui.label(definition_markup(e.definition), markup=True, selectable=True))
    renderings = bible.renderings(strong)
    if renderings:
        out.append(ui.heading("In the KJV"))
        out.append(ui.WrapBox(*[ui.chip(f"{w}  {n:,}", lambda w=w: win.go("concordance", ("word", re.sub(r"[^a-z' ]", "", w).split(" ")[-1]))) for w, n in renderings[:18]]))
    return out


def compare_block(win, kjv, alt, version):
    red = win.theme.red
    badges = [ui.label(f"Verse removed in the {version.code}", "badge", "bad", wrap=False)] if alt.missing else [
        ui.label(f"“{w}” missing", "badge", "bad", wrap=False) for w in alt.dropped]
    kids = [ui.label(version.name, "heading"), ui.WrapBox(*badges) if badges else None,
            ui.label(kjv_markup(kjv.text, alt, version.code, red), "verse-text", markup=True, selectable=True),
            ui.label(version.code, "caption-heading", "dim-label")]
    if alt.missing:
        kids.append(ui.label(f"This verse is not in the {version.name}.", "error"))
    else:
        kids.append(ui.label(alt_markup(alt, kjv.text, version.code), "verse-text", "dim-label", markup=True, selectable=True))
    return card(*kids)


def card(*kids):
    inner = ui.vbox(*kids, spacing=5, margin_top=12, margin_bottom=12, margin_start=14, margin_end=14)
    box = Gtk.Box(css_classes=["card"], orientation=Gtk.Orientation.VERTICAL)
    box.append(inner)
    return box
