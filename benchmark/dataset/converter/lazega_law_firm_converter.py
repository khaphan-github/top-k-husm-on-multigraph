"""Lazega law firm (CoMuNe Lab): 3 layers (co-work, friendship, advice) among 71 lawyers."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class LazegaLawFirmConverter(MultiplexConverter):
    """Lazega law firm -> lazega-law-firm.txt: 3 layers (co-work, friendship, advice), 71 vertices"""

    dataset_id = "lazega-law-firm"
    raw_rel_path = "comune-Lazega-Law-Firm_Multiplex_Social/Lazega-Law-Firm_Multiplex_Social/Dataset/Lazega-Law-Firm_multiplex.edges"
    description = "Lazega law firm -> lazega-law-firm.txt: 3 layers (co-work, friendship, advice), 71 vertices"


if __name__ == "__main__":
    LazegaLawFirmConverter().cli()
