"""Human microbiome (CoMuNe Lab): one interaction network per human body site."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class HumanMicrobiomeConverter(MultiplexConverter):
    """human-microbiome -> human-microbiome.txt: 18 body-site layers, 305 nodes"""

    dataset_id = "human-microbiome"
    raw_rel_path = "comune-HumanMicrobiome_Multiplex_Biological/Dataset/HumanMicrobiome_multiplex.edges"
    description = "human-microbiome -> human-microbiome.txt: 18 body-site layers, 305 nodes"


if __name__ == "__main__":
    HumanMicrobiomeConverter().cli()
