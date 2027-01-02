"""Create a sparse 20 GiB ZIP64 test archive with correct CRCs for the zero runs."""
import ctypes
import ctypes.util
import pathlib
import struct
import zlib

GIB = 1024 ** 3


def zeros_crc(size):
    combine = ctypes.CDLL(ctypes.util.find_library("z")).crc32_combine64
    combine.argtypes = [ctypes.c_ulong, ctypes.c_ulong, ctypes.c_longlong]
    combine.restype = ctypes.c_ulong
    block, crc, result = 1, zlib.crc32(b"\0"), 0
    while size:
        if size & 1:
            result = combine(result, crc, block)
        crc = combine(crc, crc, block)
        block *= 2
        size >>= 1
    return result


def create(output, late=()):
    """`late` are names and contents of further entries behind the large ones."""
    members = [(b"events.log", 5 * GIB, b"END-OF-LOG\n"), (b"pad.bin", 0, b"")]
    members += [(name, len(data), data) for name, data in late]
    # Local headers and central records, all carrying ZIP64 size fields.
    overhead = sum(30 + 20 + 46 + 28 + 2 * len(name) for name, _, _ in members) + 98
    overhead += sum(size for _, size, _ in members[2:])
    central = bytearray()
    with output.open("xb") as f:
        for name, size, tail in members:
            size = size or (15 * GIB - overhead)
            offset = f.tell()
            crc = zlib.crc32(tail, zeros_crc(size - len(tail)))
            common = struct.pack("<5H3I H", 45, 0, 0, 0, 33, crc, 0xffffffff, 0xffffffff, len(name))
            f.write(b"PK\x03\x04" + common + struct.pack("<H", 20) + name)
            f.write(struct.pack("<HHQQ", 1, 16, size, size))
            f.seek(size - len(tail), 1)
            f.write(tail)
            central += struct.pack("<IH", 0x02014b50, 45) + common
            central += struct.pack("<4HII", 28, 0, 0, 0, 0, 0xffffffff) + name
            central += struct.pack("<HHQQQ", 1, 24, size, size, offset)
        start = f.tell()
        f.write(central)
        end = f.tell()
        f.write(struct.pack("<IQHHII4Q", 0x06064b50, 44, 45, 45, 0, 0, len(members), len(members), len(central), start))
        f.write(struct.pack("<IIQI", 0x07064b50, 0, end, 1))
        f.write(struct.pack("<I4H2IH", 0x06054b50, 0, 0, len(members), len(members), len(central), 0xffffffff, 0))
        assert f.tell() == 20 * GIB


if __name__ == "__main__":
    create(pathlib.Path("Big.zip"))
