"""CS-Aarhus (CoMuNe Lab): five relations among the staff of a computer science department."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class CsAarhusConverter(MultiplexConverter):
    """cs-aarhus -> cs-aarhus.txt: 5 relation layers, 61 people"""

    dataset_id = "cs-aarhus"
    raw_rel_path = "comune-CS-Aarhus_Multiplex_Social/CS-Aarhus_Multiplex_Social/Dataset/CS-Aarhus_multiplex.edges"
    description = "cs-aarhus -> cs-aarhus.txt: 5 relation layers, 61 people"


if __name__ == "__main__":
    CsAarhusConverter().cli()
