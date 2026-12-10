#!/usr/bin/env python3
"""
Carrega os horários GTFS para o Supabase:
  • CP: GTFS "enhanced" (github.com/joaodcp/cp-gtfs-enhanced, atualizado diariamente);
  • Fertagus: GTFS oficial (fertagus.pt). Os números dos comboios (ex.: 14000) vêm dos horários
    públicos do projeto LiveTagus no GitHub (MIT), porque o GTFS da Fertagus não os traz.

Uso:
    SUPABASE_DB_URL="postgresql://..." python tools/gtfs_to_supabase.py [cp.zip|URL] [fertagus.zip|URL]

Substitui todas as tabelas gtfs_* numa única transação (a app nunca vê dados a meio).
Se o GTFS da Fertagus falhar, carrega só a CP.
"""
import csv
import io
import json
import math
import os
import sys
import unicodedata
import urllib.request
import zipfile
from datetime import date

import psycopg

CP_URL = "https://github.com/joaodcp/cp-gtfs-enhanced/releases/latest/download/cp_gtfs_enhanced.zip"
FT_URL = "https://www.fertagus.pt/GTFSTMLzip/Fertagus_GTFS.zip"
LT_JSON = [
    # Ficheiros públicos do projeto LiveTagus (MIT), lidos do GitHub e não do servidor deles.
    ("lisboa", os.environ.get("LT_LISBOA", "https://raw.githubusercontent.com/simonsays16/livetagus/main/WebApp/json/fertagus_sentido_lisboa.json")),
    ("margem", os.environ.get("LT_MARGEM", "https://raw.githubusercontent.com/simonsays16/livetagus/main/WebApp/json/fertagus_sentido_margem.json")),
]
CATEGORY_BY_PREFIX = {"21": "AP", "22": "IC", "23": "IR", "24": "R", "25": "U"}

# Código IP (EstacaoID) das estações da Fertagus, usado quando não há estação CP a menos de 250 m.
FT_IP_ID = {
    "setubal": 9468122, "palmela": 9468098, "venda_do_alcaide": 9468049, "pinhal_novo": 9468007,
    "penalva": 9417095, "coina": 9417236, "fogueteiro": 9417186, "foros_de_amora": 9417152,
    "corroios": 9417137, "pragal": 9417087, "campolide": 9467033, "sete_rios": 9466076,
    "entrecampos": 9466050, "roma_areeiro": 9466035,
}


def fetch(src: str) -> bytes:
    if src.startswith("http"):
        req = urllib.request.Request(src, headers={"User-Agent": "Mozilla/5.0 (CarrilPT-loader)"})
        with urllib.request.urlopen(req, timeout=180) as r:
            return r.read()
    with open(src, "rb") as f:
        return f.read()


def rows(z: zipfile.ZipFile, name: str):
    if name not in z.namelist():
        return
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


def key(name: str) -> str:
    n = unicodedata.normalize("NFD", name.lower())
    n = "".join(c for c in n if unicodedata.category(c) != "Mn")
    return "_".join(n.replace("-", " ").split())


def dist(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * 6371000 * math.asin(math.sqrt(h))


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


class Data:
    def __init__(self):
        self.stations = {}      # station_id -> (station_id, code, name, lat, lon)
        self.trips = []
        self.stop_times = []
        self.calendar = []
        self.cal_dates = []
        self.shapes = []


def load_shapes(z, used, prefix=""):
    pts = {}
    for r in rows(z, "shapes.txt"):
        if r["shape_id"] in used:
            pts.setdefault(r["shape_id"], []).append(
                (int(r["shape_pt_sequence"]), float(r["shape_pt_lat"]), float(r["shape_pt_lon"]))
            )
    return [(prefix + sid, encode_polyline([(la, lo) for _, la, lo in sorted(p)])) for sid, p in pts.items()]


def load_calendar(z, d: Data, prefix=""):
    for r in rows(z, "calendar.txt"):
        days = 0
        for i, n in enumerate(["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]):
            if r[n] == "1":
                days |= 1 << i
        d.calendar.append((prefix + r["service_id"], days, ymd(r["start_date"]), ymd(r["end_date"])))
    for r in rows(z, "calendar_dates.txt"):
        d.cal_dates.append((prefix + r["service_id"], ymd(r["date"]), int(r["exception_type"])))


def load_cp(z, d: Data):
    for r in rows(z, "stops.txt"):
        sid = r["stop_id"]
        parent = r.get("parent_station") or ""
        st = parent or station_of(sid)[0]
        if st in d.stations and r.get("location_type") != "1":
            continue
        name = r["stop_name"].split(" - Linha")[0].strip()
        lat = float(r["stop_lat"]) if r.get("stop_lat") else None
        lon = float(r["stop_lon"]) if r.get("stop_lon") else None
        d.stations[st] = (st, st.replace("_", "-"), name, lat, lon)

    routes = {}
    for r in rows(z, "routes.txt"):
        cat = CATEGORY_BY_PREFIX.get(r["route_id"].split("-")[0], "R")
        routes[r["route_id"]] = (cat, r.get("route_short_name") if cat == "U" else None)

    st_by_trip = {}
    for r in rows(z, "stop_times.txt"):
        st, plat = station_of(r["stop_id"])
        if st not in d.stations:
            d.stations[st] = (st, st.replace("_", "-"), st, None, None)
        st_by_trip.setdefault(r["trip_id"], []).append(
            (r["trip_id"], int(r["stop_sequence"]), st, plat, secs(r["arrival_time"]), secs(r["departure_time"]))
        )

    used = set()
    for r in rows(z, "trips.txt"):
        sts = sorted(st_by_trip.get(r["trip_id"], []), key=lambda x: x[1])
        if not sts:
            continue
        try:
            train = int(r.get("trip_short_name") or r["trip_id"].split("_")[0])
        except ValueError:
            continue
        cat, line = routes.get(r["route_id"], ("R", None))
        shape = r.get("shape_id") or None
        if shape:
            used.add(shape)
        d.trips.append((r["trip_id"], train, r["service_id"], r["route_id"], cat, line, r.get("trip_headsign") or None,
                        shape, sts[0][2], sts[-1][2], first_time(sts), last_time(sts), len(sts), "CP"))
        d.stop_times.extend(sts)
    load_calendar(z, d)
    d.shapes.extend(load_shapes(z, used))


def first_time(sts):
    return sts[0][5] if sts[0][5] is not None else sts[0][4]


def last_time(sts):
    return sts[-1][4] if sts[-1][4] is not None else sts[-1][5]


def livetagus_trips():
    """[(direction, id, horario, [(station_key, 'HH:MM'), ...])] dos horários públicos do LiveTagus."""
    out = []
    for direction, url in LT_JSON:
        data = json.loads(fetch(url).decode("utf-8"))
        for t in data.get("trips", []):
            stops = [(k, v) for k, v in t.items() if k in FT_IP_ID and v]
            # Ordena pela hora (a ordem das chaves no JSON é sempre Setúbal → Roma-Areeiro).
            stops.sort(key=lambda kv: (int(kv[1][:2]) + (24 if int(kv[1][:2]) < 4 else 0)) * 60 + int(kv[1][3:5]))
            out.append((direction, int(t["id"]), int(t.get("horario", 1)), stops))
    return out


def load_fertagus(z, d: Data):
    lt = livetagus_trips()
    # Estações: reutiliza a estação CP a menos de 250 m (Setúbal, Pinhal Novo, Roma-Areeiro…);
    # as exclusivas da Fertagus ficam com o código IP.
    cp_pts = [(sid, (s[3], s[4])) for sid, s in d.stations.items() if s[3] is not None]
    ft_station = {}
    ft_key = {}
    for r in rows(z, "stops.txt"):
        k = key(r["stop_name"])
        p = (float(r["stop_lat"]), float(r["stop_lon"]))
        best = min(cp_pts, key=lambda x: dist(p, x[1]), default=None)
        if best and dist(p, best[1]) < 250:
            sid = best[0]
        else:
            ip = FT_IP_ID.get(k)
            sid = f"94_{str(ip)[2:]}" if ip else "FT_" + r["stop_id"]
            if sid not in d.stations:
                d.stations[sid] = (sid, sid.replace("_", "-"), r["stop_name"], p[0], p[1])
        ft_station[r["stop_id"]] = sid
        ft_key[r["stop_id"]] = k

    st_by_trip = {}
    for r in rows(z, "stop_times.txt"):
        st_by_trip.setdefault(r["trip_id"], []).append(
            (int(r["stop_sequence"]), r["stop_id"], secs(r["arrival_time"]), secs(r["departure_time"]))
        )

    def hhmm(s):
        return "%02d:%02d" % ((s // 3600) % 24, (s % 3600) // 60)

    matched = missed = 0
    used = set()
    for r in rows(z, "trips.txt"):
        sts = sorted(st_by_trip.get(r["trip_id"], []))
        if len(sts) < 2:
            continue
        first_k, first_t = ft_key[sts[0][1]], hhmm(sts[0][3] if sts[0][3] is not None else sts[0][2])
        last_k = ft_key[sts[-1][1]]
        weekend = r["service_id"].upper() in ("FDS", "SAB", "DOM")
        ok_h = {1, 2} if weekend else {0, 1}
        cands = [t for t in lt if t[3] and t[3][0] == (first_k, first_t) and t[3][-1][0] == last_k]
        cands = [t for t in cands if t[2] in ok_h] or cands
        if not cands:
            missed += 1
            continue
        matched += 1
        train = cands[0][1]
        tid = "FT_" + r["trip_id"]
        shape = ("FT_" + r["shape_id"]) if r.get("shape_id") else None
        if r.get("shape_id"):
            used.add(r["shape_id"])
        out = [(tid, seq, ft_station[stop], None, a, dp) for seq, stop, a, dp in sts]
        d.trips.append((tid, train, "FT_" + r["service_id"], "FT-" + r["route_id"], "FT", "Fertagus",
                        r.get("trip_headsign") or None, shape, out[0][2], out[-1][2],
                        first_time(out), last_time(out), len(out), "FT"))
        d.stop_times.extend(out)
    load_calendar(z, d, "FT_")
    d.shapes.extend(load_shapes(z, used, "FT_"))
    print(f"Fertagus: {matched} viagens com número de comboio, {missed} sem correspondência no LiveTagus")


def main():
    db = os.environ.get("SUPABASE_DB_URL")
    if not db:
        sys.exit("Falta a variável SUPABASE_DB_URL (connection string do Supabase).")
    cp_src = sys.argv[1] if len(sys.argv) > 1 else CP_URL
    ft_src = sys.argv[2] if len(sys.argv) > 2 else FT_URL

    d = Data()
    print(f"CP: a ler {cp_src} …")
    load_cp(zipfile.ZipFile(io.BytesIO(fetch(cp_src))), d)
    try:
        print(f"Fertagus: a ler {ft_src} …")
        load_fertagus(zipfile.ZipFile(io.BytesIO(fetch(ft_src))), d)
    except Exception as e:  # noqa: BLE001 — a Fertagus é opcional
        print(f"AVISO: Fertagus não carregada ({e}); segue só com a CP.")

    print(f"{len(d.stations)} estações, {len(d.trips)} viagens, {len(d.stop_times)} paragens, {len(d.shapes)} traçados")

    with psycopg.connect(db, autocommit=False) as conn:
        with conn.cursor() as cur:
            cur.execute("set local statement_timeout = '10min'")
            cur.execute("truncate gtfs_stations, gtfs_trips, gtfs_stop_times, gtfs_calendar, gtfs_calendar_dates, gtfs_shapes")
            copies = [
                ("gtfs_stations (station_id, code, name, lat, lon)", d.stations.values()),
                ("gtfs_trips (trip_id, train, service_id, route_id, category, line, headsign, shape_id, origin, destination, dep, arr, n_stops, agency)", d.trips),
                ("gtfs_stop_times (trip_id, seq, station, platform, arr, dep)", d.stop_times),
                ("gtfs_calendar (service_id, days, start_date, end_date)", d.calendar),
                ("gtfs_calendar_dates (service_id, date, exception)", d.cal_dates),
                ("gtfs_shapes (shape_id, polyline)", d.shapes),
            ]
            for target, data in copies:
                with cur.copy(f"copy {target} from stdin") as cp:
                    for row in data:
                        cp.write_row(row)
            cur.execute(
                "insert into gtfs_meta (key, value) values ('loaded_at', now()::text), ('source', %s) "
                "on conflict (key) do update set value = excluded.value",
                (f"{cp_src} + {ft_src}",),
            )
        conn.commit()
        with conn.cursor() as cur:
            cur.execute("analyze gtfs_trips; analyze gtfs_stop_times; analyze gtfs_calendar; analyze gtfs_calendar_dates")
        conn.commit()
    print("GTFS carregado.")


if __name__ == "__main__":
    main()
