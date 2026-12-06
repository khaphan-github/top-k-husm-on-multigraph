"""Drosophila melanogaster genetic interactions (CoMuNe Lab/BioGRID): one layer per interaction type."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class DrosophilaGeneticConverter(MultiplexConverter):
    """Drosophila genetic interactions -> drosophila-genetic.txt: 7 interaction layers, 8,215 genes"""

    dataset_id = "drosophila-genetic"
    raw_rel_path = "comune-Drosophila_Multiplex_Genetic/Drosophila_Multiplex_Genetic/Dataset/drosophila_genetic_multiplex.edges"
    description = "Drosophila genetic interactions -> drosophila-genetic.txt: 7 interaction layers, 8,215 genes"


if __name__ == "__main__":
    DrosophilaGeneticConverter().cli()
