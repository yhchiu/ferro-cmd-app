package dev.ferro.commander.core

import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class PictureLimitsTest {
    @Test fun dimensionsAndSamplingUseLongArithmetic() {
        assertThrows(StorageError::class.java) { sampleSize(Int.MAX_VALUE, 5, 1600) }
        assertThrows(StorageError::class.java) { sampleSize(32768, 32768, 240) }
        assertEquals(8, sampleSize(10000, 10000, 1600))
        assertEquals(64, sampleSize(10000, 10000, 240))
        assertEquals(8, sampleSize(10000, 10000, Int.MAX_VALUE))
        assertEquals(1, sampleSize(120, 90, 240))
    }

    @Test fun refusesForgedMetadataSizesAndLimitsInput() {
        val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 127, -1, -1, -1) + "eXIf".toByteArray()
        val webp = "RIFFxxxxWEBPEXIF".toByteArray() + ByteArray(4) { -1 }
        for (bytes in listOf(png, webp)) assertNull(bytes.inputStream().exifSegment(bytes.size.toLong()))
        val endless = object : InputStream() {
            var count = 0
            override fun read(): Int { count++; return 0 }
        }
        assertNull(endless.exifSegment(Long.MAX_VALUE))
        assertEquals(METADATA_LIMIT, endless.count)
    }

    @Test fun forgedTiffCountsAndPointersAreRejectedWithoutAllocatingTheField() {
        val header = "Exif\u0000\u0000II*\u0000".toByteArray() + byteArrayOf(8, 0, 0, 0)
        val date = header + byteArrayOf(1, 0, 0x32, 1, 2, 0)
        val large = byteArrayOf(-1, -1, -1, 0x7f)
        val small = byteArrayOf(20, 0, 0, 0)
        assertNull(photoFields(date + large + small))
        assertNull(photoFields(date + small + large))
        assertNull(photoFields(date + small + small))
    }

    @Test fun invalidDateDoesNotHideOrientation() {
        val header = "Exif\u0000\u0000II*\u0000".toByteArray() + byteArrayOf(8, 0, 0, 0, 2, 0)
        val orientation = byteArrayOf(0x12, 1, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0)
        val date = byteArrayOf(0x32, 1, 2, 0, 20, 0, 0, 0, 99, 0, 0, 0)
        assertEquals(PhotoFields(null, 6), photoFields(header + orientation + date))
    }

    @Test fun jpegStopsBeforeScanAndAcceptsOnlyCompleteExif() {
        val payload = "Exif\u0000\u0000II*\u0000".toByteArray() + ByteArray(4)
        val jpg = byteArrayOf(-1, -40, -1, -31, 0, 16) + payload
        assertArrayEquals(payload, jpg.inputStream().exifSegment(20))
        assertNull(jpg.inputStream().exifSegment(19))
        jpg[3] = -38
        assertNull(jpg.inputStream().exifSegment(20))
    }
}
