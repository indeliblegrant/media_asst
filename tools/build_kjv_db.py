#!/usr/bin/env python3
"""Builds app/src/main/assets/kjv.db (verses table + FTS4 index) from a public domain KJV JSON.
Usage: python3 tools/build_kjv_db.py [path/to/en_kjv.json]
If no path is given, the JSON is downloaded from GitHub (thiagobodruk/bible)."""
import json, os, re, sqlite3, sys, urllib.request

URL = "https://raw.githubusercontent.com/thiagobodruk/bible/master/json/en_kjv.json"
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "kjv.db")

def load():
    if len(sys.argv) > 1:
        raw = open(sys.argv[1], "rb").read()
    else:
        raw = urllib.request.urlopen(URL, timeout=60).read()
    return json.loads(raw.decode("utf-8-sig"))

def clean(t):
    t = re.sub(r"\{[^}]*\}", "", t)          # drop {italic notes} if present
    return re.sub(r"\s+", " ", t).strip()

books = load()
assert len(books) == 66, f"expected 66 books, got {len(books)}"
os.makedirs(os.path.dirname(OUT), exist_ok=True)
if os.path.exists(OUT):
    os.remove(OUT)
db = sqlite3.connect(OUT)
db.execute("CREATE TABLE verses(id INTEGER PRIMARY KEY, book INTEGER NOT NULL, chapter INTEGER NOT NULL, verse INTEGER NOT NULL, text TEXT NOT NULL)")
n = 0
for bi, b in enumerate(books, start=1):          # book 1..66, canonical order
    for ci, ch in enumerate(b["chapters"], start=1):
        for vi, t in enumerate(ch, start=1):
            db.execute("INSERT INTO verses(book,chapter,verse,text) VALUES(?,?,?,?)", (bi, ci, vi, clean(t)))
            n += 1
db.execute("CREATE UNIQUE INDEX idx_ref ON verses(book,chapter,verse)")
db.execute('CREATE VIRTUAL TABLE verses_fts USING fts4(content="verses", text)')
db.execute("INSERT INTO verses_fts(verses_fts) VALUES('rebuild')")
db.commit()
db.execute("VACUUM")
db.close()
print(f"wrote {OUT}: {n} verses, {os.path.getsize(OUT)//1024} KB")
