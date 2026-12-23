"""The Ask page."""

from __future__ import annotations

import re

from gi.repository import Adw, GLib, Gtk

from . import ui
from .assistant import MODELS
from .bible import base_strong, short_strong
from .studies import linked

IDEAS = ["What does it mean to be born again?", "What does “charity” mean in 1 Corinthians 13?", "Why does Colossians 1:14 differ in modern versions?",
         "Where was Jesus baptized?", "What does the Bible say about the resurrection of the dead?"]


def model_rows(win, refresh):
    """The models as rows with their Download, Use and Delete buttons; shared with Preferences."""
    store = win.assistant.store
    rows = []
    for m in MODELS:
        d, ready = store.downloads.get(m.key), store.file(m)
        suffix = []
        note = f"{m.summary} Download: {m.size}."
        if d and d.finished:
            store.downloads.pop(m.key)
            win.settings.set_string("assistant-model", m.key)
            d = None
        if d and not d.error:
            note = f"Downloading: {d.done / 2**30:.2f} of {d.total / 2**30:.2f} GB"
            suffix = [Gtk.ProgressBar(fraction=min(1, d.done / max(1, d.total)), valign=Gtk.Align.CENTER, width_request=110),
                      ui.button("Cancel", None, lambda m=m: (store.cancel(m), refresh()), valign=Gtk.Align.CENTER)]
        elif ready:
            if store.active == m:
                suffix = [ui.label("In use", "accent", wrap=False)]
            else:
                suffix = [ui.button("Use", None, lambda m=m: (win.settings.set_string("assistant-model", m.key), win.assistant.stop(), refresh()), valign=Gtk.Align.CENTER)]
            if ready.parent == store.folder():
                suffix.append(ui.button(None, "user-trash-symbolic", lambda m=m: (win.assistant.stop(), store.delete(m), refresh()), "flat", valign=Gtk.Align.CENTER, tooltip="Delete this model"))
        else:
            if d and d.error:
                note = f"The download stopped: {d.error}. It will continue where it left off."
            suffix = [ui.button("Resume" if d else "Download", None, lambda m=m: (store.start(m, refresh), refresh()), *([] if d else ["suggested-action"] if m is MODELS[0] else []), valign=Gtk.Align.CENTER)]
        rows.append(ui.row(m.name, note, suffix=suffix))
    return rows


class AskPage(Adw.Bin):
    name = "ask"

    def __init__(self, win):
        super().__init__()
        self.win, self.bible, self.assistant = win, win.bible, win.assistant
        self.focus = 0
        self.history, self.busy = [], None
        bar = ui.header(win)
        self.title = Adw.WindowTitle(title="Ask")
        bar.set_title_widget(self.title)
        bar.pack_end(ui.button(icon="kjv-new-chat-symbolic", tooltip="New conversation", on_click=self.reset))
        self.stack = Gtk.Stack()
        self.setup = Adw.Bin()
        self.stack.add_named(self.setup, "setup")

        self.talk = ui.vbox(spacing=16)
        self.scroller = ui.scrolled(self.talk, width=720)
        self.entry = Gtk.Entry(placeholder_text="Ask about a verse, a word or a place", hexpand=True)
        self.entry.connect("activate", lambda *_: self.send())
        self.go = ui.button(None, "kjv-send-symbolic", self._go, "suggested-action", "circular", tooltip="Ask")
        self.about = ui.hbox(margin_start=2, visible=False)
        foot = Adw.Clamp(maximum_size=720, child=ui.vbox(self.about, ui.hbox(self.entry, self.go, spacing=8),
                         ui.label("Answers come from a small AI model and can be wrong. Check them against the verses it shows.", "caption", "dim-label", xalign=0.5),
                         spacing=6, margin_top=8, margin_bottom=10, margin_start=18, margin_end=18))
        self.stack.add_named(ui.vbox(self.scroller, foot, spacing=0), "chat")
        self.set_child(ui.page(bar, self.stack))
        self.reset()

    def open(self, arg=None):
        """arg: a verse id to ask about, or a question."""
        if isinstance(arg, int):
            self.focus = arg
        elif arg:
            self.entry.set_text(arg)
        self.refresh()
        if self.stack.get_visible_child_name() == "chat":
            self.entry.grab_focus()
            if isinstance(arg, str) and arg:
                self.send()

    def refresh(self):
        model = self.assistant.store.active
        self.title.set_subtitle(f"Offline study assistant · {model.name}" if model else "")
        if model:
            self.stack.set_visible_child_name("chat")
        else:
            self.setup.set_child(ui.scrolled(ui.vbox(
                Gtk.Image(icon_name="kjv-ask-symbolic", pixel_size=72, css_classes=["dim-label"]),
                ui.label("A Study Assistant on Your Computer", "title-1", xalign=0.5, justify=Gtk.Justification.CENTER),
                ui.label("Ask about any verse, word or place. It looks up the KJV verses, places, Strong’s entries and Webster’s definitions first, then answers from them. "
                         "After one download it works offline, and nothing you ask leaves this computer.", xalign=0.5, justify=Gtk.Justification.CENTER),
                ui.group("Choose a model", None, *model_rows(self.win, self.refresh)),
                ui.label("Qwen models by Alibaba, Apache 2.0 license, downloaded from Hugging Face.", "caption", "dim-label", xalign=0.5), spacing=16), width=600))
            self.stack.set_visible_child_name("setup")
        ui.clear(self.about)
        self.about.set_visible(bool(self.focus))
        if self.focus:
            self.about.append(ui.label("About", "dim-label", wrap=False))
            self.about.append(ui.chip(self.bible.label(self.focus), lambda: self.win.open_verse(self.focus)))
            self.about.append(ui.button(None, "window-close-symbolic", self._unfocus, "flat", "circular", tooltip="Ask about anything"))

    def _unfocus(self):
        self.focus = 0
        self.refresh()

    def reset(self):
        self.assistant.stop()
        self._busy(None)
        self.history = []
        ui.clear(self.talk)
        self.talk.append(ui.label("Ask", "display", margin_top=20))
        ideas = ui.group(None, None, *[ui.row(q, on_click=lambda q=q: (self.entry.set_text(q), self.send())) for q in IDEAS])
        self.talk.append(ideas)

    def _busy(self, turn):
        self.busy = turn
        self.go.set_icon_name("media-playback-stop-symbolic" if turn else "kjv-send-symbolic")
        self.go.set_tooltip_text("Stop" if turn else "Ask")

    def _go(self):
        if self.busy:
            self.assistant.stop()
            self.busy({"done": True})
        else:
            self.send()

    def send(self):
        question = self.entry.get_text().strip()
        if not question or self.busy or not self.assistant.store.active:
            return
        self.entry.set_text("")
        if not self.history:
            ui.clear(self.talk)
        g = self.assistant.ground(question, self.focus)
        self.talk.append(ui.label(question, "question", halign=Gtk.Align.END, selectable=True, max_width_chars=60))
        answer = Adw.Bin()
        spinner = Gtk.Spinner(spinning=True)
        state = ui.label("Looking up verses…", "dim-label")
        waiting = ui.hbox(spinner, state, spacing=10)
        sources = ui.WrapBox(*[ui.chip(self.bible.label(v.id), lambda v=v: self.win.open_verse(v.id), tooltip=v.text[:200]) for v in g.verses],
                             *[ui.chip(p.name, lambda p=p: self.win.go("atlas", ("place", p.id)), "kjv-pin-symbolic") for p in g.places],
                             *[ui.chip(w, lambda w=w: self.win.go("dictionary", w), "kjv-dictionary-symbolic") for w in g.words],
                             *[ui.chip(short_strong(s), lambda s=s: self.win.go("concordance", ("strong", base_strong(s))), "kjv-concordance-symbolic") for s in g.strongs])
        self.talk.append(ui.vbox(waiting, answer, ui.label("Looked up", "caption-heading", "dim-label"), sources, spacing=8))
        text = {"now": ""}

        def event(e):
            if "status" in e:
                state.set_text(e["status"])
            if e.get("text"):
                waiting.set_visible(False)
                text["now"] = e["text"]
                plain = re.sub(r"\*\*?(?=\S)|(?<=\S)\*\*?|^#+\s*", "", e["text"], flags=re.M)
                answer.set_child(linked(self.win, plain, "verse-text"))
                self._follow()
            if "error" in e:
                waiting.set_visible(False)
                answer.set_child(ui.label(e["error"], "error"))
            if "done" in e or "error" in e:
                waiting.set_visible(False)
                self._busy(None)
                if text["now"]:
                    self.history.append((question, text["now"]))

        self._busy(event)
        self._follow(True)
        self.assistant.ask(question, g, self.focus, self.history, event)

    def _follow(self, force=False):
        """Keeps the newest line in view, unless you scrolled up to read."""
        adj = self.scroller.get_vadjustment()
        if force or adj.get_upper() - adj.get_page_size() - adj.get_value() < 160:
            GLib.timeout_add(40, lambda: (adj.set_value(adj.get_upper()), False)[1])
