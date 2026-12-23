"""Where the app finds its data and keeps yours."""

import os
from pathlib import Path


def _data_dir() -> Path:
    """The installed data folder, or linux/data when running from a source checkout."""
    env = os.environ.get("KJV_BIBLE_DATA")
    if env:
        return Path(env)
    here = Path(__file__).resolve()
    # <prefix>/share/kjv-bible/kjv_bible/paths.py when installed
    if (here.parent.parent / "bible.db").exists():
        return here.parent.parent
    return here.parent.parent / "data"


def _xdg(var: str, default: str) -> Path:
    value = os.environ.get(var, "")
    return Path(value) if value.startswith("/") else Path.home() / default


DATA = _data_dir()
# The assistant's engine is compiled code, so packages keep it under <prefix>/lib.
ENGINE = next((p for p in (DATA.parent.parent / "lib/kjv-bible", DATA / "vendor") if p.is_dir()), None)
USER_DATA = _xdg("XDG_DATA_HOME", ".local/share") / "kjv-bible"
CACHE = _xdg("XDG_CACHE_HOME", ".cache") / "kjv-bible"
# The earlier Linux build kept its files here; they are copied in on first start.
# (Not XDG_DATA_HOME: inside Flatpak that is a private folder, and the old app's files are in the real home.)
OLD_APP = [_xdg("XDG_DATA_HOME", ".local/share") / "KJV Bible", Path.home() / ".local/share/KJV Bible"]
IN_FLATPAK = Path("/.flatpak-info").exists()


def data_file(name: str) -> Path:
    return DATA / name
