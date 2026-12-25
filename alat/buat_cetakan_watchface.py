# Membuat cetakan watchface peta + denyut posisi (gambar berganti tiap detik lewat sumber "Second Low").
import os, shutil, subprocess, sys
from PIL import Image, ImageDraw
asal, keluar, compiler = sys.argv[1:4]
W, H = 120, 72
H_LAYAR = 450
def bingkai(r, a):
    k = 4; im = Image.new("RGBA", (W*k, H*k), (0,0,0,0)); d = ImageDraw.Draw(im)
    rx, ry = r*k, r*k*0.58; cx, cy = W*k/2, H*k/2
    d.ellipse([cx-rx, cy-ry, cx+rx, cy+ry], outline=(255,255,255,a), width=int(4*k))
    return im.resize((W, H), Image.LANCZOS)
for nama, y in (("nav", 288), ("lari", 225)):
    p = os.path.join(keluar, "Kala_"+nama); shutil.rmtree(p, ignore_errors=True)
    shutil.copytree(asal, p, ignore=shutil.ignore_patterns("output")); os.makedirs(os.path.join(p, "output"))
    for i in range(10):
        f = i % 5; bingkai(28 + f*6.5, 255 - f*48).save(os.path.join(p, "images", f"p{i}.png"))
    # Latar: pola acak hanya untuk memesan ruang; dipotong supaya file lebih kecil dan pengiriman lebih cepat.
    b = Image.open(os.path.join(p, "images", "bg.png")).convert("RGB")
    ramai = [y for y in range(H_LAYAR) if len(set(b.crop((0, y, 390, y+1)).getdata())) > 60]
    ImageDraw.Draw(b).rectangle([0, ramai[int(len(ramai)*0.78)], 390, H_LAYAR], fill=(0,0,0)); b.save(os.path.join(p, "images", "bg.png"))
    # Pratinjau di daftar tampilan jam.
    v = Image.new("RGB", (234, 270), (5,6,10)); dv = ImageDraw.Draw(v)
    dv.line([(117,250),(117,170),(170,120),(170,50)], fill=(246,196,83), width=14, joint="curve")
    dv.polygon([(117,170),(133,206),(117,196),(101,206)], fill=(242,240,234)); v.save(os.path.join(p, "images", "pratinjau.png"))
    s = open(os.path.join(p, "KalaPeta.fprj"), encoding="utf-8").read()
    daftar = "|".join(f"({i}):p{i}.png" for i in range(10))
    w = (f'    <Widget Shape="31" Name="denyut" BitmapList="{daftar}" X="{195-W//2}" Y="{y-H//2}" Width="{W}" Height="{H}" Alpha="255" '
         'Alignment="0" DefaultIndex="0" Value_Src="0" Index_Src="1911" Spacing="0" Blanking="0" Visible_Src="0" />\n')
    s = s.replace('    <Widget Shape="32" Name="jam"', w + '    <Widget Shape="32" Name="jam"', 1)
    open(os.path.join(p, "KalaPeta.fprj"), "w", encoding="utf-8").write(s)
    r = subprocess.run([compiler, "-b", os.path.join(p, "KalaPeta.fprj"), os.path.join(p, "output"), f"kala_{nama}.face", "1461256429"], capture_output=True, timeout=60)
    print(nama, r.returncode, r.stdout.decode(errors="replace")[-300:], os.listdir(os.path.join(p, "output")))
