"""Base converter for CoMuNe Lab multiplex networks (``layerID nodeID nodeID weight``)."""

from __future__ import annotations

from pathlib import Path
from typing import Iterator, Mapping

from base_converter import BaseConverter, RawEdge


class MultiplexConverter(BaseConverter):
    """``layer u v weight`` -> one line per undirected pair, layer = edge type.

    A layer of a multiplex network is a relation (friendship, advice, an airline,
    a genetic interaction, ...), so the layer *is* the edge type.  Conventions:

    * layer ids are remapped to a dense ``0..L-1`` in ascending raw order (the
      raw files are 1-based);
    * the weight column is ignored: the miner draws weights itself (``--wdist``);
    * a directed layer lists ``u->v`` and ``v->u`` separately.  Both mean "u and v
      are linked in this layer", so each (layer, undirected pair) is emitted
      **once**; otherwise reciprocal links would show up as artificial parallel
      edges of the same type (multiplicity 2).

    Consequently every pair carries at most one edge per type, which is the
    ``L_E: V x V -> 2^T`` model of MuGraM (a *set* of types per pair).
    No caps are applied: these networks are small (<= 8,215 vertices).
    """

    # ------------------------------------------------------------------ parsing
    @staticmethod
    def rows(path: Path) -> Iterator[tuple[int, int, int, int]]:
        """Yield ``(lineno, layer, u, v)``; fail loudly on malformed lines."""
        with path.open("r", encoding="utf-8", errors="replace") as fh:
            for lineno, line in enumerate(fh, 1):
                if not line.strip() or line.lstrip().startswith(("#", "%")):
                    continue
                tok = line.split()
                if len(tok) < 3:
                    raise ValueError(
                        f"{path}:{lineno}: expected 'layer u v [weight]', got {line.strip()!r}")
                yield lineno, int(tok[0]), int(tok[1]), int(tok[2])

    def scan(self, path: Path) -> tuple[set[int], dict]:
        raw_ids: set[int] = set()
        layers: set[int] = set()
        for _, layer, u, v in self.rows(path):
            layers.add(layer)
            raw_ids.add(u)
            raw_ids.add(v)
        return raw_ids, {"layer_index": {raw: i for i, raw in enumerate(sorted(layers))}}

    def type_cardinality(self, meta: Mapping) -> int:
        return len(meta["layer_index"])

    def iter_edges(self, path: Path, meta: Mapping) -> Iterator[RawEdge]:
        layer_index = meta["layer_index"]
        seen: set[tuple[int, int, int]] = set()
        for _, layer, u, v in self.rows(path):
            key = (layer, u, v) if u <= v else (layer, v, u)
            if key in seen:
                continue
            seen.add(key)
            yield u, v, layer_index[layer]
