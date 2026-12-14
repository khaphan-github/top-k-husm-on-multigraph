"""Plot themes, selected by ``run.plot_theme`` in the benchmark config or ``--theme``.

Colors are tied to the bound NAME, so a figure that omits a bound does not repaint the
others. Each set keeps every pair apart for color-blind readers (protan/deutan).
"""

from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class Theme:
    colors: dict[str, str]         # bound name -> bar color
    hatches: dict[str, str]        # bound name -> hatch ("" = solid)
    fonts: tuple[str, ...]
    font_family: str               # "serif" | "sans-serif"
    base_size: int
    bar_edge: str
    bar_edge_width: float
    grid_color: str
    panel_scale: float = 1.0       # panels grow with the font size
    kind: str = "bar"              # "bar" | "line"
    background: str = "#ffffff"
    ink: str = "#111111"           # text, axes, ticks
    markers: dict[str, str] | None = None      # line themes: bound -> marker
    linestyles: dict[str, str] | None = None   # line themes: bound -> linestyle
    line_width: float = 1.4
    marker_size: float = 5.0


_SERIF = ("Times New Roman", "Times", "Nimbus Roman", "Liberation Serif", "DejaVu Serif")
_SANS = ("Inter", "Helvetica", "Arial", "Liberation Sans", "DejaVu Sans")
# shape + dash pattern identify a line without its color
_MARKERS = {"IVU": "o", "EU": "s", "CEU": "^", "TUB": "D"}
_DASHES = {"IVU": ":", "EU": "--", "CEU": "-.", "TUB": "-"}

THEMES: dict[str, Theme] = {
    # Paper: one blue ramp for the baselines (light = loosest), orange for TUB; the
    # hatches keep the bars apart in grayscale print.
    "paper": Theme(
        colors={"IVU": "#b7d3f6", "EU": "#6da7ec", "CEU": "#256abf", "TUB": "#eb6834"},
        hatches={"IVU": "", "EU": "///", "CEU": "...", "TUB": ""},
        fonts=_SERIF, font_family="serif", base_size=9,
        bar_edge="#1a1a1a", bar_edge_width=0.45, grid_color="#dcdcdc"),
    # Slides: saturated colors, large sans text, no outlines.
    "slides": Theme(
        colors={"IVU": "#2a78d6", "EU": "#eda100", "CEU": "#1baf7a", "TUB": "#c0362c"},
        hatches={}, fonts=_SANS, font_family="sans-serif", base_size=13,
        bar_edge="#ffffff", bar_edge_width=0.8, grid_color="#e6e6e6", panel_scale=1.35),
    # Ocean: navy / teal / amber / coral, for reports and posters.
    "ocean": Theme(
        colors={"IVU": "#1f4e79", "EU": "#2e9fa3", "CEU": "#f2b134", "TUB": "#d1495b"},
        hatches={}, fonts=_SANS, font_family="sans-serif", base_size=10,
        bar_edge="#ffffff", bar_edge_width=0.6, grid_color="#e4e8ee", panel_scale=1.05),
    # ---- line charts: trends over K
    "paper-line": Theme(
        colors={"IVU": "#6da7ec", "EU": "#256abf", "CEU": "#0d366b", "TUB": "#eb6834"},
        hatches={}, fonts=_SERIF, font_family="serif", base_size=9,
        bar_edge="#1a1a1a", bar_edge_width=0.45, grid_color="#dcdcdc",
        kind="line", markers=_MARKERS, linestyles=_DASHES),
    "slides-line": Theme(
        colors={"IVU": "#2a78d6", "EU": "#eda100", "CEU": "#1baf7a", "TUB": "#c0362c"},
        hatches={}, fonts=_SANS, font_family="sans-serif", base_size=13,
        bar_edge="#ffffff", bar_edge_width=0.8, grid_color="#e6e6e6", panel_scale=1.35,
        kind="line", markers=_MARKERS, linestyles={}, line_width=2.6, marker_size=8),
    # ---- grayscale, for venues that print black and white
    "mono": Theme(
        colors={"IVU": "#ffffff", "EU": "#c4c4c4", "CEU": "#7a7a7a", "TUB": "#111111"},
        hatches={"EU": "///", "CEU": "xxx"}, fonts=_SERIF, font_family="serif",
        base_size=9, bar_edge="#111111", bar_edge_width=0.6, grid_color="#dddddd"),
    "mono-line": Theme(
        colors={"IVU": "#8a8a8a", "EU": "#6a6a6a", "CEU": "#454545", "TUB": "#000000"},
        hatches={}, fonts=_SERIF, font_family="serif", base_size=9,
        bar_edge="#111111", bar_edge_width=0.6, grid_color="#dddddd",
        kind="line", markers=_MARKERS, linestyles=_DASHES),
    # ---- dark slides
    "dark-line": Theme(
        colors={"IVU": "#4c9bff", "EU": "#ffb020", "CEU": "#2fd39a", "TUB": "#ff6b6b"},
        hatches={}, fonts=_SANS, font_family="sans-serif", base_size=13,
        bar_edge="#15171c", bar_edge_width=0.8, grid_color="#343842", panel_scale=1.35,
        kind="line", background="#15171c", ink="#e8eaf0",
        markers=_MARKERS, linestyles={}, line_width=2.6, marker_size=8),
}

DEFAULT_THEME = "paper"
#: for series that are not a known bound (e.g. "IVU+ID")
FALLBACK = ("#4a3aa7", "#e87ba4", "#008300", "#6b6b6b")


def get_theme(name: str | None) -> Theme:
    key = (name or DEFAULT_THEME).lower()
    if key not in THEMES:
        raise SystemExit(f"error: unknown plot theme '{name}' (known: {', '.join(THEMES)})")
    return THEMES[key]
