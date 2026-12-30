#!/usr/bin/env python3
"""Dessine les images des programmes (SVG faits main, rendus par Chrome) en WebP 600 x 400.
Usage : python3 dessiner.py   (demande google-chrome et Pillow)."""
import math, pathlib, random, subprocess, sys, tempfile
from PIL import Image

SORTIE = pathlib.Path(__file__).resolve().parents[2] / "app/src/main/res/drawable-nodpi"
defs = []

def lin(i, *stops, x1=0, y1=0, x2=0, y2=1):
    s = "".join(f'<stop offset="{o}" stop-color="{c}"' + (f' stop-opacity="{a[0]}"' if a else "") + "/>" for o, c, *a in stops)
    defs.append(f'<linearGradient id="{i}" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}">{s}</linearGradient>'); return f"url(#{i})"

def rad(i, *stops, cx=.5, cy=.5, r=.5):
    s = "".join(f'<stop offset="{o}" stop-color="{c}"' + (f' stop-opacity="{a[0]}"' if a else "") + "/>" for o, c, *a in stops)
    defs.append(f'<radialGradient id="{i}" cx="{cx}" cy="{cy}" r="{r}">{s}</radialGradient>'); return f"url(#{i})"

def ell(x, y, rx, ry, f, e=""): return f'<ellipse cx="{x}" cy="{y}" rx="{rx}" ry="{ry}" fill="{f}" {e}/>'
def cer(x, y, r, f, e=""): return ell(x, y, r, r, f, e)
def path(d, f="none", e=""): return f'<path d="{d}" fill="{f}" {e}/>'
def rect(x, y, w, h, r, f, e=""): return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{f}" {e}/>'
def g(s, t="", e=""): return f'<g transform="{t}" {e}>{s}</g>'
def trait(d, c, w, e=""): return path(d, "none", f'stroke="{c}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round" {e}')
def ombre(x, y, rx, ry, o=.45): return ell(x, y, rx, ry, "#05060d", f'opacity="{o}" filter="url(#flou)"')
def vapeur(x, y, h=90, o=.5):
    return trait(f"M{x} {y}c-22 {-h*.25} 22 {-h*.45} 0 {-h*.7}s10 {-h*.25} 2 {-h*.38}", "#fff", 11, f'opacity="{o}" filter="url(#doux)"')

def fond(a, b, lueur, table):
    lin("fo", (0, a), (1, b), x2=1); rad("lu", (0, lueur, .75), (1, lueur, 0))
    lin("ta", (0, table), (1, b))
    return rect(0, 0, 600, 400, 0, "url(#fo)") + ell(300, 175, 330, 230, "url(#lu)") + path("M0 292Q300 268 600 292V400H0Z", "url(#ta)")

def petrir():
    s = fond("#4a3566", "#2a2145", "#e8a870", "#57406f")
    pa = rad("pa", (0, "#fff3d9"), (.6, "#f3d6a4"), (1, "#d3a468"), cx=.38, cy=.28, r=.8)
    bo = lin("bo", (0, "#b98352"), (.5, "#e0ac74"), (1, "#9a673d"), y2=0, x2=1)
    s += ombre(300, 335, 230, 26)
    s += g(rect(-190, -24, 380, 48, 24, lin("ro", (0, "#edbf8a"), (.5, "#cf9860"), (1, "#8f5f38"))) + rect(-248, -12, 62, 24, 12, "url(#ro)") + rect(186, -12, 62, 24, 12, "url(#ro)") + rect(-180, -18, 360, 7, 4, "#fff", 'opacity=".3"'), "translate(330 292) rotate(-9)")
    s += path("M165 285c-14-80 48-150 128-152s150 62 138 146c-6 42-60 58-136 58s-122-12-130-52z", pa)
    s += trait("M236 176c34 20 84 20 118-6M214 226c44 26 118 28 172-4", "#c6955b", 6, 'opacity=".55"')
    s += ell(248, 178, 34, 17, "#fff", 'opacity=".45" transform="rotate(-28 248 178)"')
    random.seed(4)
    for _ in range(70):
        a, r = random.random() * 6.28, 190 + random.random() * 100
        s += cer(300 + r * math.cos(a), 322 + r * .2 * math.sin(a), 1.4 + random.random() * 3, "#fff6e4", 'opacity=".75"')
    for x, y, r in ((130, 120, 4), (170, 80, 3), (455, 110, 4), (490, 160, 3), (420, 70, 3), (110, 180, 3)): s += cer(x, y, r, "#fff6e4", 'opacity=".5"')
    return s

def panier(y, h):
    b = lin("ba", (0, "#a8703c"), (.3, "#e8b777"), (.7, "#d59d5c"), (1, "#8d5a2e"), y2=0, x2=1)
    s = path(f"M130 {y}V{y+h}a170 40 0 0 0 340 0V{y}Z", b)
    s += trait(f"M130 {y+h*.72}a170 40 0 0 0 340 0", "#7d4e27", 6, 'opacity=".6"')
    s += trait(f"M130 {y+h*.22}a170 40 0 0 0 340 0", "#f6d3a0", 5, 'opacity=".7"')
    return s

def vapeur_():
    s = fond("#1f3a63", "#182243", "#8fc3f5", "#2c4a78")
    s += ombre(300, 352, 200, 26) + panier(268, 52) + panier(212, 52)
    s += ell(300, 212, 170, 46, "#c98f50") + ell(300, 214, 152, 37, "#6d4523")
    ra = rad("ra", (0, "#fffdf6"), (.7, "#f4e6cf"), (1, "#d2b894"), cx=.4, cy=.3, r=.75)
    for x, y in ((215, 206), (385, 206), (300, 194), (262, 222), (340, 224)):
        s += ell(x, y, 44, 29, ra) + trait(f"M{x-20} {y-8}q12 -12 20 -12M{x} {y-20}q12 2 20 12M{x} {y-20}v12", "#c9ab82", 3.5)
    for x, y, a in ((180, 226, 10), (420, 226, -14)):
        s += g(ell(0, 0, 21, 10, "#ff9a4d") + ell(0, -2, 15, 6, "#ffb874"), f"translate({x} {y}) rotate({a})")
    return s + vapeur(230, 165, 120, .6) + vapeur(300, 150, 130, .7) + vapeur(372, 165, 115, .55)

def rissoler():
    s = fond("#5a2f33", "#2f1b2c", "#ff9a5c", "#6e3b39")
    s += ombre(280, 325, 220, 34, .55)
    s += g(rect(0, -17, 235, 34, 17, lin("ma", (0, "#4d5468"), (.45, "#2a3042"), (1, "#141824"))) + cer(210, 0, 7, "#0b0e17"), "translate(430 232) rotate(-14)")
    s += ell(275, 235, 200, 105, lin("po", (0, "#59617a"), (1, "#171b29"))) + ell(275, 228, 178, 87, "#10131d") + ell(275, 232, 166, 79, rad("hu", (0, "#6b4424"), (.75, "#40291b"), (1, "#241812")))
    random.seed(11)
    pts = [(170,220),(210,190),(255,180),(305,178),(352,192),(388,222),(372,258),(325,276),(270,284),(215,272),(180,250),(232,228),(285,222),(335,232),(258,252),(305,256)]
    for i, (x, y) in enumerate(pts):
        a = random.randint(-60, 60)
        if i % 3 == 0: s += g(rect(-23, -14, 46, 28, 7, "#c85a4e") + rect(-23, -14, 46, 9, 5, "#f6cdb4") + rect(-23, 5, 46, 5, 2, "#eeb79e") , f"translate({x} {y}) rotate({a})")
        else: s += g(trait("M-26 9A28 21 0 0 1 26 9", "#c98836", 13) + trait("M-26 7A28 21 0 0 1 26 7", "#ffd98a", 7) , f"translate({x} {y}) rotate({a*2})")
    for x, y in ((200, 245), (300, 200), (350, 262), (240, 205), (285, 265)): s += cer(x, y, 4, "#ffe3ad", 'opacity=".8"')
    s += trait("M112 190a190 95 0 0 1 130 -52", "#fff", 5, 'opacity=".35"')
    return s + vapeur(220, 140, 95, .4) + vapeur(300, 130, 105, .5)

def mixer():
    s = fond("#5b3a2c", "#33203a", "#ffb35c", "#6d4536")
    s += ombre(300, 345, 205, 28)
    s += path("M112 210c4 88 78 136 188 136s184-48 188-136z", lin("bl", (0, "#8793c4"), (.35, "#dfe5fb"), (1, "#6f7ab0"), y2=0, x2=1)) + ell(300, 338, 80, 14, "#5c669a")
    s += ell(300, 210, 190, 72, "#eef1ff") + ell(300, 213, 172, 61, rad("so", (0, "#ffb84d"), (.7, "#f4902f"), (1, "#cf6a1c")))
    s += trait("M300 214c10-14 44-10 44 6s-40 28-78 18-60-34-20-50 122-10 146 20", "#fff4df", 9, 'opacity=".92"')
    for x, y, a in ((210, 232, 20), (232, 246, -30), (250, 178, 60), (385, 245, 10), (400, 228, 70), (335, 254, -15)): s += g(ell(0, 0, 8, 4.5, "#6b3b1c"), f"translate({x} {y}) rotate({a})")
    return s + vapeur(265, 135, 95, .5) + vapeur(335, 130, 100, .5)

def fraise(x, y, k, a=0):
    s = path("M0 46C-34 26-44-6-28-20-14-32 14-32 28-20 44-6 34 26 0 46Z", rad("fr", (0, "#ff8a8f"), (.6, "#ea4058"), (1, "#a81f3d"), cx=.35, cy=.25, r=.85))
    for u, v in ((-14, -6), (8, -10), (-4, 10), (14, 8), (-18, 10), (2, 28)): s += ell(u, v, 2, 3.2, "#ffe0a3")
    s += path("M0-20c-10-12-24-10-30-6 6 8 16 12 30 8 14 4 24 0 30-8-6-4-20-6-30 6Z", "#7f8fd6")
    return g(s, f"translate({x} {y}) scale({k}) rotate({a})")

def smoothie():
    s = fond("#6a2f5c", "#2f1c46", "#ff8fb8", "#7a3b68")
    s += ombre(300, 352, 190, 24)
    s += g(rect(-9, -150, 18, 250, 9, "#fff") + "".join(rect(-9, -140 + i * 38, 18, 17, 0, "#ff6f91") for i in range(4)), "translate(352 150) rotate(16)")
    s += path("M210 110h180l-24 222q-3 20-24 20h-84q-21 0-24-20z", "#fff", 'opacity=".22"')
    s += path("M219 150h162l-20 180q-2 14-18 14h-86q-16 0-18-14z", lin("sm", (0, "#ffc3d6"), (.5, "#ff86a9"), (1, "#c43f7b")))
    s += ell(300, 150, 81, 17, "#ffe3ec")
    for x, y, r in ((262, 148, 8), (292, 144, 11), (322, 151, 7), (276, 156, 5)): s += cer(x, y, r, "#fff", 'opacity=".75"')
    s += trait("M233 170l14 150", "#fff", 10, 'opacity=".45"') + ell(300, 110, 90, 15, "none", 'stroke="#fff" stroke-width="5" opacity=".6"')
    s += fraise(215, 118, 1.05, -22) + fraise(152, 306, 1.25, 14) + fraise(455, 312, 1.05, -18)
    for x, y in ((408, 330), (432, 342), (195, 340)): s += cer(x, y, 15, rad("my", (0, "#93a5ff"), (1, "#33398c"), cx=.35, cy=.3, r=.8)) + cer(x, y - 3, 4, "#262a6c")
    for x, y, a in ((495, 344, 12), (100, 340, -10)): s += g(rect(-17, -17, 34, 34, 7, "#d8ecff", 'opacity=".6"') + trait("M-9 6v-14h12", "#fff", 4), f"translate({x} {y}) rotate({a})")
    return s

def bouilloire():
    s = fond("#23406e", "#1a2145", "#9fd0ff", "#2e4f80")
    s += ombre(290, 348, 205, 24)
    me = lin("me", (0, "#7f8cab"), (.3, "#eef3ff"), (.55, "#b9c5e0"), (1, "#5a6687"), y2=0, x2=1)
    s += trait("M196 172C190 60 380 60 374 172", "#262c40", 20) + trait("M200 150C210 74 352 74 368 142", "#58617f", 5, 'opacity=".8"')
    s += path("M368 232c50-4 52-60 92-72l12 18c-26 18-26 92-96 104z", me)
    s += path("M160 330c-14-96 22-172 125-172s139 76 125 172q-3 18-24 18H184q-21 0-24-18z", me)
    s += path("M160 322q125 22 250 0l-1 12q-4 14-23 14H184q-19 0-23-14z", "#434d6c", 'opacity=".55"')
    s += ell(285, 160, 62, 13, "#6d7897") + cer(285, 143, 14, "#a99bff") + trait("M202 208c-10 28-14 64-10 98", "#fff", 11, 'opacity=".7"')
    s += path("M452 286h84v26q0 34-42 34t-42-34z", "#f3ecff") + trait("M536 296q26 0 22 18t-28 14", "#f3ecff", 8) + ell(494, 286, 42, 9, "#9fd0ff")
    return s + vapeur(478, 145, 95, .65) + vapeur(505, 150, 70, .45)

def mijoter():
    s = fond("#5c2c3a", "#2b1a38", "#ff8f6b", "#6f3a45")
    s += ombre(300, 350, 225, 28, .55)
    co = lin("co", (0, "#b7392f"), (.3, "#ff8264"), (.6, "#e85a45"), (1, "#8e2730"), y2=0, x2=1)
    s += trait("M118 226q-46 0-44 24t48 20M482 226q46 0 44 24t-48 20", "#c4473a", 17)
    s += path("M112 196h376v90q0 62-66 62H178q-66 0-66-62z", co) + path("M112 296q188 34 376 0q-4 52-66 52H178q-62 0-66-52z", "#6d1c2a", 'opacity=".45"')
    s += ell(300, 196, 188, 40, "#8e2730") + ell(300, 196, 172, 32, rad("ju", (0, "#c96a2c"), (1, "#7d3519")))
    for x, y, r, c in ((210, 196, 21, "#ff9a3d"), (262, 208, 18, "#ffb35c"), (330, 194, 22, "#8f4a2a"), (388, 200, 19, "#ff9a3d"), (292, 184, 15, "#f7dca2"), (360, 212, 13, "#f7dca2"), (236, 184, 13, "#8f4a2a")):
        s += ell(x, y, r, r * .55, c) + ell(x - r * .2, y - r * .18, r * .5, r * .2, "#fff", 'opacity=".3"')
    s += trait("M140 226v66", "#fff", 11, 'opacity=".35"')
    s += g(rect(-9, -150, 18, 170, 9, lin("cu", (0, "#e9b67b"), (1, "#a56f3d"), y2=0, x2=1)), "translate(420 188) rotate(24)")
    return s + vapeur(220, 150, 105, .55) + vapeur(300, 140, 118, .65) + vapeur(360, 150, 80, .4)

def sousvide():
    s = fond("#173a66", "#151d42", "#64b8f2", "#214a78")
    s += ombre(300, 356, 215, 20)
    s += path("M100 96h400v218q0 40-42 40H142q-42 0-42-40z", "#cfe6ff", 'opacity=".16"')
    s += path("M108 132q48-14 96 0t96 0 96 0 96 0v180q0 34-36 34H144q-36 0-36-34z", lin("ea", (0, "#8fd0ff", .85), (1, "#2f78b8", .9)))
    s += trait("M108 132q48-14 96 0t96 0 96 0 96 0", "#e6f5ff", 5)
    sac = rect(-125, -78, 250, 156, 16, "#fff", 'opacity=".34"') + rect(-125, -78, 250, 22, 8, "#fff", 'opacity=".5"') + rect(-114, -46, 228, 114, 12, "none", 'stroke="#fff" stroke-width="3" opacity=".5"')
    st = path("M-86 6c-6-36 30-50 72-46s90-6 98 30-34 60-84 58-80-8-86-42z", rad("sa", (0, "#ffb08c"), (1, "#f0735c"))) + "".join(trait(f"M{x} -32q14 34 -4 74", "#ffdcc8", 5, 'opacity=".85"') for x in (-52, -20, 14, 46))
    s += g(sac + st + trait("M-108 -40v90", "#fff", 7, 'opacity=".55"'), "translate(290 240) rotate(-7)")
    for x, y, r in ((140, 300, 9), (152, 262, 6), (134, 220, 8), (462, 296, 10), (448, 250, 6), (468, 208, 8), (440, 170, 5), (164, 176, 5), (200, 325, 6), (410, 325, 7)): s += cer(x, y, r, "none", 'stroke="#fff" stroke-width="3" opacity=".75"')
    s += trait("M114 110v200", "#fff", 7, 'opacity=".4"') + ell(300, 96, 200, 13, "none", 'stroke="#e6f5ff" stroke-width="5" opacity=".55"')
    return s

def pot(x, y, k, c1, c2):
    s = path("M-58-60h116q14 14 14 34V74q0 22-22 22H-50q-22 0-22-22V-26q0-20 14-34z", lin("ya" + c1[1:], (0, "#fffdf8"), (1, "#e2d8ea")))
    s += path("M-72 34q72 16 144 0v40q0 22-22 22H-50q-22 0-22-22z", c1) + path("M-72 34q72 16 144 0", "none", f'stroke="{c2}" stroke-width="5" opacity=".6"')
    s += rect(-64, -80, 128, 26, 9, "#d9a466") + rect(-64, -80, 128, 9, 5, "#f3cd97") + trait("M-54 -24v88", "#fff", 9, 'opacity=".75"')
    return g(s, f"translate({x} {y}) scale({k})")

def fermenter():
    s = fond("#4b3a78", "#251d4a", "#c9b8ff", "#594688")
    s += ombre(300, 350, 230, 24)
    s += pot(180, 258, .92, "#8e7bea", "#c9bfff") + pot(424, 258, .92, "#f08a4b", "#ffc79b") + pot(302, 262, 1.08, "#e5486b", "#ff9fb3")
    s += fraise(118, 330, .62, 20) + cer(490, 340, 13, rad("m2", (0, "#93a5ff"), (1, "#33398c"), cx=.35, cy=.3, r=.8)) + cer(512, 330, 11, "url(#m2)")
    for x, y, r in ((190, 140, 6), (215, 108, 9), (300, 110, 7), (322, 78, 10), (408, 142, 6), (432, 106, 8), (282, 62, 5)): s += cer(x, y, r, "none", 'stroke="#e9e2ff" stroke-width="3" opacity=".7"')
    return s

def riz():
    s = fond("#33406f", "#1d1d42", "#ffd9a0", "#414f80")
    s += ombre(300, 350, 185, 26)
    s += ell(300, 176, 142, 74, rad("ri", (0, "#ffffff"), (1, "#ded8d0"), cy=.3))
    random.seed(3)
    for _ in range(170):
        a, r = random.random() * 6.28, math.sqrt(random.random())
        s += g(ell(0, 0, 9, 4, random.choice(["#fff", "#f5efe4", "#e7dfd2", "#fffaf0"])), f"translate({300+132*r*math.cos(a):.0f} {172+64*r*math.sin(a):.0f}) rotate({random.randint(0,180)})")
    s += path("M138 192q162 44 324 0c0 78-46 140-112 148v10h-100v-10c-66-8-112-70-112-148z", lin("b2", (0, "#3b3f9a"), (.32, "#8f8cf0"), (1, "#2a2c70"), y2=0, x2=1))
    s += trait("M138 192q162 44 324 0", "#c8c3ff", 7) + trait("M172 236c8 32 24 56 46 72", "#fff", 9, 'opacity=".4"')
    s += "".join(cer(x, y, 6, "#c8c3ff", 'opacity=".7"') for x, y in ((250, 262), (300, 268), (350, 262)))
    s += trait("M330 170L500 62", "#e2574b", 11) + trait("M344 186L522 92", "#e2574b", 11) + trait("M470 81L500 62M492 108L522 92", "#ffd08a", 11)
    return s + vapeur(240, 110, 80, .5) + vapeur(300, 100, 90, .55)

def oeufs():
    s = fond("#5a4630", "#2c2140", "#ffd880", "#6b5440")
    s += ombre(300, 342, 215, 24)
    oe = rad("oe", (0, "#fff6ea"), (.6, "#f0c8a0"), (1, "#bb8157"), cx=.36, cy=.28, r=.85)
    s += path("M100 262c0-68 38-132 82-132s82 64 82 132c0 46-36 76-82 76s-82-30-82-76z", oe) + ell(158, 190, 15, 28, "#fff", 'opacity=".55" transform="rotate(18 158 190)"')
    s += g(path("M-104 10c0-72 46-136 104-136S104-62 104 10c0 56-46 92-104 92S-104 66-104 10z", "#d9b68f", 'transform="translate(5 7)"') + path("M-104 10c0-72 46-136 104-136S104-62 104 10c0 56-46 92-104 92S-104 66-104 10z", "#fffdf8") + cer(0, 22, 55, rad("ja", (0, "#ffd75e"), (.7, "#ffab2e"), (1, "#ef8414"), cx=.4, cy=.35, r=.7)) + ell(-18, 4, 16, 9, "#fff", 'opacity=".65" transform="rotate(-25 -18 4)"'), "translate(376 226) rotate(14)")
    random.seed(8)
    for _ in range(26): s += cer(random.randint(270, 520), random.randint(338, 372), 2 + random.random() * 2, random.choice(["#fff", "#2a1d22", "#ffd9a0"]))
    return s

def prelaver():
    s = fond("#1b4a72", "#1a2350", "#8adcff", "#275a86")
    s += ombre(300, 350, 190, 24)
    ac = lin("ac", (0, "#6f7c9b"), (.28, "#f2f6ff"), (.55, "#b4c0da"), (1, "#525e7f"), y2=0, x2=1)
    s += trait("M448 200q66 0 56 58t-72 42", "#2a3147", 20)
    s += path("M142 170h316l-26 150q-4 28-34 28H202q-30 0-34-28z", ac) + ell(300, 170, 158, 34, "#4d5978") + ell(300, 172, 144, 27, "#7cc7f2")
    s += trait("M182 204l18 106", "#fff", 11, 'opacity=".75"')
    bu = rad("bu", (0, "#ffffff", .95), (.55, "#d5efff", .7), (1, "#8fcdf5", .75), cx=.35, cy=.3, r=.8)
    for x, y, r in ((190, 156, 25), (232, 138, 33), (286, 128, 40), (342, 134, 36), (394, 150, 29), (258, 164, 21), (318, 164, 23), (420, 166, 15), (246, 84, 15), (336, 62, 20), (392, 92, 11), (184, 98, 10), (296, 40, 8), (482, 120, 14), (118, 140, 12)):
        s += cer(x, y, r, bu) + ell(x - r * .35, y - r * .4, r * .22, r * .14, "#fff")
    for x, y, k in ((120, 230, 1), (500, 70, 1.2), (96, 76, .8)): s += g(path("M0-24Q3-3 24 0 3 3 0 24-3 3-24 0-3-3 0-24z", "#fff"), f"translate({x} {y}) scale({k})")
    return s

def turbo():
    s = fond("#5e4120", "#2a1c3c", "#ffb84d", "#5a3d33")
    for i, r in enumerate((178, 146, 114)): s += g(f'<circle r="{r}" fill="none" stroke="#ffd591" stroke-width="{9-2*i}" stroke-linecap="round" stroke-dasharray="{r*1.25} {r*.85}" opacity="{.35+.18*i}"/>', f"translate(300 200) rotate({i*50-20})")
    la = lin("la", (0, "#f7faff"), (.5, "#aebbd8"), (1, "#5d6a8c"))
    p = path("M8-20C58-40 112-34 150-2 108-8 58 2 14 22z", la) + trait("M24-18C64-32 108-26 140-6", "#fff", 4, 'opacity=".85"')
    s += ombre(300, 222, 130, 40, .4) + g("".join(g(p, f"rotate({a})") for a in (0, 90, 180, 270)), "translate(300 200) rotate(20)")
    s += cer(300, 200, 40, "#3a435e") + cer(300, 200, 31, rad("mo", (0, "#e9efff"), (1, "#73809f"), cx=.35, cy=.3, r=.8))
    s += path("M330 44l-74 128h50l-26 104 92-140h-54z", lin("ec", (0, "#fff0b8"), (1, "#ff9f2e")), 'stroke="#33203a" stroke-width="9" stroke-linejoin="round" paint-order="stroke"')
    return s

IMAGES = dict(petrir=petrir, vapeur=vapeur_, rissoler=rissoler, mixer=mixer, smoothie=smoothie, bouilloire=bouilloire, mijoter=mijoter,
              sous_vide=sousvide, fermenter=fermenter, riz=riz, oeufs=oeufs, prelavage=prelaver, turbo=turbo)

if __name__ == "__main__":
    SORTIE.mkdir(parents=True, exist_ok=True)
    for nom in sys.argv[1:] or IMAGES:
        defs.clear()
        corps = IMAGES[nom]()
        svg = ('<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="800" viewBox="0 0 600 400" style="display:block"><defs>' + "".join(defs) +
               '<filter id="flou" x="-50%" y="-150%" width="200%" height="400%"><feGaussianBlur stdDeviation="13"/></filter><filter id="doux" x="-150%" y="-50%" width="400%" height="200%"><feGaussianBlur stdDeviation="6"/></filter></defs>' + corps + "</svg>")
        with tempfile.TemporaryDirectory() as t:
            t = pathlib.Path(t); (t / "i.html").write_text('<body style="margin:0;overflow:hidden">' + svg)
            subprocess.run(["google-chrome", "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars", "--window-size=1200,800", f"--screenshot={t}/i.png", f"file://{t}/i.html"], check=True, capture_output=True, timeout=60)
            Image.open(t / "i.png").convert("RGB").crop((0, 0, 1200, 800)).resize((600, 400), Image.LANCZOS).save(SORTIE / f"prog_{nom}.webp", quality=86, method=6)
