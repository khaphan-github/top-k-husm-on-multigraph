"""arXiv network-science co-authorship (CoMuNe Lab): one layer per arXiv category."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class ArxivNetscienceConverter(MultiplexConverter):
    """arXiv netscience co-authorship -> arxiv-netscience.txt: 13 category layers"""

    dataset_id = "arxiv-netscience"
    raw_rel_path = "comune-arXiv-Netscience_Multiplex_Coauthorship/arXiv-Netscience_Multiplex_Coauthorship/Dataset/arxiv_netscience_multiplex.edges"
    description = "arXiv netscience co-authorship -> arxiv-netscience.txt: 13 category layers"


if __name__ == "__main__":
    ArxivNetscienceConverter().cli()
