"""Descarrega a rede ferroviária do Overpass (a mesma consulta da app) para railnet.json.gz.

Corre na GitHub Action "Publicar rede ferroviária": um pedido por semana, a partir do GitHub,
em vez de um pedido por telemóvel. A app descarrega depois o ficheiro publicado.
A consulta é lida de RailNetwork.kt, para a app e o ficheiro usarem sempre a mesma.
"""
import gzip
import json
import pathlib
import re
import sys
import textwrap
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
KOTLIN = ROOT / "app/src/main/java/pt/carril/app/data/rail/RailNetwork.kt"
OUT = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "railnet.json.gz")
ENDPOINTS = [
    "https://overpass-api.de/api/interpreter",
    "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
]
MIN_WAYS = 3000  # Portugal tem ~6000; menos do que isto é uma resposta cortada


def query() -> str:
    m = re.search(r'QUERY = """(.*?)"""\.trimIndent\(\)', KOTLIN.read_text(encoding="utf-8"), re.S)
    if not m:
        sys.exit("Não encontrei QUERY em RailNetwork.kt")
    return textwrap.dedent(m.group(1)).strip()


def check(data: dict) -> int:
    ways = sum(1 for e in data.get("elements", []) if e.get("type") == "way" and e.get("geometry"))
    if ways < MIN_WAYS:
        raise ValueError(f"só {ways} troços de via (mínimo {MIN_WAYS})")
    return ways


def main() -> None:
    q = query()
    for ep in ENDPOINTS:
        url = ep + "?data=" + urllib.parse.quote(q)
        req = urllib.request.Request(url, headers={"User-Agent": "CarrilPT-rede/1.0 (GitHub Action semanal)"})
        try:
            with urllib.request.urlopen(req, timeout=240) as r:
                raw = r.read()
            ways = check(json.loads(raw))
        except Exception as e:  # noqa: BLE001 — tenta o servidor seguinte
            print(f"{ep}: falhou ({e})")
            continue
        OUT.write_bytes(gzip.compress(raw, 9))
        print(f"{ep}: {ways} troços de via, {len(raw) / 1e6:.1f} MB → {OUT} ({OUT.stat().st_size / 1e6:.1f} MB)")
        return
    sys.exit("Nenhum servidor Overpass respondeu; a versão publicada anterior mantém-se.")


if __name__ == "__main__":
    main()
