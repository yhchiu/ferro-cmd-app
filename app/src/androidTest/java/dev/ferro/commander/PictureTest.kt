package dev.ferro.commander

import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PictureTest {
    @Test fun boundedCameraDate() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assets.open("date.heic").use {
            assertEquals("2020:05:07 16:38:42", it.boundedExif(it.available().toLong())?.date)
        }
    }

    @Test fun sampledPreviewAndThumbnailKeepOrientationInLocalAndZipSources() = runBlocking {
        val root = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val dir = java.nio.file.Files.createTempDirectory(root.toPath(), "images").toFile()
        try {
            val disk = LocalStorage("test", "test", dir)
            val photo = disk.root.child("test.jpg")
            val file = disk.resolve(photo)
            val pixels = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888)
            pixels.eraseColor(Color.BLUE)
            Canvas(pixels).drawRect(0f, 0f, 1024f, 512f, Paint().apply { color = Color.RED })
            file.outputStream().use { assertTrue(pixels.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            pixels.recycle()
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, "6")
                saveAttributes()
            }
            val zip = disk.root.child("test.zip")
            ZipOutputStream(disk.create(zip).buffered()).use { out ->
                out.putNextEntry(ZipEntry("test.jpg"))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
            val archive = ArchiveStorage.mount(disk, disk.stat(zip)!!)
            for (source in listOf(disk, archive)) {
                val item = source.stat(source.root.child("test.jpg"))!!
                for (edge in listOf(240, 1600)) {
                    val bitmap = source.decodePicture(item, edge)
                    assertTrue(bitmap.width < bitmap.height && bitmap.height <= edge)
                    assertTrue(bitmap.allocationByteCount <= BITMAP_LIMIT)
                    assertTrue(Color.red(bitmap.getPixel(bitmap.width * 3 / 4, bitmap.height / 4)) > 200)
                    assertTrue(Color.blue(bitmap.getPixel(bitmap.width / 4, bitmap.height / 4)) > 200)
                    bitmap.recycle()
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
