"""EU air transportation (CoMuNe Lab): one layer per airline, airports as vertices."""

from __future__ import annotations

from multiplex_converter import MultiplexConverter


class EuAirTransportationConverter(MultiplexConverter):
    """EU air transportation -> eu-air-transportation.txt: 37 airline layers, 417 airports"""

    dataset_id = "eu-air-transportation"
    raw_rel_path = "comune-EUAir_Multiplex_Transport/EUAir_Multiplex_Transport/Dataset/EUAirTransportation_multiplex.edges"
    description = "EU air transportation -> eu-air-transportation.txt: 37 airline layers, 417 airports"


if __name__ == "__main__":
    EuAirTransportationConverter().cli()
