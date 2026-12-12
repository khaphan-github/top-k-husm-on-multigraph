"""Padgett Florentine families (CoMuNe Lab): marriage and business ties."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class PadgettFlorenceConverter(MultiplexConverter):
    """padgett-florence -> padgett-florence.txt: 2 tie layers, 15 connected families"""

    dataset_id = "padgett-florence"
    raw_rel_path = "comune-Padgett-Florence-Families_Multiplex_Social/Padgett-Florence-Families_Multiplex_Social/Dataset/Padgett-Florentine-Families_multiplex.edges"
    description = "padgett-florence -> padgett-florence.txt: 2 tie layers, 15 connected families"


if __name__ == "__main__":
    PadgettFlorenceConverter().cli()
