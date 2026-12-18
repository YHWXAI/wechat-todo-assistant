"""HDP1 uses byte ranges of identical compressed entries. Never re-sign the APK."""
import gzip
import io
import struct
import zipfile


def entries(raw):
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        for entry in archive.infolist():
            if entry.compress_size < 4096:
                continue
            name, extra = struct.unpack_from('<HH', raw, entry.header_offset + 26)
            yield entry.filename, (entry.header_offset + 30 + name + extra, entry.compress_size)


def encode(base, target):
    previous = dict(entries(base))
    matches = []
    for name, (start, length) in entries(target):
        offset, old_length = previous.get(name, (0, 0))
        if length == old_length and base[offset:offset+length] == target[start:start+length]:
            matches.append((start, offset, length))
    if not matches:
        return None
    copies = sorted(sorted(matches, key=lambda x: -x[2])[:512])
    stream = bytearray(struct.pack('>4sI', b'HDP1', len(copies)))
    pos = 0
    for start, offset, length in copies:
        stream.extend(struct.pack('>III', start - pos, offset, length))
        stream.extend(target[pos:start])
        pos = start + length
    stream.extend(target[pos:])
    patch = gzip.compress(bytes(stream), compresslevel=6, mtime=0)
    if len(patch) >= len(target):
        return None
    if rebuild(base, patch, len(target)) != target:
        raise ValueError('Delta does not reproduce the signed APK')
    return patch


def rebuild(base, patch, size):
    out = bytearray()
    with gzip.GzipFile(fileobj=io.BytesIO(patch)) as data:
        magic, count = struct.unpack('>4sI', data.read(8))
        if magic != b'HDP1' or not 1 <= count <= 512:
            raise ValueError('Bad delta header')
        for _ in range(count):
            literal, offset, length = struct.unpack('>III', data.read(12))
            if not length or offset + length > len(base) or literal + length > size - len(out):
                raise ValueError('Bad delta range')
            out.extend(data.read(literal))
            out.extend(base[offset:offset + length])
        out.extend(data.read(size - len(out) + 1))
        if len(out) != size:
            raise ValueError('Bad delta size')
    return bytes(out)
