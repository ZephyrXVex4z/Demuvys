package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil.request.Options
import coil.size.Dimension
import coil.size.Size
import com.example.data.coil.ArtworkCacheEngine
import com.example.data.coil.ArtworkCacheMetrics
import com.example.data.coil.ArtworkDiskThumbnailCache
import com.example.data.coil.AudioArtKeyer
import com.example.data.coil.AudioArtRequest
import com.example.data.coil.ThumbnailCacheLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AudioArtworkCacheTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        ArtworkCacheEngine.clearSignatures()
        ArtworkCacheMetrics.reset()
    }

    @Test
    fun `bucket normalization maps requested sizes to standard buckets`() {
        assertEquals(900, ArtworkCacheEngine.normalizeBucketPx(0))
        assertEquals(128, ArtworkCacheEngine.normalizeBucketPx(64))
        assertEquals(128, ArtworkCacheEngine.normalizeBucketPx(128))
        assertEquals(192, ArtworkCacheEngine.normalizeBucketPx(150))
        assertEquals(256, ArtworkCacheEngine.normalizeBucketPx(200))
        assertEquals(384, ArtworkCacheEngine.normalizeBucketPx(300))
        assertEquals(512, ArtworkCacheEngine.normalizeBucketPx(480))
        assertEquals(768, ArtworkCacheEngine.normalizeBucketPx(640))
        assertEquals(900, ArtworkCacheEngine.normalizeBucketPx(800))
        assertEquals(900, ArtworkCacheEngine.normalizeBucketPx(2400))
    }

    @Test
    fun `keyer returns identical key for same uri and bucket and changes when file changes`() {
        val tempFile = File.createTempFile("track_art_test", ".mp3")
        try {
            tempFile.writeBytes(ByteArray(128) { 1 })
            tempFile.setLastModified(1_700_000_000_000L)
            val uri = tempFile.toURI().toString()
            val req = AudioArtRequest(uri)
            val opts = Options(context = context, size = Size(Dimension(200), Dimension(200)))
            val keyer = AudioArtKeyer(context)

            val firstKey = keyer.key(req, opts)
            val secondKey = keyer.key(req, opts)
            assertEquals(firstKey, secondKey)
            assertTrue(firstKey.startsWith("audioart:"))
            assertTrue(firstKey.contains("|b=256|"))

            // Simulate editing the audio file (different size + mtime)
            ArtworkCacheEngine.invalidateSignature(uri)
            tempFile.writeBytes(ByteArray(512) { 2 })
            tempFile.setLastModified(1_700_000_060_000L)

            val updatedKey = keyer.key(req, opts)
            assertNotEquals(firstKey, updatedKey)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `disk thumbnail cache hits on stored image and evicts oldest LRU entries`() {
        val dir = Files.createTempDirectory("zephyr_thumbs_test").toFile()
        try {
            // Use custom small maxBytes by passing > MIN_DISK_BYTES via reflection-free realistic chunks
            val cache = ArtworkDiskThumbnailCache(dir, maxBytesInitial = ArtworkDiskThumbnailCache.MIN_DISK_BYTES)
            val payload = ByteArray(4 * 1024 * 1024) { 7 } // 4 MB each

            val h1 = ArtworkCacheEngine.hashUri("content://song/1")
            val h2 = ArtworkCacheEngine.hashUri("content://song/2")
            val h3 = ArtworkCacheEngine.hashUri("content://song/3")
            val sig = ArtworkCacheEngine.hashSignature("100_200")

            val f1 = cache.putImage(h1, 256, sig, payload)!!
            val f2 = cache.putImage(h2, 256, sig, payload)!!
            val f3 = cache.putImage(h3, 256, sig, payload)!!

            // Make f2 oldest, f1 newest (touched on lookup), f3 middle
            f1.setLastModified(3_000L)
            f2.setLastModified(1_000L)
            f3.setLastModified(2_000L)

            assertTrue(cache.lookup(h1, 256, sig) is ThumbnailCacheLookup.Hit)

            // Total is 12 MB, limit is 10 MB -> f2 (oldest) should be evicted
            cache.trimIfNeeded(force = true)

            assertTrue(cache.lookup(h1, 256, sig) is ThumbnailCacheLookup.Hit)
            assertTrue(cache.lookup(h2, 256, sig) is ThumbnailCacheLookup.Miss)
            assertTrue(cache.lookup(h3, 256, sig) is ThumbnailCacheLookup.Hit)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `negative cache stores marker and selective invalidation preserves other entries`() {
        val dir = Files.createTempDirectory("zephyr_neg_test").toFile()
        try {
            val cache = ArtworkDiskThumbnailCache(dir)
            val hMiss = ArtworkCacheEngine.hashUri("file:///no_cover.flac")
            val hKeep = ArtworkCacheEngine.hashUri("file:///has_cover.flac")
            val sig = ArtworkCacheEngine.hashSignature("10_20")

            assertTrue(cache.lookup(hMiss, 256, sig) is ThumbnailCacheLookup.Miss)
            cache.putNegative(hMiss, 256, sig)
            cache.putImage(hKeep, 256, sig, byteArrayOf(1, 2, 3, 4))

            assertTrue(cache.lookup(hMiss, 256, sig) is ThumbnailCacheLookup.Negative)
            assertTrue(cache.lookup(hKeep, 256, sig) is ThumbnailCacheLookup.Hit)

            val statsBefore = cache.stats()
            assertEquals(1, statsBefore.thumbnailCount)
            assertEquals(1, statsBefore.negativeCount)

            val removed = cache.invalidateUri(hMiss)
            assertEquals(1, removed)
            assertTrue(cache.lookup(hMiss, 256, sig) is ThumbnailCacheLookup.Miss)
            assertTrue(cache.lookup(hKeep, 256, sig) is ThumbnailCacheLookup.Hit)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `metrics track hits misses negative hits and extractions per minute`() {
        ArtworkCacheMetrics.recordMemoryHit()
        ArtworkCacheMetrics.recordMemoryHit()
        ArtworkCacheMetrics.recordMemoryMiss()
        ArtworkCacheMetrics.recordDiskHit(isNegative = true)
        ArtworkCacheMetrics.recordDiskMiss()
        ArtworkCacheMetrics.recordExtraction(durationNanos = 15_000_000L, nowMs = 100_000L)
        ArtworkCacheMetrics.recordExtraction(durationNanos = 25_000_000L, nowMs = 110_000L)

        val snap = ArtworkCacheMetrics.snapshot(context = null, nowMs = 120_000L)
        assertEquals(2L, snap.memoryHits)
        assertEquals(1L, snap.memoryMisses)
        assertEquals(1L, snap.diskHits)
        assertEquals(1L, snap.negativeHits)
        assertEquals(1L, snap.diskMisses)
        assertEquals(2L, snap.totalExtractions)
        assertEquals(20.0, snap.avgExtractionMs, 0.01)
        assertEquals(2.0, snap.extractionsPerMinute, 0.01)

        ArtworkCacheMetrics.reset()
        val afterReset = ArtworkCacheMetrics.snapshot(context = null, nowMs = 120_000L)
        assertEquals(0L, afterReset.memoryHits)
        assertEquals(0L, afterReset.totalExtractions)
    }
}
