"""Creates the files that the servers share. The large ones are sparse and take no room.

Places.bin  6 GiB, says at some places where they are: see `places`
Big.zip     20 GiB, with entries that start behind 4 GiB: late.txt and Film.mp4
Library.zip 512 MiB, small files and a large one
Film.mp4    5 GiB, one minute of video. Its second half and its index stand behind 4 GiB
Short.mp4   the same minute without the gap
Many        200,000 files with long names
"""
import os
import pathlib
import shutil
import struct
import subprocess

import create_big_zip
import create_zip_fixture

GIB = 1 << 30
NESTED = {b"moov", b"trak", b"mdia", b"minf", b"stbl"}


def places(output):
    """Lines of 20 bytes such as `at 0000000100000000`, also on both sides of 2 and 4 GiB."""
    size = 6 * GIB
    with output.open("xb") as f:
        f.truncate(size)
        for at in (0, 2 * GIB - 20, 2 * GIB, 4 * GIB - 20, 4 * GIB, 5 * GIB, size - 20):
            f.seek(at)
            f.write(b"at %016x\n" % at)


def boxes(data):
    at = 0
    while at < len(data):
        size, kind = struct.unpack(">I4s", data[at:at + 8])
        assert size >= 8
        yield kind, data[at + 8:at + size], at
        at += size


def box(kind, body):
    return struct.pack(">I4s", len(body) + 8, kind) + body


def stretch(source, output, gap):
    """Puts `gap` bytes of nothing into the middle of the pictures and sound of an MP4 file."""
    data = source.read_bytes()
    parts = {kind: (body, at) for kind, body, at in boxes(data)}
    media, start = parts[b"mdat"]
    start += 8
    chunks = []

    def change(kind, body, move):
        if kind in NESTED:
            return box(kind, b"".join(change(k, b, move) for k, b, _ in boxes(body)))
        if kind != b"stco":
            return box(kind, body)
        count = struct.unpack(">I", body[4:8])[0]
        offsets = struct.unpack(f">{count}I", body[8:])
        chunks.extend(offsets)
        return box(b"co64", body[:8] + struct.pack(f">{count}Q", *map(move, offsets)))

    change(b"moov", parts[b"moov"][0], int)
    middle = min(chunks, key=lambda at: abs(at - start - len(media) // 2))
    head = box(b"ftyp", parts[b"ftyp"][0])
    shift = len(head) + 16 - start
    with output.open("xb") as f:
        f.write(head + struct.pack(">I4sQ", 1, b"mdat", 16 + len(media) + gap))
        f.write(media[:middle - start])
        f.seek(gap, os.SEEK_CUR)
        f.write(media[middle - start:])
        f.write(change(b"moov", parts[b"moov"][0],
                       lambda at: at + shift + (gap if at >= middle else 0)))


def main():
    film = pathlib.Path("/servers/film.mp4")
    storage = pathlib.Path("/srv/storage")
    storage.mkdir()
    places(storage / "Places.bin")
    shutil.copy(film, storage / "Short.mp4")
    stretch(film, storage / "Film.mp4", 5 * GIB)
    create_big_zip.create(storage / "Big.zip", ((b"late.txt", b"Starts behind 4 GiB.\n"),
                                                (b"Film.mp4", film.read_bytes())))
    create_zip_fixture.create(storage / "Library.zip")
    subprocess.run(["fallocate", "--dig-holes", storage / "Library.zip"], check=True)
    basic = pathlib.Path("/srv/basic")
    basic.mkdir()
    (basic / "Example.txt").write_text("Ferro Commander")
    os.link(storage / "Library.zip", basic / "Library.zip")
    many = storage / "Many"
    many.mkdir()
    (many / "first").touch()
    for i in range(1, 200_000):
        os.link(many / "first", many / f"{'long name ' * 18}{i}")
    for path in (storage, *storage.iterdir()):
        os.chown(path, 1000, 1000)
        path.chmod(0o777 if path.is_dir() else 0o644)


if __name__ == "__main__":
    main()
