"""Create the isolated Samba fixture for RemoteZipTest in the current directory."""
import pathlib
import struct
import zipfile
import zlib


def chunk(tag, data):
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))


def create(output):
    image = (
        b'\x89PNG\r\n\x1a\n'
        + chunk(b'IHDR', struct.pack('>IIBBBBB', 64, 48, 8, 2, 0, 0, 0))
        + chunk(b'IDAT', zlib.compress((b'\0' + b'\x15\xa2\x86' * 64) * 48))
        + chunk(b'IEND', b'')
    )
    with zipfile.ZipFile(output, "x", allowZip64=True) as archive:
        archive.writestr("Samples/Tiny.txt", "Hello from the Samba ZIP.\n小檔案按需讀取。",
                         compress_type=zipfile.ZIP_DEFLATED)
        archive.writestr("Samples/Picture.png", image, compress_type=zipfile.ZIP_DEFLATED)
        archive.writestr("Samples/Binary.bin", bytes(range(256)) * 32)
        archive.writestr("Music/", b"")
        with archive.open("Media/Huge.bin", "w") as target:
            block = bytes(1024 * 1024)
            for _ in range(512):
                target.write(block)


if __name__ == "__main__":
    path = pathlib.Path("Library.zip")
    create(path)
    print(path.stat().st_size)
