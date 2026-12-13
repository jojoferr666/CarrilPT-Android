"""Fotografias das estações: Wikidata → Wikimedia Commons → Supabase (até 5 por estação).

Corre na GitHub Action "Fotos das estações" (semanal). Para cada estação da app (gtfs_stations)
procura o item da Wikidata mais próximo (≤ 400 m, ou ≤ 1500 m com o mesmo nome) que tenha foto
(P18) ou categoria na Commons (P373), e junta:
  1. a foto principal (P18);
  2. até 4 fotos da categoria da Commons (JPEG, horizontal, ≥ 1200 px, sem mapas/plantas);
  3. sem nenhuma: fotos geolocalizadas a < 150 m (ficam "a rever": approved = false; o João
     aprova no SQL Editor com  update station_photos set approved = true where file = '...').
Grava em station_photos (10_fotos.sql + 16_fotos.sql), com autor e licença de cada foto.

Correções à mão: tools/station_photos_overrides.csv (codigo,ficheiro), várias linhas por estação:
  ficheiro          → escolha manual (substitui as automáticas, pela ordem do CSV)
  -ficheiro         → excluir essa foto
  -                 → estação sem foto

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

UA = "CarrilPT/1.15 (https://github.com/jojoferr666/CarrilPT-Android; fotos das estações)"
SPARQL = """
SELECT ?item ?itemLabel ?img ?cat ?coord WHERE {
  ?item wdt:P31/wdt:P279* wd:Q55488; wdt:P17 wd:Q45; wdt:P625 ?coord.
  OPTIONAL { ?item wdt:P18 ?img. }
  OPTIONAL { ?item wdt:P373 ?cat. }
  FILTER(BOUND(?img) || BOUND(?cat))
  SERVICE wikibase:label { bd:serviceParam wikibase:language "pt,en". }
}"""
MAX_PHOTOS = 5
BAD_NAME = re.compile(r"map|mapa|plan|planta|diagram|esquema|logo|sign|placa|horario|timetable|ticket|bilhete", re.I)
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
        file = urllib.parse.unquote(b["img"]["value"].rsplit("/", 1)[-1]) if "img" in b else None
        it = out.setdefault(qid, {"qid": qid, "label": b["itemLabel"]["value"], "file": file, "cat": None,
                                  "lat": float(m.group(2)), "lon": float(m.group(1))})
        it["file"] = it["file"] or file
        it["cat"] = it["cat"] or (b["cat"]["value"] if "cat" in b else None)
    return list(out.values())


def good_file(title: str, width: int | None, height: int | None, mime: str | None) -> bool:
    """Foto adequada para a estação: JPEG, horizontal, boa resolução, sem mapas/plantas no nome."""
    return (mime == "image/jpeg" and bool(width) and bool(height) and width >= 1200
            and width > height and not BAD_NAME.search(title))


def _info(ii: dict) -> dict:
    meta = ii.get("extmetadata", {})
    text = lambda k: re.sub(r"<[^>]+>", "", meta.get(k, {}).get("value", "")).strip() or None  # noqa: E731
    return {
        "thumb": ii.get("thumburl") or ii["url"],
        "page": ii.get("descriptionurl"),
        "author": text("Artist"),
        "license": text("LicenseShortName"),
        "license_url": text("LicenseUrl"),
        "width": ii.get("width"), "height": ii.get("height"), "mime": ii.get("mime"),
    }


def category_files(cat: str, limit: int = 50) -> dict[str, dict]:
    """Fotos de uma categoria da Commons (só ficheiros diretamente na categoria), com a informação de cada uma."""
    q = urllib.parse.urlencode({
        "action": "query", "format": "json", "generator": "categorymembers", "gcmtitle": "Category:" + cat,
        "gcmtype": "file", "gcmlimit": str(limit), "prop": "imageinfo",
        "iiprop": "url|size|mime|extmetadata", "iiurlwidth": "800",
    })
    pages = get_json("https://commons.wikimedia.org/w/api.php?" + q).get("query", {}).get("pages", {})
    out = {}
    for p in sorted(pages.values(), key=lambda p: p.get("title", "")):
        ii = (p.get("imageinfo") or [None])[0]
        if ii:
            out[p["title"].removeprefix("File:")] = _info(ii)
    return out


def nearby_files(lat: float, lon: float, radius: int = 150) -> list[str]:
    """Ficheiros da Commons geolocalizados perto do ponto (os mais próximos primeiro)."""
    q = urllib.parse.urlencode({
        "action": "query", "format": "json", "list": "geosearch", "gscoord": f"{lat}|{lon}",
        "gsradius": str(radius), "gsnamespace": "6", "gslimit": "10",
    })
    res = get_json("https://commons.wikimedia.org/w/api.php?" + q).get("query", {}).get("geosearch", [])
    return [r["title"].removeprefix("File:") for r in res]


def apply_overrides(photos: dict[str, list[tuple[str, bool]]], rows: list[dict]) -> dict[str, list[tuple[str, bool]]]:
    """Aplica o CSV: escolhas manuais (por ordem) substituem as automáticas; "-ficheiro" exclui; "-" = sem foto."""
    manual: dict[str, list[str]] = {}
    excluded: dict[str, set[str]] = {}
    none: set[str] = set()
    for row in rows:
        code, file = (row.get("codigo") or "").strip(), (row.get("ficheiro") or "").strip()
        if not code or not file:
            continue
        if file == "-":
            none.add(code)
        elif file.startswith("-"):
            excluded.setdefault(code, set()).add(file[1:].removeprefix("File:"))
        else:
            manual.setdefault(code, []).append(file.removeprefix("File:"))
    out = {c: list(v) for c, v in photos.items()}
    for code, files in manual.items():
        out[code] = [(f, True) for f in files]
    for code, ex in excluded.items():
        if code in out:
            out[code] = [p for p in out[code] if p[0] not in ex]
    for code in none:
        out.pop(code, None)
    return {c: v[:MAX_PHOTOS] for c, v in out.items() if v}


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
            "iiprop": "url|size|mime|extmetadata", "iiurlwidth": "800",
        })
        pages = get_json("https://commons.wikimedia.org/w/api.php?" + q).get("query", {}).get("pages", {})
        for p in pages.values():
            ii = (p.get("imageinfo") or [None])[0]
            if ii:
                info[p["title"].removeprefix("File:")] = _info(ii)
    return info


def main() -> None:
    db = os.environ.get("SUPABASE_DB_URL") or sys.exit("Falta SUPABASE_DB_URL")
    with psycopg.connect(db) as conn:
        stations = conn.execute("select code, name, lat, lon from gtfs_stations").fetchall()
        items = wikidata_items()
        chosen = match(stations, items)
        print(f"{len(stations)} estações na app · {len(items)} itens com foto ou categoria na Wikidata · {len(chosen)} ligadas")

        # Código → [(ficheiro, aprovada)], pela ordem em que aparecem na app.
        photos: dict[str, list[tuple[str, bool]]] = {}
        info: dict[str, dict] = {}
        for code, it in chosen.items():
            files = [it["file"]] if it["file"] else []
            if it["cat"]:
                try:
                    cat = category_files(it["cat"])
                except Exception as e:  # uma categoria com problemas não pára as outras
                    print(f"  categoria {it['cat']}: {e}")
                    cat = {}
                info.update(cat)
                files += [f for f, i in cat.items() if f not in files and good_file(f, i["width"], i["height"], i["mime"])]
            if files:
                photos[code] = [(f, True) for f in files[:MAX_PHOTOS]]

        # Sem nenhuma foto: as geolocalizadas a < 150 m ficam a rever.
        by_code = {c: (lat, lon) for c, _, lat, lon in stations if lat is not None and lon is not None}
        pending = 0
        for code, (lat, lon) in by_code.items():
            if code in photos:
                continue
            try:
                near = nearby_files(lat, lon)
            except Exception as e:
                print(f"  perto de {code}: {e}")
                continue
            if near:
                photos[code] = [(f, False) for f in near[:3]]
                pending += 1

        rows_csv = list(csv.DictReader(OVERRIDES.open(encoding="utf-8"))) if OVERRIDES.exists() else []
        photos = apply_overrides(photos, rows_csv)

        missing = sorted({f for v in photos.values() for f, _ in v} - info.keys())
        info.update(commons_info(missing))
        # Geolocalizadas: o mesmo filtro das da categoria.
        for code, v in list(photos.items()):
            photos[code] = [(f, ok) for f, ok in v if f in info and info[f]["page"]
                            and (ok or good_file(f, info[f].get("width"), info[f].get("height"), info[f].get("mime")))]

        rows = [(c, pos, f, info[f]["thumb"], info[f]["author"], info[f]["license"], info[f]["license_url"],
                 info[f]["page"], chosen[c]["qid"] if c in chosen else None, ok)
                for c, v in photos.items() for pos, (f, ok) in enumerate(v)]
        if len(rows) < 50:
            sys.exit(f"Só {len(rows)} fotos: resposta incompleta, a tabela fica como estava.")
        # As aprovações feitas à mão mantêm-se entre execuções.
        approved = {f for (f,) in conn.execute("select file from station_photos where approved")}
        rows = [r[:-1] + (r[-1] or r[2] in approved,) for r in rows]
        with conn.transaction():
            conn.execute("delete from station_photos")
            with conn.cursor() as cur:
                cur.executemany(
                    "insert into station_photos (station_code, position, file, thumb_url, author, license, license_url, page_url, wikidata, approved)"
                    " values (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s)", rows)
        print(f"{len(rows)} fotos gravadas em {len(photos)} estações · {pending} estações com fotos a rever")


if __name__ == "__main__":
    main()
