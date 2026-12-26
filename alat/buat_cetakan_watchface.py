# Membuat dua cetakan watchface peta: diam (peta) dan dengan panah posisi yang meluncur (luncur).
# Pakai: py buat_cetakan_watchface.py watchface-peta <folder keluar> <compile.exe dari Mi Create>
# File harus kecil: jam menerima file besar, tapi gambarnya tidak tampil.
import os, shutil, subprocess, sys
from PIL import Image, ImageDraw
asal, keluar, compiler = sys.argv[1:4]
LEBAR, TINGGI = 390, 450
# Jumlah perintah RLE yang dipesan. Latar 3 byte per perintah, bingkai panah 5 byte. Bingkai diisi potongan peta, bukan transparan: di jam, bagian transparannya tampil sebagai kotak putih.
LATAR = {"peta": 12400, "luncur": 10550}
BINGKAI, JEDA_MS, W, H, PERINTAH = 12, 200, 56, 64, 330

def garis(w, h, n, mode, warna):
    px = []
    for i in range(n): px += [warna[i % 2]] * ((i+1)*w*h//n - i*w*h//n)
    im = Image.new(mode, (w, h)); im.putdata(px); return im

for nama in ("peta", "luncur"):
    p = os.path.join(keluar, "Kala_"+nama); shutil.rmtree(p, ignore_errors=True)
    shutil.copytree(asal, p, ignore=shutil.ignore_patterns("output")); os.makedirs(os.path.join(p, "output"))
    I = os.path.join(p, "images")
    garis(LEBAR, TINGGI, LATAR[nama], "RGB", [(0, 0, 0), (255, 255, 255)]).save(os.path.join(I, "bg.png"))
    # Angka jam lebih kecil, dengan empat tingkat tepi halus saja supaya hemat.
    for f, uk in [(f"d{i}.png", (30, 56)) for i in range(10)] + [("titik.png", (14, 56))]:
        im = Image.open(os.path.join(I, f)).convert("RGBA").resize(uk, Image.LANCZOS)
        im.putdata([(242, 240, 234, min(255, (a+42)//85*85)) if a >= 43 else (0, 0, 0, 0) for r, g, b, a in im.getdata()]); im.save(os.path.join(I, f))
    # Pratinjau di daftar tampilan jam.
    v = Image.new("RGB", (234, 270), (5,6,10)); dv = ImageDraw.Draw(v)
    dv.line([(117,250),(117,170),(170,120),(170,50)], fill=(246,196,83), width=14, joint="curve")
    dv.polygon([(117,170),(133,206),(117,196),(101,206)], fill=(242,240,234)); v.save(os.path.join(I, "pratinjau.png"))
    s = open(os.path.join(p, "KalaPeta.fprj"), encoding="utf-8").read()
    for a, b in (('X="111" Y="24" Width="76" Height="72"', 'X="128" Y="21" Width="60" Height="56"'), ('X="187" Y="24" Width="16" Height="72"', 'X="188" Y="21" Width="14" Height="56"'),
                 ('X="203" Y="24" Width="76" Height="72"', 'X="202" Y="21" Width="60" Height="56"')):
        assert s.count(a) == 1; s = s.replace(a, b)
    if nama == "luncur":
        # Isi bingkai dan letaknya ditimpa aplikasi (lihat WatchfacePeta.kt). Nama anim_[ulang@ms] dibaca compiler; 0 = terus berulang.
        for i in range(BINGKAI): garis(W, H, PERINTAH, "RGBA", [(0, 0, 0, 0), (242, 240, 234, 255)]).save(os.path.join(I, f"g{i:02}.png"))
        daftar = "|".join(f"({i}):g{i:02}.png" for i in range(BINGKAI))
        w = (f'    <Widget Shape="31" Name="anim_[0@{JEDA_MS}]_panah" BitmapList="{daftar}" X="301" Y="297" Width="{W}" Height="{H}" Alpha="255" '
             'Alignment="0" DefaultIndex="0" Value_Src="0" Index_Src="0" Spacing="0" Blanking="0" Visible_Src="0" />\n')
        s = s.replace('    <Widget Shape="32" Name="jam"', w + '    <Widget Shape="32" Name="jam"', 1)
    open(os.path.join(p, "KalaPeta.fprj"), "w", encoding="utf-8").write(s)
    f = os.path.join(p, "output", f"kala_{nama}.face")
    r = subprocess.run([compiler, "-b", os.path.abspath(os.path.join(p, "KalaPeta.fprj")), os.path.abspath(os.path.join(p, "output")), os.path.basename(f), "1461256429"], capture_output=True, timeout=60)
    print(nama, r.returncode, os.path.getsize(f))
