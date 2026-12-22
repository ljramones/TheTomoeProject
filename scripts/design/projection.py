"""Projection of the one explicitly released, invented scale study."""

from . import book


def restricted(folder):
    meta, _ = book.authorized_now(folder)
    book.need(
        meta["mode"] == "invented", "Restricted export requires an invented study"
    )
    state = book.read(folder / "history.json")[-1]["state"]
    rev = book.design_revision(meta, state, "scale")
    book.need(
        state["approved"].get("scale") == rev == state["released"].get("scale"),
        "Release the current scale card first",
    )
    ratio = {"low": "0.38", "high": "0.52"}[state["options"]["scale"]]
    # A new allowlisted document. No author HTML, identities or embedded resources enter this projection.
    return (
        '<!doctype html><html lang="en"><meta charset="utf-8"><title>Released scale study</title>'
        "<style>body{max-width:36em;margin:4em auto;font:18px system-ui} .scale{display:flex;"
        "align-items:end;gap:1em;border-bottom:2px solid #253a33}.figure,.shoulder{width:4em;"
        "background:#526b72}.figure{height:12em}.shoulder{background:#8e8b80;height:"
        + str(float(ratio) * 12)
        + "em}</style><h1>Relative shoulder height</h1>"
        '<div class="scale" aria-hidden="true"><div class="figure"></div><div class="shoulder"></div></div>'
        "<p>" + ratio + " of standing figure height.</p>"
        "<p>Invented staging study. Local restricted review only.</p></html>"
    ).encode()
