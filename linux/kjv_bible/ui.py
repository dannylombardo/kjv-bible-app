"""Small building blocks shared by the pages."""

from gi.repository import Adw, Gdk, Gio, GLib, GObject, Gtk, Pango

esc = GLib.markup_escape_text


def clear(box):
    while child := box.get_first_child():
        box.remove(child)


def label(text="", *classes, markup=False, wrap=True, xalign=0.0, selectable=False, **props):
    w = Gtk.Label(xalign=xalign, wrap=wrap, wrap_mode=Pango.WrapMode.WORD_CHAR, selectable=selectable, css_classes=list(classes), **props)
    w.set_markup(text) if markup else w.set_text(text)
    if selectable:
        w.set_focusable(False)  # don't grab focus (and select everything) when a page opens
    return w


def vbox(*children, spacing=6, **props):
    box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=spacing, **props)
    for c in children:
        if c is not None:
            box.append(c)
    return box


def hbox(*children, spacing=6, **props):
    box = Gtk.Box(spacing=spacing, **props)
    for c in children:
        if c is not None:
            box.append(c)
    return box


def button(text=None, icon=None, on_click=None, *classes, tooltip=None, **props):
    b = Gtk.Button(css_classes=list(classes), tooltip_text=tooltip, **props)
    if text and icon:
        b.set_child(Adw.ButtonContent(icon_name=icon, label=text))
    elif icon:
        b.set_icon_name(icon)
        b.update_property([Gtk.AccessibleProperty.LABEL], [tooltip or icon])
    elif text:
        b.set_label(text)
    if on_click:
        b.connect("clicked", lambda *_: on_click())
    return b


def chip(text, on_click, icon=None, tooltip=None):
    b = button(None, None, on_click, "chip", tooltip=tooltip)
    lab = Gtk.Label(label=text, ellipsize=Pango.EllipsizeMode.END, max_width_chars=34)
    b.set_child(hbox(Gtk.Image(icon_name=icon, pixel_size=14), lab, spacing=5) if icon else lab)
    return b


def heading(text, **props):
    return label(text, "heading", margin_top=14, margin_bottom=2, **props)


def scrolled(child, width=760, margin=24, **props):
    """A page of content in a centered column."""
    child.set_margin_top(margin)
    child.set_margin_bottom(margin * 2)
    child.set_margin_start(18)
    child.set_margin_end(18)
    clamp = Adw.Clamp(maximum_size=width, tightening_threshold=width - 160, child=child)
    return Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, vexpand=True, hexpand=True, child=clamp, **props)


def group(title=None, description=None, *rows, suffix=None):
    """A titled card of rows."""
    g = Adw.PreferencesGroup()
    if title:
        g.set_title(esc(title))
    if description:
        g.set_description(esc(description))
    if suffix:
        g.set_header_suffix(suffix)
    for r in rows:
        g.add(r)
    return g


def row(title, subtitle=None, icon=None, on_click=None, suffix=None, markup=False, lines=0):
    r = Adw.ActionRow(use_markup=markup, subtitle_lines=lines)  # first, so that a plain & is never read as markup
    r.set_title(title)
    r.set_subtitle(subtitle or "")
    if icon:
        r.add_prefix(Gtk.Image(icon_name=icon))
    for s in suffix if isinstance(suffix, (list, tuple)) else [suffix] if suffix else []:
        r.add_suffix(s)
    if on_click:
        r.set_activatable(True)
        r.connect("activated", lambda *_: on_click())
        if not suffix:
            r.add_suffix(Gtk.Image(icon_name="go-next-symbolic", css_classes=["dim-label"]))
    return r


class WrapLayout(Gtk.LayoutManager):
    """Lays children out like words in a paragraph (libadwaita has a wrap box only from 1.7)."""

    __gtype_name__ = "KjvWrapLayout"

    def __init__(self, spacing=6):
        super().__init__()
        self.spacing = spacing

    @staticmethod
    def _children(widget):
        c = widget.get_first_child()
        while c:
            if c.should_layout():
                yield c
            c = c.get_next_sibling()

    def _lines(self, widget, width):
        lines, x = [], 0
        for c in self._children(widget):
            least, natural = c.measure(Gtk.Orientation.HORIZONTAL, -1)[:2]
            w = max(least, min(natural, width))
            h = c.measure(Gtk.Orientation.VERTICAL, w)[1]
            if not lines or x + w > width:
                lines.append([])
                x = 0
            lines[-1].append((c, w, h))
            x += w + self.spacing
        return lines

    def do_get_request_mode(self, _widget):
        return Gtk.SizeRequestMode.HEIGHT_FOR_WIDTH

    def do_measure(self, widget, orientation, for_size):
        if orientation == Gtk.Orientation.HORIZONTAL:
            sizes = [c.measure(orientation, -1)[:2] for c in self._children(widget)]
            if not sizes:
                return 0, 0, -1, -1
            return max(s[0] for s in sizes), sum(s[1] for s in sizes) + self.spacing * (len(sizes) - 1), -1, -1
        lines = self._lines(widget, for_size if for_size > 0 else 10_000)
        h = sum(max(h for _, _, h in line) for line in lines) + self.spacing * max(0, len(lines) - 1)
        return h, h, -1, -1

    def do_allocate(self, widget, width, height, baseline):
        y = 0
        rtl = widget.get_direction() == Gtk.TextDirection.RTL
        for line in self._lines(widget, width):
            line_h = max(h for _, _, h in line)
            x = 0
            for c, w, h in line:
                r = Gdk.Rectangle()
                r.x, r.y, r.width, r.height = (width - x - w if rtl else x), y + (line_h - h) // 2, w, h
                c.size_allocate(r, -1)
                x += w + self.spacing
            y += line_h + self.spacing


class WrapBox(Gtk.Box):
    __gtype_name__ = "KjvWrapBox"

    def __init__(self, *children, spacing=6, **props):
        super().__init__(layout_manager=WrapLayout(spacing), **props)
        for c in children:
            self.append(c)


class VerseItem(GObject.Object):
    def __init__(self, vid, title, markup):
        super().__init__()
        self.vid, self.title, self.markup = vid, title, markup


class VerseList(Gtk.ScrolledWindow):
    """A fast list of verses, thousands if need be; activating one opens it in the reader."""

    def __init__(self, win, **props):
        super().__init__(hscrollbar_policy=Gtk.PolicyType.NEVER, vexpand=True, **props)
        self.win = win
        self.store = Gio.ListStore(item_type=VerseItem)
        factory = Gtk.SignalListItemFactory()
        factory.connect("setup", self._setup)
        factory.connect("bind", self._bind)
        self.view = Gtk.ListView(model=Gtk.NoSelection(model=self.store), factory=factory, single_click_activate=True, css_classes=["verses"])
        self.view.connect("activate", lambda _v, pos: win.open_verse(self.store.get_item(pos).vid))
        self.set_child(Adw.ClampScrollable(maximum_size=820, child=self.view))

    def _setup(self, _f, item):
        title = label("", "heading", "accent", wrap=False)
        text = label("", "verse-text")
        item.set_child(vbox(title, text, spacing=2))

    def _bind(self, _f, item):
        title = item.get_child().get_first_child()
        data = item.get_item()
        title.set_text(data.title)
        title.get_next_sibling().set_markup(data.markup)
        item.set_accessible_label(data.title)

    def show(self, verses, words=(), prefix=False):
        """verses: Verse or Hit objects. words (or each Hit's own words) are emphasized."""
        bible = self.win.bible
        accent = self.win.theme.accent
        items = []
        for v in verses:
            verse = getattr(v, "verse", None)
            verse, own = (verse, v.words) if hasattr(verse, "text") else (v, words)
            items.append(VerseItem(verse.id, bible.label(verse.id), emphasize(verse.text, own, accent, prefix)))
        self.store.splice(0, self.store.get_n_items(), items)
        if items:
            idle_top(self)


def idle_top(scroller):
    GLib.idle_add(lambda: (scroller.get_vadjustment().set_value(0), False)[1])


def emphasize(text, words, color, prefix=False):
    import re

    phrases = sorted({w for w in words if w}, key=len, reverse=True)
    if not phrases:
        return esc(text)
    rx = re.compile(r"\b(" + "|".join(r"\W+".join(map(re.escape, p.split())) for p in phrases) + ")" + (r"\w*" if prefix else r"\b"), re.I)
    out, last = [], 0
    for m in rx.finditer(text):
        out += [esc(text[last : m.start()]), f'<span foreground="{color}" weight="700">{esc(m[0])}</span>']
        last = m.end()
    return "".join(out) + esc(text[last:])


def status(icon, title, description=None, child=None):
    return Adw.StatusPage(icon_name=icon, title=title, description=description, child=child, vexpand=True)


def header(win, title="", subtitle="", **props):
    """A header bar with the shared Back button, and one for the sidebar when a narrow window hides it."""
    bar = Adw.HeaderBar(show_back_button=False, **props)
    menu = button(icon="sidebar-show-symbolic", tooltip="Show the sidebar", on_click=lambda: win.split.set_show_content(False))
    win.split.bind_property("collapsed", menu, "visible", GObject.BindingFlags.SYNC_CREATE)
    bar.pack_start(menu)
    bar.pack_start(button(icon="go-previous-symbolic", tooltip="Back", action_name="win.back"))
    if title:
        bar.set_title_widget(Adw.WindowTitle(title=title, subtitle=subtitle))
    return bar


def page(bar, content, *top):
    view = Adw.ToolbarView(content=content)
    view.add_top_bar(bar)
    for t in top:
        view.add_top_bar(t)
    return view


class Tools:
    """Controls that sit in the header bar, or on a row of their own under it when the window is narrow."""

    def __init__(self, bar, *controls):
        self.bar, self.controls = bar, controls
        self.row = hbox(spacing=6, margin_start=8, margin_end=8, margin_top=4, margin_bottom=6, visible=False, halign=Gtk.Align.CENTER)
        for c in controls:
            bar.pack_end(c)

    def set_narrow(self, narrow):
        if self.row.get_visible() == narrow:
            return
        self.row.set_visible(narrow)
        for c in self.controls:
            if narrow:
                self.bar.remove(c)
                self.row.append(c)
            else:
                self.row.remove(c)
                self.bar.pack_end(c)


class ListDetail(Adw.Bin):
    """The usual two-pane page: a searchable list, and what you picked beside it."""

    def __init__(self, win, title, placeholder=None, width=300):
        super().__init__()
        self.win = win
        self.list = Gtk.ListBox(css_classes=["navigation-sidebar"], selection_mode=Gtk.SelectionMode.BROWSE)
        self.list.connect("row-activated", self._activated)
        self.entry = None
        self.side_header = header(win, title)
        side_top = []
        if placeholder:
            self.entry = Gtk.SearchEntry(placeholder_text=placeholder, hexpand=True, search_delay=120)
            self.entry.connect("search-changed", lambda *_: self.refresh())
            self.entry.connect("activate", lambda *_: self.pick_first())
            side_top.append(vbox(self.entry, margin_start=8, margin_end=8, margin_bottom=6))
        self.side_extra = vbox(margin_start=8, margin_end=8)
        self.side_scroll = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, vexpand=True, child=self.list)
        side = page(self.side_header, vbox(self.side_extra, self.side_scroll, spacing=0), *side_top)
        self.detail_header = Adw.HeaderBar(show_title=False)
        self.detail = Adw.Bin()
        self.split = Adw.NavigationSplitView(
            sidebar=Adw.NavigationPage(title=title, child=side), content=Adw.NavigationPage(title=title, child=page(self.detail_header, self.detail)),
            min_sidebar_width=240, max_sidebar_width=width + 40, sidebar_width_fraction=0.3)
        self.set_child(self.split)

    def set_narrow(self, narrow):
        self.split.set_collapsed(narrow)

    def set_items(self, items, selected=None):
        """items: (key, title, subtitle) or widgets with a .key."""
        clear(self.list)
        for it in items:
            if isinstance(it, Gtk.Widget):
                r = it
            else:
                key, title, subtitle = it
                box = vbox(label(title, wrap=False, ellipsize=Pango.EllipsizeMode.END), spacing=1, margin_top=5, margin_bottom=5)
                if subtitle:
                    box.append(label(subtitle, "caption", "dim-label", wrap=False, ellipsize=Pango.EllipsizeMode.END))
                r = Gtk.ListBoxRow(child=box)
                r.key = key
            self.list.append(r)
            if selected is not None and r.key == selected:
                self.list.select_row(r)

    def select(self, key):
        i = 0
        while r := self.list.get_row_at_index(i):
            if getattr(r, "key", None) == key:
                self.list.select_row(r)
                return True
            i += 1
        self.list.unselect_all()
        return False

    def pick_first(self):
        if r := self.list.get_row_at_index(0):
            self._activated(self.list, r)

    def _activated(self, _list, r):
        if getattr(r, "key", None) is not None:
            self.list.select_row(r)
            self.activated(r.key)

    def show_detail(self, widget, title=None):
        if widget is not self.detail.get_child():
            self.detail.set_child(widget)
        if title:
            self.split.get_content().set_title(title)
        self.split.set_show_content(True)

    def focus_search(self):
        if self.entry:
            self.split.set_show_content(False)
            self.entry.grab_focus()

    def refresh(self):
        """Fills the list from the search text."""

    def activated(self, key):
        """Opens what was picked."""
