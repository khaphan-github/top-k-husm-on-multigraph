"""Pierre Auger (CoMuNe Lab): coauthorship of internal reports, one layer per working task."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class PierreAugerConverter(MultiplexConverter):
    """pierre-auger -> pierre-auger.txt: 16 task layers, 514 authors"""

    dataset_id = "pierre-auger"
    raw_rel_path = "comune-PierreAuger_Multiplex_Coauthorship/PierreAuger_Multiplex_Coauthorship/Dataset/pierreauger_multiplex.edges"
    description = "pierre-auger -> pierre-auger.txt: 16 task layers, 514 authors"


if __name__ == "__main__":
    PierreAugerConverter().cli()
