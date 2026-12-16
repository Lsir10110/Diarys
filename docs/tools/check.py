"""Executable contract examples for synthetic data only. Python 3.10+ standard library."""
import datetime as dt
import hashlib
import io
import json
import re
import sqlite3
import struct
import sys
import uuid
import zipfile
import zlib
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
SQL = ROOT / "sql"
FIX = ROOT / "fixtures"
TABLES = ("book", "asset", "document", "document_tag", "document_image", "anchor")
ORDER = ("id", "sha256", "CASE kind WHEN 'ENTRY' THEN 0 WHEN 'DRAFT' THEN 1 ELSE 2 END,id",
         "document_id,tag", "document_id,position", "book_id,kind")
Q = {name: sql.strip() for name, sql in re.findall(
    r"^-- name: (\w+)\n(.*?)(?=^-- name: |\Z)", (SQL / "queries.sql").read_text("utf8"), re.M | re.S)}
NOW = 1797336000000
def uid(n):
    return "00000000-0000-4000-8000-%012d" % n

def require(ok, detail):
    if not ok:
        raise ValueError(detail)

def database():
    db = sqlite3.connect(":memory:")
    db.row_factory = sqlite3.Row
    db.executescript((SQL / "schema-v1.sql").read_text("utf8"))
    require(db.execute("PRAGMA foreign_keys").fetchone()[0] == 1, "FK off")
    return db

def audit(db):
    require(not db.execute("PRAGMA foreign_key_check").fetchall(), "FK")
    require(db.execute("PRAGMA integrity_check").fetchone()[0] == "ok", "integrity")
    errors = db.execute((SQL / "audit.sql").read_text("utf8")).fetchall()
    require(not errors, str([tuple(x) for x in errors]))
    for d in db.execute("SELECT * FROM document"):
        dt.date.fromisoformat(d["diary_date"])
        require(len(d["body"].encode("utf-16-le")) <= 100000, "body")
        require(str(uuid.UUID(d["id"])) == d["id"], "uuid")
    for a in db.execute("""SELECT a.offset16,d.body FROM anchor a JOIN document d
            ON a.book_id=d.book_id AND a.ordinal=d.ordinal WHERE a.block=0"""):
        buf = a["body"].encode("utf-16-le")
        require(a["offset16"] * 2 <= len(buf), "anchor length")
        buf[:a["offset16"]*2].decode("utf-16-le")

def chunk(name, buf):
    return struct.pack(">I", len(buf))+name+buf+struct.pack(">I", zlib.crc32(name+buf))

def image():
    header = struct.pack(">2I5B", 32, 32, 8, 2, 0, 0, 0)
    body = b"".join(b"\0"+bytes((42+i, 110+i, 90))*32 for i in range(32))
    return (b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",header)+chunk(b"IDAT",zlib.compress(body))
            +chunk(b"IEND",b""))

def sha(data):
    return hashlib.sha256(data).hexdigest()

def seed(db):
    png = image()
    h = sha(png)
    with db:
        db.execute("INSERT INTO asset VALUES (?,?,?,?,?)",(h,"image/png",len(png),32,32))
        db.execute("INSERT INTO book VALUES (?,?,?,?)",(uid(10),"十二月","CLOTH",NOW))
        for i,title,body in [(1,"江边散步","渡口 🌊\n第二行写下 100% 的心情。"),
                             (2,"","同一分钟的另一篇日记。"),(3,"回收站","可恢复。"),
                             (4,"修改中","原文仍然可读。"),(5,"","新草稿")]:
            db.execute("""INSERT INTO document(id,kind,diary_date,minute,zone_id,title,body,
              mood,place,favorite,created_ms,updated_ms,revision,deleted_ms,draft_of,base_revision)
              VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
              (uid(i),"DRAFT" if i>3 else "ENTRY","2026-12-15",600,"Asia/Shanghai",title,body,
               "CALM","杭州",int(i==1),NOW,NOW,1,NOW if i==3 else None,
               uid(2) if i==4 else None,1 if i==4 else None))
        db.execute("INSERT INTO document_tag VALUES (?,?)",(uid(1),"散步"))
        db.execute("INSERT INTO document_image VALUES (?,?,?)",(uid(1),0,h))
        args = dict(id=uid(1),chapterId=uid(6),bookId=uid(10),rev=1,ordinal=0,now=NOW)
        for q in ("chapter","copyTags","copyImages"):
            require(db.execute(Q[q],args).rowcount==1,q)
        for kind,block,offset in (("PROGRESS",0,5),("BOOKMARK",1,0)):
            db.execute("INSERT INTO anchor VALUES (?,?,?,?,?,?)",(uid(10),kind,0,block,offset,NOW))
    return {h:png}

def dump(db):
    return {t:[dict(x) for x in db.execute(f"SELECT * FROM {t} ORDER BY {order}")]
            for t,order in zip(TABLES,ORDER)}

def encode(obj):
    return json.dumps(obj,ensure_ascii=False,separators=(",",":")).encode("utf8")

def pack(db, media, bad=""):
    data = dump(db)
    if bad=="broken-ref":
        data["document_image"][0]["document_id"] = uid(99)
    records = b"".join(encode({"table":t,"row":row})+b"\n" for t in TABLES for row in data[t])
    manifest = {"format":"local-diary","version":2 if bad=="future" else 1,
                "exported_ms":NOW,"counts":{t:len(data[t]) for t in TABLES},
                "records_bytes":len(records),"records_sha256":sha(records)}
    out = io.BytesIO()
    with zipfile.ZipFile(out,"w",compression=zipfile.ZIP_STORED) as z:
        def add(name,b):
            z.writestr(zipfile.ZipInfo(name,(2026,12,15,12,0,0)),b)
        add("manifest.json",encode(manifest))
        add("records.ndjson",records+(b"\n" if bad=="hash" else b""))
        for h,buf in sorted(media.items()):
            add("assets/"+h,buf)
    return out.getvalue()

def restore(raw,db):
    # Reference smoke test, deliberately limited to the bundled small trusted fixtures.
    require(not any(dump(db).values()),"NOT_EMPTY")
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        m=json.loads(z.read("manifest.json"))
        require(m["format"]=="local-diary" and m["version"]==1,"FORMAT")
        records=z.read("records.ndjson")
        require(len(records)==m["records_bytes"] and sha(records)==m["records_sha256"],"HASH")
        with db:
            for line in records.split(b"\n")[:-1]:
                obj=json.loads(line)
                t=obj["table"]
                require(t in TABLES,"table")
                columns=[row[1] for row in db.execute(f"PRAGMA table_info({t})")]
                require(set(columns)==set(obj["row"]),"columns")
                db.execute(f"INSERT INTO {t} VALUES ("+",".join("?" for _ in columns)+")",
                           [obj["row"][col] for col in columns])
            data=dump(db)
            require({t:len(rows) for t,rows in data.items()}==m["counts"],"counts")
            blobs={}
            for a in data["asset"]:
                buf=z.read("assets/"+a["sha256"])
                require(sha(buf)==a["sha256"] and len(buf)==a["bytes"],"asset")
                blobs[a["sha256"]]=buf
            require(z.namelist()==["manifest.json","records.ndjson"]+["assets/"+h for h in blobs],"names")
            audit(db)
    return blobs

def run():
    for xml in (ROOT/"android").rglob("*.xml"):
        ElementTree.parse(xml)
    db=database()
    media=seed(db)
    audit(db)
    if sys.argv[1:]==["--fixtures"]:
        for typ in ("","future","hash","broken-ref"):
            (FIX/((typ or "valid")+"-v1.zip")).write_bytes(pack(db,media,typ))
    valid=(FIX/"valid-v1.zip").read_bytes()
    clean=database()
    restored=restore(valid,clean)
    # The zlib version may encode the synthetic PNG differently across platforms.
    # Use the fixture asset as the byte-for-byte reference for the second export.
    expected=dump(db)
    actual=dump(clean)
    h,buf=next(iter(restored.items()))
    require(buf.startswith(b"\x89PNG\r\n\x1a\n") and len(restored)==1,"fixture media")
    expected["asset"][0].update(sha256=h,bytes=len(buf))
    for item in expected["document_image"]:
        item["sha256"]=h
    require(actual==expected,"round trip")
    with zipfile.ZipFile(io.BytesIO(valid)) as original, zipfile.ZipFile(io.BytesIO(pack(clean,restored))) as again:
        require(original.namelist()==again.namelist() and
                all(original.read(n)==again.read(n) for n in original.namelist()),"deterministic export")
    print("PASS 1/5 | DDL, XML, integrity, valid ZIP, exact round trip")
    for name,reason in (("future","FORMAT"),("hash","HASH"),("broken-ref","FOREIGN KEY"),("valid","NOT_EMPTY")):
        test=db if name=="valid" else database()
        before=dump(test)
        try:
            restore((FIX/(name+"-v1.zip")).read_bytes(),test)
        except (ValueError,sqlite3.IntegrityError) as err:
            require(reason in str(err),str(err))
        else:
            raise AssertionError(name)
        require(dump(test)==before,"rollback")
    print("PASS 2/5 | future format, bad hash, broken FK, non-empty target rejected")
    def runq(name,**kw):
        return db.execute(Q[name],kw)
    first=runq("timeline",beforeDate=None,beforeMinute=None,beforeId=None).fetchall()
    require([x["id"] for x in first]==[uid(2),uid(1)],"sort/filter")
    second=runq("timeline",beforeDate="2026-12-15",beforeMinute=600,beforeId=uid(2)).fetchall()
    require(len(second)==1 and second[0]["id"]==uid(1),"cursor")
    require(runq("month",lo="2026-12-01",hi="2027-01-01").fetchone()["total"]==2,"month")
    for term in ("渡口","100%","散步","杭州"):
        rows=runq("search",q=term,onlyFav=1,tag="散步",mood="CALM",skip=0,day="2026-12-15",place="杭州").fetchall()
        require(len(rows)==1 and rows[0]["id"]==uid(1),"search")
    print("PASS 3/5 | timeline, cursor, month, search, tags, favorite")
    require(runq("trash",id=uid(2),rev=1,now=NOW).rowcount==0,"draft guard")
    p=dict(id=uid(2),date="2026-12-15",minute=600,zone="Asia/Shanghai",
           title="修改中",body="原文仍然可读。",mood="CALM",place="杭州",now=NOW,rev=1)
    with db:
        require(runq("applyDraft",**p).rowcount==1,"apply")
        db.execute("DELETE FROM document WHERE id=?",(uid(4),))
    require(runq("applyDraft",**p).rowcount==0,"stale update")
    for q,rev in (("trash",1),("restore",2),("trash",3),("purge",4)):
        require(runq(q,rev=rev,id=uid(1),now=NOW).rowcount==1,q)
        versions = runq("trashVersions",sourceId=uid(1)).fetchall()
        copies = runq("retainedBooks",sourceId=uid(1)).fetchall()
        if q == "trash":
            require([tuple(row) for row in versions] == [(uid(1),rev+1)],"trash version")
            require(len(copies)==1 and copies[0]["id"]==uid(10) and
                    copies[0]["copies"]==1 and copies[0]["firstChapter"]==1,"retained book")
        else:
            require(not versions and not copies,"no longer in trash")
    require(db.execute("SELECT body FROM document WHERE id=?",(uid(6),)).fetchone()[0].startswith("渡口"),"snapshot")
    require(not runq("orphanAssets").fetchall(),"asset retained")
    print("PASS 4/5 | draft guard, stale revision, trash, restore, snapshot isolation")
    db.execute("DELETE FROM book WHERE id=?",(uid(10),))
    require(len(runq("orphanAssets").fetchall())==1 and not dump(db)["anchor"],"GC, anchor cascade")
    audit(db)
    print("PASS 5/5 | cascade, final reference release, audit | SQLite",sqlite3.sqlite_version)
if __name__=="__main__":
    run()
