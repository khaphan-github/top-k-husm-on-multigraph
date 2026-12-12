"""London transport (CoMuNe Lab): Underground, Overground and DLR routes between stations."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class LondonTransportConverter(MultiplexConverter):
    """london-transport -> london-transport.txt: 3 transport layers, 369 stations"""

    dataset_id = "london-transport"
    raw_rel_path = "comune-London_Multiplex_Transport/London_Multiplex_Transport/Dataset/london_transport_multiplex.edges"
    description = "london-transport -> london-transport.txt: 3 transport layers, 369 stations"


if __name__ == "__main__":
    LondonTransportConverter().cli()
