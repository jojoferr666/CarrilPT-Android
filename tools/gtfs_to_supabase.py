#!/usr/bin/env python3
"""
Carrega o GTFS "enhanced" da CP (github.com/joaodcp/cp-gtfs-enhanced) para o Supabase.

Uso:
    SUPABASE_DB_URL="postgresql://..." python tools/gtfs_to_supabase.py [ficheiro.zip | URL]

Sem argumento, descarrega a versão mais recente publicada nas releases do projeto.
Substitui todas as tabelas gtfs_* numa única transação (a app nunca vê dados a meio).
"""
import csv
import io
import os
import sys
import urllib.request
import zipfile
from datetime import date

import psycopg

DEFAULT_URL = "https://github.com/joaodcp/cp-gtfs-enhanced/releases/latest/download/cp_gtfs_enhanced.zip"
CATEGORY_BY_PREFIX = {"21": "AP", "22": "IC", "23": "IR", "24": "R", "25": "U"}


def read_zip(src: str) -> zipfile.ZipFile:
    if src.startswith("http"):
        req = urllib.request.Request(src, headers={"User-Agent": "CarrilPT-loader"})
        with urllib.request.urlopen(req, timeout=180) as r:
            data = r.read()
        return zipfile.ZipFile(io.BytesIO(data))
    return zipfile.ZipFile(src)


def rows(z: zipfile.ZipFile, name: str):
    with z.open(name) as f:
        yield from csv.DictReader(io.TextIOWrapper(f, encoding="utf-8-sig"))


def secs(t: str):
    if not t:
        return None
    h, m, s = (int(x) for x in t.split(":"))
    return h * 3600 + m * 60 + s


def ymd(s: str) -> date:
    return date(int(s[:4]), int(s[4:6]), int(s[6:8]))


def station_of(stop_id: str):
    """'94_39008_2' -> ('94_39008', '2'); '94_39008_0' -> ('94_39008', None)."""
    p = stop_id.split("_")
    st = "_".join(p[:2])
    plat = p[2] if len(p) > 2 and p[2] not in ("", "0") else None
    return st, plat


def encode_polyline(points):
    """Google encoded polyline (precisão 5)."""
    out = []
    plat = plon = 0
    for lat, lon in points:
        ilat, ilon = int(round(lat * 1e5)), int(round(lon * 1e5))
        for v in (ilat - plat, ilon - plon):
            v = ~(v << 1) if v < 0 else (v << 1)
            while v >= 0x20:
                out.append(chr((0x20 | (v & 0x1F)) + 63))
                v >>= 5
            out.append(chr(v + 63))
        plat, plon = ilat, ilon
    return "".join(out)


def main():
    db = os.environ.get("SUPABASE_DB_URL")
    if not db:
        sys.exit("Falta a variável SUPABASE_DB_URL (connection string do Supabase).")
    src = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_URL
    print(f"A ler {src} …")
    z = read_zip(src)

    # Estações (paradas "pai"); as filhas (_1, _2…) são as linhas/plataformas.
    stations = {}
    for r in rows(z, "stops.txt"):
        sid = r["stop_id"]
        parent = r.get("parent_station") or ""
        st = parent or station_of(sid)[0]
        if st in stations and r.get("location_type") != "1":
            continue
        name = r["stop_name"].split(" - Linha")[0].strip()
        lat = float(r["stop_lat"]) if r.get("stop_lat") else None
        lon = float(r["stop_lon"]) if r.get("stop_lon") else None
        stations[st] = (st, st.replace("_", "-"), name, lat, lon)

    routes = {}
    for r in rows(z, "routes.txt"):
        prefix = r["route_id"].split("-")[0]
        cat = CATEGORY_BY_PREFIX.get(prefix, "R")
        line = r.get("route_short_name") if cat == "U" else None
        routes[r["route_id"]] = (cat, line)

    stop_times = {}
    for r in rows(z, "stop_times.txt"):
        st, plat = station_of(r["stop_id"])
        if st not in stations:
            stations[st] = (st, st.replace("_", "-"), st, None, None)
        stop_times.setdefault(r["trip_id"], []).append(
            (r["trip_id"], int(r["stop_sequence"]), st, plat, secs(r["arrival_time"]), secs(r["departure_time"]))
        )

    trips = []
    used_shapes = set()
    for r in rows(z, "trips.txt"):
        sts = sorted(stop_times.get(r["trip_id"], []), key=lambda x: x[1])
        if not sts:
            continue
        cat, line = routes.get(r["route_id"], ("R", None))
        try:
            train = int(r.get("trip_short_name") or r["trip_id"].split("_")[0])
        except ValueError:
            continue
        shape = r.get("shape_id") or None
        if shape:
            used_shapes.add(shape)
        trips.append((
            r["trip_id"], train, r["service_id"], r["route_id"], cat, line, r.get("trip_headsign") or None,
            shape, sts[0][2], sts[-1][2], sts[0][5] if sts[0][5] is not None else sts[0][4],
            sts[-1][4] if sts[-1][4] is not None else sts[-1][5], len(sts),
        ))

    calendar = []
    for r in rows(z, "calendar.txt"):
        days = 0
        for i, d in enumerate(["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]):
            if r[d] == "1":
                days |= 1 << i
        calendar.append((r["service_id"], days, ymd(r["start_date"]), ymd(r["end_date"])))

    cal_dates = [(r["service_id"], ymd(r["date"]), int(r["exception_type"])) for r in rows(z, "calendar_dates.txt")]

    shapes_pts = {}
    if "shapes.txt" in z.namelist():
        for r in rows(z, "shapes.txt"):
            if r["shape_id"] in used_shapes:
                shapes_pts.setdefault(r["shape_id"], []).append(
                    (int(r["shape_pt_sequence"]), float(r["shape_pt_lat"]), float(r["shape_pt_lon"]))
                )
    shapes = [(sid, encode_polyline([(la, lo) for _, la, lo in sorted(p)])) for sid, p in shapes_pts.items()]

    all_st = [x for v in stop_times.values() for x in v]
    print(f"{len(stations)} estações, {len(trips)} viagens, {len(all_st)} paragens, {len(shapes)} traçados")

    with psycopg.connect(db, autocommit=False) as conn:
        with conn.cursor() as cur:
            cur.execute("set local statement_timeout = '10min'")
            cur.execute("truncate gtfs_stations, gtfs_trips, gtfs_stop_times, gtfs_calendar, gtfs_calendar_dates, gtfs_shapes")
            copies = [
                ("gtfs_stations (station_id, code, name, lat, lon)", stations.values()),
                ("gtfs_trips (trip_id, train, service_id, route_id, category, line, headsign, shape_id, origin, destination, dep, arr, n_stops)", trips),
                ("gtfs_stop_times (trip_id, seq, station, platform, arr, dep)", all_st),
                ("gtfs_calendar (service_id, days, start_date, end_date)", calendar),
                ("gtfs_calendar_dates (service_id, date, exception)", cal_dates),
                ("gtfs_shapes (shape_id, polyline)", shapes),
            ]
            for target, data in copies:
                with cur.copy(f"copy {target} from stdin") as cp:
                    for row in data:
                        cp.write_row(row)
            cur.execute(
                "insert into gtfs_meta (key, value) values ('loaded_at', now()::text), ('source', %s) "
                "on conflict (key) do update set value = excluded.value",
                (src,),
            )
        conn.commit()
        with conn.cursor() as cur:
            cur.execute("analyze gtfs_trips; analyze gtfs_stop_times; analyze gtfs_calendar; analyze gtfs_calendar_dates")
        conn.commit()
    print("GTFS carregado.")


if __name__ == "__main__":
    main()
