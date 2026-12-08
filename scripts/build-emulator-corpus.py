#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# Build the public-domain emulator corpus. The words are from Alice's Adventures
# in Wonderland (Lewis Carroll, 1865), which is in the public domain. No DRM.
# Outputs are committed; CI checks emulator-corpus/checksums.txt and does not
# regenerate, so tool versions cannot change the bytes under test.
"""Write emulator-corpus/books and emulator-corpus/checksums.txt."""

from __future__ import annotations

import hashlib
import struct
import zipfile
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "emulator-corpus" / "books"
PARAGRAPH = (
    "Alice was beginning to get very tired of sitting by her sister on the bank, "
    "and of having nothing to do. Once or twice she had peeped into the book her "
    "sister was reading, but it had no pictures or conversations in it. "
    "And what is the use of a book, thought Alice, without pictures or conversations? "
    "So she was considering in her own mind whether the pleasure of making a daisy-chain "
    "would be worth the trouble of getting up and picking the daisies, when suddenly "
    "a White Rabbit with pink eyes ran close by her. "
    "There was nothing so very remarkable in that, nor did Alice think it so very much "
    "out of the way to hear the Rabbit say to itself, Oh dear! I shall be late! "
    "When the Rabbit actually took a watch out of its waistcoat-pocket, and looked at it, "
    "and then hurried on, Alice started to her feet. "
    "The rabbit-hole went straight on like a tunnel for some way, and then dipped suddenly down."
)
# Repeated so a paged screen cannot hold the chapter. Still a few kilobytes.
TEXT = " ".join([PARAGRAPH] * 6)


def epub(path: Path, version: str, title: str) -> None:
    opf = f"""<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="{version}" unique-identifier="id">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="id">public-domain-alice</dc:identifier>
    <dc:title>{title}</dc:title>
    <dc:language>en</dc:language>
    <dc:creator>Lewis Carroll</dc:creator>
    <dc:rights>Public domain</dc:rights>
  </metadata>
  <manifest>
    <item id="chap" href="chapter.xhtml" media-type="application/xhtml+xml"/>
    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
  </manifest>
  <spine toc="ncx"><itemref idref="chap"/></spine>
</package>
"""
    xhtml = (
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
        f"<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>{title}</title></head>"
        f"<body><h1>{title}</h1><p>{TEXT}</p></body></html>"
    )
    ncx = f"""<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <head><meta name="dtb:uid" content="public-domain-alice"/></head>
  <docTitle><text>{title}</text></docTitle>
  <navMap><navPoint id="c" playOrder="1"><navLabel><text>{title}</text></navLabel>
    <content src="chapter.xhtml"/></navPoint></navMap>
</ncx>
"""
    container = """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>
"""
    with zipfile.ZipFile(path, "w") as z:
        info = zipfile.ZipInfo("mimetype")
        info.compress_type = zipfile.ZIP_STORED
        z.writestr(info, "application/epub+zip")
        z.writestr("META-INF/container.xml", container)
        z.writestr("OEBPS/content.opf", opf)
        z.writestr("OEBPS/chapter.xhtml", xhtml)
        z.writestr("OEBPS/toc.ncx", ncx)


def docx(path: Path) -> None:
    document = (
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
        f"<w:body><w:p><w:r><w:t>{TEXT}</w:t></w:r></w:p></w:body></w:document>"
    )
    types = """<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>
"""
    rels = """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>
"""
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("[Content_Types].xml", types)
        z.writestr("_rels/.rels", rels)
        z.writestr("word/document.xml", document)


def xps(path: Path) -> None:
    types = """<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="fdseq" ContentType="application/vnd.ms-package.xps-fixeddocumentsequence+xml"/>
  <Default Extension="fdoc" ContentType="application/vnd.ms-package.xps-fixeddocument+xml"/>
  <Default Extension="fpage" ContentType="application/vnd.ms-package.xps-fixedpage+xml"/>
</Types>
"""
    fdseq = """<?xml version="1.0" encoding="UTF-8"?>
<FixedDocumentSequence xmlns="http://schemas.microsoft.com/xps/2005/06">
  <DocumentReference Source="Documents/1/FixedDoc.fdoc"/>
</FixedDocumentSequence>
"""
    fdoc = """<?xml version="1.0" encoding="UTF-8"?>
<FixedDocument xmlns="http://schemas.microsoft.com/xps/2005/06">
  <PageContent Source="Pages/1.fpage"/>
</FixedDocument>
"""
    fpage = (
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
        "<FixedPage Width=\"612\" Height=\"792\" xmlns=\"http://schemas.microsoft.com/xps/2005/06\" "
        "xml:lang=\"en\">"
        f"<Glyphs UnicodeString=\"{TEXT[:900]}\" "
        "OriginX=\"72\" OriginY=\"100\" FontRenderingEmSize=\"16\" "
        "Fill=\"#000000\" FontUri=\"/Fonts/Times.ttf\"/>"
        "</FixedPage>"
    )
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("[Content_Types].xml", types)
        z.writestr("FixedDocumentSequence.fdseq", fdseq)
        z.writestr("Documents/1/FixedDoc.fdoc", fdoc)
        z.writestr("Documents/1/Pages/1.fpage", fpage)


def pdf_text(path: Path) -> None:
    lines = [
        "Alice was beginning to get very tired of sitting by her sister.",
        "Once or twice she peeped into the book her sister was reading.",
        "What is the use of a book without pictures or conversations?",
        "A White Rabbit with pink eyes ran close by her.",
        "The rabbit-hole went straight on like a tunnel for some way.",
        "Down the rabbit-hole Alice fell, past cupboards and maps.",
    ]
    body = ["BT /F1 12 Tf 72 740 Td 16 TL"]
    for i, line in enumerate(lines):
        safe = line.replace("(", "").replace(")", "")
        if i:
            body.append("T*")
        body.append(f"({safe}) Tj")
    body.append("ET")
    stream = "\n".join(body) + "\n"
    objects = [
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
        f"<< /Length {len(stream)} >>\nstream\n{stream}endstream",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    write_pdf(path, objects)


def readable_bitmap(text: str):
    from PIL import Image, ImageDraw, ImageFont

    # tessdata_fast misses the old 10px bitmap. A 96px face is large enough to decode.
    image = Image.new("L", (1600, 400), 255)
    font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 96)
    ImageDraw.Draw(image).text((48, 140), text, fill=0, font=font)
    return image


def pdf_image(path: Path, text_layer: bool) -> None:
    image = readable_bitmap("Alice tunnel")
    raw = image.tobytes()
    compressed = zlib.compress(raw)
    stream_img = compressed
    objects = []
    # built after we know ids
    content = "q 500 0 0 125 56 520 cm /Im1 Do Q\n"
    if text_layer:
        content += "BT /F1 12 Tf 72 620 Td (Alice tunnel) Tj ET\n"
    objects_spec = {
        "img": stream_img,
        "content": content,
        "text": text_layer,
        "w": image.width,
        "h": image.height,
    }
    write_image_pdf(path, objects_spec)


def write_image_pdf(path: Path, spec: dict) -> None:
    img = spec["img"]
    content = spec["content"]
    w, h = spec["w"], spec["h"]
    font = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>" if spec["text"] else None
    resources = "<< /XObject << /Im1 4 0 R >>"
    if font:
        resources += " /Font << /F1 6 0 R >>"
    resources += " >>"
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
        f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 5 0 R /Resources {resources} >>".encode(),
        f"<< /Type /XObject /Subtype /Image /Width {w} /Height {h} /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode /Length {len(img)} >>\nstream\n".encode()
        + img
        + b"\nendstream",
        f"<< /Length {len(content)} >>\nstream\n{content}endstream".encode(),
    ]
    if font:
        objects.append(font.encode())
    write_pdf_mixed(path, objects)


def write_pdf(path: Path, objects: list[str]) -> None:
    write_pdf_mixed(path, [o.encode("latin1") for o in objects])


def write_pdf_mixed(path: Path, objects: list[bytes]) -> None:
    out = bytearray(b"%PDF-1.4\n")
    offsets = []
    for i, body in enumerate(objects, start=1):
        offsets.append(len(out))
        out += f"{i} 0 obj\n".encode()
        out += body
        if not body.endswith(b"\n"):
            out += b"\n"
        out += b"endobj\n"
    xref = len(out)
    out += f"xref\n0 {len(objects)+1}\n".encode()
    out += b"0000000000 65535 f \n"
    for offset in offsets:
        out += f"{offset:010d} 00000 n \n".encode()
    out += f"trailer << /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    path.write_bytes(out)


def jpeg(path: Path) -> None:
    readable_bitmap("Alice scan").save(path, format="JPEG", quality=90)


def djvu(path: Path, jpeg_path: Path) -> None:
    import subprocess

    pbm = path.with_suffix(".pbm")
    from PIL import Image

    Image.open(jpeg_path).convert("1").save(pbm)
    subprocess.check_call(["cjb2", "-dpi", "72", str(pbm), str(path)])
    pbm.unlink(missing_ok=True)


def crc32(data: bytes) -> int:
    return zlib.crc32(data) & 0xFFFFFFFF


def stored_rar(name: str, data: bytes) -> bytes:
    name_b = name.encode("ascii")
    archive = bytearray(13)
    archive[2] = 0x73
    archive[5] = 13
    write_head_crc(archive)
    header = bytearray(32 + len(name_b))
    header[2] = 0x74
    header[5] = len(header) & 0xFF
    header[6] = (len(header) >> 8) & 0xFF
    put32le(header, 7, len(data))
    put32le(header, 11, len(data))
    put32le(header, 16, crc32(data))
    header[24] = 20
    header[25] = 0x30
    header[26] = len(name_b) & 0xFF
    header[27] = (len(name_b) >> 8) & 0xFF
    header[32:] = name_b
    write_head_crc(header)
    end = bytearray(7)
    end[2] = 0x7B
    end[5] = 7
    write_head_crc(end)
    sig = bytes([0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00])
    return sig + bytes(archive) + bytes(header) + data + bytes(end)


def put32le(buf: bytearray, offset: int, value: int) -> None:
    buf[offset] = value & 0xFF
    buf[offset + 1] = (value >> 8) & 0xFF
    buf[offset + 2] = (value >> 16) & 0xFF
    buf[offset + 3] = (value >> 24) & 0xFF


def write_head_crc(header: bytearray) -> None:
    crc = crc32(header[2:]) & 0xFFFF
    header[0] = crc & 0xFF
    header[1] = (crc >> 8) & 0xFF


def palm_mobi(text: str, mobi_type: int, title: bytes = b"Alice") -> bytes:
    body = text.encode("utf-8")
    header = bytearray(32)
    header[0] = 0
    header[1] = 1  # compression none
    struct.pack_into(">I", header, 4, len(body))
    struct.pack_into(">H", header, 8, 1)  # one text record
    struct.pack_into(">H", header, 10, 4096)
    header[16:20] = b"MOBI"
    struct.pack_into(">I", header, 20, 16)
    struct.pack_into(">I", header, 24, mobi_type)
    struct.pack_into(">I", header, 28, 65001)
    name = title[:31]
    db = bytearray(32)
    db[: len(name)] = name
    db += b"\0" * (32 - len(db))
    # attributes, version, timestamps, appinfo, sortinfo
    db += struct.pack(">H", 0)  # attributes
    db += struct.pack(">H", 0)  # version
    db += b"\0" * 16  # created, modified, backup, modnum
    db += b"\0" * 8  # appinfo, sortinfo
    db += b"BOOKMOBI"
    db += b"\0" * 8  # unique seed, next record
    db += struct.pack(">H", 2)
    rec0 = 78 + 16
    rec1 = rec0 + len(header)
    db += struct.pack(">I", rec0) + b"\0\0\0\0"
    db += struct.pack(">I", rec1) + b"\0\0\0\0"
    assert len(db) == rec0
    return bytes(db) + bytes(header) + body


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    epub(OUT / "alice-epub2.epub", "2.0", "Alice EPUB2")
    epub(OUT / "alice-epub3.epub", "3.0", "Alice EPUB3")
    (OUT / "alice-html.html").write_text(
        "<!DOCTYPE html><html><head><title>Alice HTML</title></head>"
        f"<body><h1>Alice HTML</h1><p>{TEXT}</p></body></html>\n",
        encoding="utf-8",
    )
    (OUT / "alice-txt.txt").write_text(TEXT + "\n", encoding="utf-8")
    (OUT / "alice-md.md").write_text("# Alice Markdown\n\n" + TEXT + "\n", encoding="utf-8")
    (OUT / "alice-rtf.rtf").write_text("{\\rtf1\\ansi " + TEXT.replace("\n", " ") + "}", encoding="ascii")
    (OUT / "alice-fb2.fb2").write_text(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
        "<FictionBook xmlns=\"http://www.gribuser.ru/xml/fictionbook/2.0\">"
        "<description><title-info><book-title>Alice FB2</book-title>"
        "<author><first-name>Lewis</first-name><last-name>Carroll</last-name></author>"
        "<lang>en</lang></title-info></description>"
        f"<body><section><title><p>Alice FB2</p></title><p>{TEXT}</p></section></body>"
        "</FictionBook>\n",
        encoding="utf-8",
    )
    docx(OUT / "alice-docx.docx")
    xps(OUT / "alice-xps.xps")
    pdf_text(OUT / "alice-text.pdf")
    pdf_image(OUT / "alice-scan-text.pdf", text_layer=True)
    pdf_image(OUT / "alice-image-only.pdf", text_layer=False)
    jpeg(OUT / "alice-scan.jpg")
    djvu(OUT / "alice-djvu.djvu", OUT / "alice-scan.jpg")
    (OUT / "alice-mobi.mobi").write_bytes(palm_mobi(TEXT, 2, b"Alice MOBI"))
    (OUT / "alice-azw3.azw3").write_bytes(palm_mobi(TEXT, 2, b"Alice AZW3"))
    with zipfile.ZipFile(OUT / "alice-cbz.cbz", "w") as z:
        z.write(OUT / "alice-scan.jpg", "page.jpg")
    (OUT / "alice-cbr.cbr").write_bytes(stored_rar("page.jpg", (OUT / "alice-scan.jpg").read_bytes()))
    lines = []
    for path in sorted(OUT.iterdir()):
        if path.is_file():
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            lines.append(f"{digest}  {path.name}")
    checksums = ROOT / "emulator-corpus" / "checksums.txt"
    checksums.write_text("\n".join(lines) + "\n", encoding="utf-8")
    note = ROOT / "emulator-corpus" / "CORPUS.txt"
    note.write_text(
        "Public-domain emulator fixtures.\n"
        "The prose is from Alice's Adventures in Wonderland by Lewis Carroll (1865),\n"
        "which is in the public domain. These files were generated for this repository.\n"
        "There is no DRM. checksums.txt is the sha256 of each file.\n",
        encoding="utf-8",
    )
    print(f"wrote {len(lines)} files")


if __name__ == "__main__":
    main()
