"""Fotografias das estações: Wikidata (propriedade "imagem") → Wikimedia Commons → Supabase.

Corre na GitHub Action "Fotos das estações" (semanal). Para cada estação da app (gtfs_stations)
procura o item da Wikidata mais próximo (≤ 400 m, ou ≤ 1500 m com o mesmo nome) que tenha foto,
lê autor e licença na Commons e grava em station_photos (10_fotos.sql).

Correções à mão: tools/station_photos_overrides.csv (código,ficheiro). Ficheiro "-" = sem foto.

    SUPABASE_DB_URL="postgresql://..." python tools/station_photos.py
"""
import csv
import json
import math
import os
import pathlib
import re
import sys
import unicodedata
import urllib.parse
import urllib.request

import psycopg

UA = "CarrilPT/1.14 (https://github.com/jojoferr666/CarrilPT-Android; fotos das estações)"
SPARQL = """
SELECT ?item ?itemLabel ?img ?coord WHERE {
  ?item wdt:P31/wdt:P279* wd:Q55488; wdt:P17 wd:Q45; wdt:P18 ?img; wdt:P625 ?coord.
  SERVICE wikibase:label { bd:serviceParam wikibase:language "pt,en". }
}"""
OVERRIDES = pathlib.Path(__file__).with_name("station_photos_overrides.csv")


def get_json(url: str, data: bytes | None = None) -> dict:
    req = urllib.request.Request(url, data=data, headers={"User-Agent": UA, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.loads(r.read())


def norm(s: str) -> str:
    s = unicodedata.normalize("NFD", s.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    s = re.sub(r"\b(estacao|apeadeiro|ferroviaria|ferroviario|de|do|da|dos|das)\b", " ", s)
    return " ".join(re.sub(r"[^a-z0-9]+", " ", s).split())


def dist(a, b, c, d) -> float:
    r = math.pi / 180
    x = (d - b) * r * math.cos((a + c) / 2 * r)
    return 6371000 * math.hypot(x, (c - a) * r)


def wikidata_items() -> list[dict]:
    url = "https://query.wikidata.org/sparql?format=json&query=" + urllib.parse.quote(SPARQL)
    out = {}
    for b in get_json(url)["results"]["bindings"]:
        m = re.match(r"Point\(([-\d.]+) ([-\d.]+)\)", b["coord"]["value"])
        if not m:
            continue
        qid = b["item"]["value"].rsplit("/", 1)[-1]
        file = urllib.parse.unquote(b["img"]["value"].rsplit("/", 1)[-1])
        out.setdefault(qid, {"qid": qid, "label": b["itemLabel"]["value"], "file": file,
                             "lat": float(m.group(2)), "lon": float(m.group(1))})
    return list(out.values())


def match(stations: list[tuple], items: list[dict]) -> dict[str, dict]:
    """Código da estação → item da Wikidata (o mais próximo; com o mesmo nome aceita até 1500 m)."""
    found = {}
    for code, name, lat, lon in stations:
        if lat is None or lon is None:
            continue
        n = norm(name)
        best = None
        for it in items:
            d = dist(lat, lon, it["lat"], it["lon"])
            if d > 1500:
                continue
            same = n and (n in norm(it["label"]) or norm(it["label"]) in n)
            if d <= 400 or same:
                score = d - (1000 if same else 0)
                if best is None or score < best[0]:
                    best = (score, it)
        if best:
            found[code] = best[1]
    return found


def commons_info(files: list[str]) -> dict[str, dict]:
    """Miniatura, autor e licença de cada ficheiro (50 por pedido)."""
    info = {}
    for i in range(0, len(files), 50):
        titles = "|".join("File:" + f for f in files[i:i + 50])
        q = urllib.parse.urlencode({
            "action": "query", "format": "json", "prop": "imageinfo", "titles": titles,
            "iiprop": "url|extmetadata", "iiurlwidth": "800",
        })
        pages = get_json("https://commons.wikimedia.org/w/api.php?" + q).get("query", {}).get("pages", {})
        for p in pages.values():
            ii = (p.get("imageinfo") or [None])[0]
            if not ii:
                continue
            meta = ii.get("extmetadata", {})
            text = lambda k: re.sub(r"<[^>]+>", "", meta.get(k, {}).get("value", "")).strip() or None  # noqa: E731
            info[p["title"].removeprefix("File:")] = {
                "thumb": ii.get("thumburl") or ii["url"],
                "page": ii.get("descriptionurl"),
                "author": text("Artist"),
                "license": text("LicenseShortName"),
                "license_url": text("LicenseUrl"),
            }
    return info


def main() -> None:
    db = os.environ.get("SUPABASE_DB_URL") or sys.exit("Falta SUPABASE_DB_URL")
    with psycopg.connect(db) as conn:
        stations = conn.execute("select code, name, lat, lon from gtfs_stations").fetchall()
        items = wikidata_items()
        chosen = match(stations, items)
        print(f"{len(stations)} estações na app · {len(items)} itens com foto na Wikidata · {len(chosen)} ligadas")

        files = {c: it["file"] for c, it in chosen.items()}
        qids = {c: it["qid"] for c, it in chosen.items()}
        if OVERRIDES.exists():
            for row in csv.DictReader(OVERRIDES.open(encoding="utf-8")):
                code, file = row["codigo"].strip(), row["ficheiro"].strip()
                if file == "-":
                    files.pop(code, None)
                elif code and file:
                    files[code] = file.removeprefix("File:")
        info = commons_info(sorted(set(files.values())))

        rows = [(c, f, info[f]["thumb"], info[f]["author"], info[f]["license"], info[f]["license_url"],
                 info[f]["page"], qids.get(c)) for c, f in files.items() if f in info and info[f]["page"]]
        if len(rows) < 50:
            sys.exit(f"Só {len(rows)} fotos: resposta incompleta, a tabela fica como estava.")
        with conn.transaction():
            conn.execute("delete from station_photos")
            with conn.cursor() as cur:
                cur.executemany(
                    "insert into station_photos (station_code, file, thumb_url, author, license, license_url, page_url, wikidata)"
                    " values (%s, %s, %s, %s, %s, %s, %s, %s)", rows)
        print(f"{len(rows)} fotos gravadas")


if __name__ == "__main__":
    main()
