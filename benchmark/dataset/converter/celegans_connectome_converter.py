"""C. elegans connectome (CoMuNe Lab): electrical, chemical monadic and chemical polyadic synapses."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class CelegansConnectomeConverter(MultiplexConverter):
    """C. elegans connectome -> celegans-connectome.txt: 3 synapse layers, 279 neurons"""

    dataset_id = "celegans-connectome"
    raw_rel_path = "comune-CElegans_Multiplex_Neuronal/CElegans_Multiplex_Neuronal/Dataset/celegans_connectome_multiplex.edges"
    description = "C. elegans connectome -> celegans-connectome.txt: 3 synapse layers, 279 neurons"


if __name__ == "__main__":
    CelegansConnectomeConverter().cli()
