"""Membuat data tempat luring dari Overture Maps (places).

Pakai: python buat_data_tempat.py medan.duckdb ../app/src/main/assets/tempat/medan.bin
Kalau file duckdb belum ada, datanya diunduh dulu dari bucket publik Overture (perlu `pip install duckdb`).
Keluaran: teks bertab yang dipadatkan gzip; satu baris satu tempat:
nama, kelompok, jenis, alamat, lat*1e5, lon*1e5, keyakinan 0-9
"""
import gzip
import math
import os
import re
import sys
import urllib.request

import duckdb

KOTAK = (98.40, 3.38, 98.95, 3.83)  # Medan, Binjai, sebagian Deli Serdang termasuk Kualanamu
MIN_YAKIN = 0.5
# Tempat di kota lain yang tercatat seolah-olah di sini.
LUAR = re.compile(r"aeon mall|jimbaran|denpasar|cikarang|tangerang|jakarta (pusat|selatan|barat|timur|utara)|jodoh.batam|puncak bogor|pangrango|benoa|hegarmukti", re.I)

# kategori Overture -> (kelompok, sebutan Indonesia); dicek berurutan
JENIS = [
    ("hospital", "s", "Rumah sakit"), ("outpatient|health_care|clinic|doctor", "s", "Klinik"), ("pharmacy", "o", "Apotek"),
    ("coffee|cafe|tea_room", "k", "Kafe"), ("restaurant|eatery|food_truck|food_court|bistro|diner|bakery|dessert|food_and_drink|ice_cream|noodle|pizza|burger|bar_and_grill", "m", "Tempat makan"),
    ("convenience_store", "i", "Minimarket"), ("supermarket|grocery|food_and_beverage_store|market(?!ing)", "b", "Toko makanan"),
    ("shopping_mall|department_store", "b", "Mal"), ("gas_station|fuel", "f", "SPBU"), ("^atm", "a", "ATM"), ("bank_or_credit|bank", "a", "Bank"),
    ("muslim|mosque", "j", "Masjid"), ("christian|church", "g", "Gereja"), ("buddhist|hindu|temple|place_of_worship|religious", "g", "Rumah ibadah"),
    ("automotive_service|vehicle_service|auto_repair|vehicle_parts|tire", "c", "Bengkel"), ("auto_dealer|vehicle_dealer", "l", "Dealer kendaraan"),
    ("hotel|lodging|resort|hostel", "h", "Penginapan"), ("college|campus", "u", "Kampus"),
    ("school|education|learning|preschool", "u", "Pendidikan"), ("airport", "t", "Bandara"), ("train_station|bus_station|transportation", "t", "Transportasi"),
    ("museum|historic|^park$|_park$|attraction|arts|theater|stadium", "w", "Tempat umum"), ("government", "l", "Kantor pemerintah"),
    ("store|shopping|retail", "b", "Toko"), ("laundry", "l", "Laundry"), ("beauty|barber|salon", "l", "Salon"), ("gym|sport", "l", "Olahraga"),
]


def jenis(k):
    for pola, kel, sebut in JENIS:
        if k and re.search(pola, k):
            return kel, sebut
    return "l", ""


def rapikan(s):
    return re.sub(r"\s+", " ", (s or "").replace("\t", " ")).strip(" ,")


def inti(nama):
    """Nama rumah sakit tanpa sebutan umumnya: "RSUP Haji Adam Malik" dan "Rumah Sakit Adam Malik" sama."""
    return " ".join(w for w in re.sub(r"\W+", " ", nama.lower()).split()
                    if w not in ("rs", "rsu", "rsup", "rsud", "rsia", "rumah", "sakit", "umum", "pusat", "daerah", "haji", "h", "dr", "medan"))


def alamat_layak(a):
    return bool(a) and not re.fullmatch(r"[0-9a-f]{10,}", a) and not re.search(r"https?:|@|\+?\d{9,}", a)


def unduh(db):
    x = urllib.request.urlopen("https://overturemaps-us-west-2.s3.amazonaws.com/?list-type=2&prefix=release/&delimiter=/", timeout=30).read().decode()
    rilis = sorted(re.findall(r"release/([0-9.\-]+)/</Prefix>", x))[-1]
    db.execute("install httpfs; load httpfs; set s3_region='us-west-2'")
    a, b, c, d = KOTAK
    db.execute(f"""create table t as select * from read_parquet('s3://overturemaps-us-west-2/release/{rilis}/theme=places/type=place/*')
        where bbox.xmin between {a} and {c} and bbox.ymin between {b} and {d}""")
    print("rilis Overture", rilis)


def main(sumber, tujuan):
    baru = not os.path.exists(sumber)
    db = duckdb.connect(sumber)
    if baru:
        unduh(db)
    # Banyak alamat berbeda di satu titik persis = titik tengah kota atau kecamatan, bukan letak tempatnya.
    pusat = {(a, b) for a, b in db.execute("""select round(bbox.ymin,5), round(bbox.xmin,5) from t where confidence >= ?
        group by 1, 2 having count(*) >= 5 and count(distinct addresses[1].freeform) >= 5""", [MIN_YAKIN]).fetchall()}
    print(len(pusat), "titik tengah wilayah dibuang")
    baris = db.execute("""select names.primary, basic_category, taxonomy.primary, addresses[1].freeform, addresses[1].locality, bbox.ymin, bbox.xmin, confidence
        from t where confidence >= ? and coalesce(operating_status,'open') <> 'permanently_closed' and coalesce(addresses[1].region,'ID-SU') = 'ID-SU' and names.primary is not null
        order by confidence desc""", [MIN_YAKIN]).fetchall()
    ada, hasil, rs = {}, [], set()
    for nama, k1, k2, alamat, kota, lat, lon, yakin in baris:
        nama = rapikan(nama)
        if (round(lat, 5), round(lon, 5)) in pusat or LUAR.search(f"{nama} {alamat or ''}"):
            continue
        if len(nama) < 2 or len(nama) > 80 or (k1 is None and yakin < 0.7):
            continue
        kunci = re.sub(r"\W", "", nama.lower())
        # Nama sama dalam 250 m dianggap tempat yang sama; yang paling meyakinkan sudah masuk lebih dulu.
        if any(math.hypot(lat - a, lon - o) * 111_000 < 250 for a, o in ada.get(kunci, ())):
            continue
        kel, sebut = jenis(k2)
        if not sebut:
            kel, sebut = jenis(k1)
        # Rumah sakit tidak bercabang seperti toko; kembarannya hampir selalu titik yang salah.
        if sebut == "Rumah sakit" and inti(nama):
            if inti(nama) in rs:
                continue
            rs.add(inti(nama))
        ada.setdefault(kunci, []).append((lat, lon))
        alamat = rapikan(alamat)
        alamat = alamat[:70] if alamat_layak(alamat) else ""
        kota = rapikan(kota)
        if kota and kota.lower() not in alamat.lower():
            alamat = f"{alamat}, {kota}" if alamat else kota
        hasil.append("\t".join([nama, kel, sebut, alamat, str(round(lat * 1e5)), str(round(lon * 1e5)), str(min(9, int(yakin * 10)))]))
    hasil.sort()
    os.makedirs(os.path.dirname(tujuan) or ".", exist_ok=True)
    with open(tujuan, "wb") as f, gzip.GzipFile(fileobj=f, mode="wb", compresslevel=9, mtime=0) as g:
        g.write("\n".join(hasil).encode())
    print(len(hasil), "tempat,", os.path.getsize(tujuan), "byte")
    from collections import Counter
    print(Counter(h.split("\t")[2] for h in hasil).most_common())


main(*sys.argv[1:3])
