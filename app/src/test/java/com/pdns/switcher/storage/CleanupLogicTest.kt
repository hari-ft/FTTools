package com.pdns.switcher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class CleanupLogicTest {

    @Test
    fun categorisesByExtensionIgnoringCase() {
        assertEquals(FileCategory.Images, CleanupLogic.categoryOf("IMG_0001.JPG"))
        assertEquals(FileCategory.Images, CleanupLogic.categoryOf("photo.heic"))
        assertEquals(FileCategory.Videos, CleanupLogic.categoryOf("VID-2026.mp4"))
        assertEquals(FileCategory.Audio, CleanupLogic.categoryOf("PTT-20261104.opus"))
        assertEquals(FileCategory.Documents, CleanupLogic.categoryOf("bill.pdf"))
        assertEquals(FileCategory.Apks, CleanupLogic.categoryOf("app-release.apk"))
        assertEquals(FileCategory.Archives, CleanupLogic.categoryOf("backup.tar.gz"))
        assertEquals(FileCategory.Other, CleanupLogic.categoryOf("README"))
        assertEquals(FileCategory.Other, CleanupLogic.categoryOf(".nomedia"))
        assertEquals(FileCategory.Other, CleanupLogic.categoryOf("trailing."))
    }

    @Test
    fun duplicateCandidatesAreCommonPhotoFormatsOnly() {
        listOf("a.jpg", "a.JPEG", "a.png", "a.webp", "a.heic", "a.heif", "a.gif").forEach {
            assertTrue(it, CleanupLogic.isDuplicateCandidate(it))
        }
        listOf("a.mp4", "a.dng", "a.pdf", "jpg").forEach { assertFalse(it, CleanupLogic.isDuplicateCandidate(it)) }
    }

    @Test
    fun formatsSizes() {
        assertEquals("0 B", CleanupLogic.formatSize(0))
        assertEquals("1023 B", CleanupLogic.formatSize(1023))
        assertEquals("1 KB", CleanupLogic.formatSize(1024))
        assertEquals("1.5 MB", CleanupLogic.formatSize(1536L * 1024))
        assertEquals("50.0 MB", CleanupLogic.formatSize(50L * 1024 * 1024))
        assertEquals("512 MB", CleanupLogic.formatSize(512L * 1024 * 1024))
        assertEquals("2.3 GB", CleanupLogic.formatSize((2.3 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun formatsDatesInIndianStyle() {
        val ist = ZoneId.of("Asia/Kolkata")
        assertEquals("16 Nov 2026", CleanupLogic.formatDate(1_794_826_800_000L, ist))
        assertEquals("1 Jan 1970", CleanupLogic.formatDate(0L, ist))
        assertEquals("5 Sep 2026", CleanupLogic.formatDate(1_788_566_400_000L, ist))
    }

    @Test
    fun skipsPrivateFoldersAndThumbnailCaches() {
        assertTrue(CleanupLogic.isSkippedDirectory("Android/data", "data"))
        assertTrue(CleanupLogic.isSkippedDirectory("Android/obb", "obb"))
        assertTrue(CleanupLogic.isSkippedDirectory("android/DATA", "DATA"))
        assertTrue(CleanupLogic.isSkippedDirectory("DCIM/.thumbnails", ".thumbnails"))
        assertFalse(CleanupLogic.isSkippedDirectory("Android/media", "media"))
        assertFalse(CleanupLogic.isSkippedDirectory("Download/data", "data"))
        assertTrue(CleanupLogic.isSkippedFile(".trashed-1790000000-IMG.jpg"))
        assertFalse(CleanupLogic.isSkippedFile("IMG.jpg"))
    }

    @Test
    fun namesTopLevelFolders() {
        assertEquals("WhatsApp", CleanupLogic.topLevelFolder("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/a.mp4"))
        assertEquals("WhatsApp Business", CleanupLogic.topLevelFolder("Android/media/com.whatsapp.w4b/x.jpg"))
        assertEquals("Android/media/org.telegram.messenger", CleanupLogic.topLevelFolder("Android/media/org.telegram.messenger/a.mp4"))
        assertEquals("DCIM", CleanupLogic.topLevelFolder("DCIM/Camera/IMG.jpg"))
        assertEquals("Download", CleanupLogic.topLevelFolder("/Download/file.apk"))
        assertEquals(CleanupLogic.MAIN_FOLDER, CleanupLogic.topLevelFolder("loose.zip"))
        assertEquals("DCIM/Camera", CleanupLogic.folderOf("DCIM/Camera/IMG.jpg"))
        assertEquals("", CleanupLogic.folderOf("loose.zip"))
    }

    @Test
    fun dHashComparesNeighbouringPixels() {
        val rising = IntArray(72) { it % 9 }
        assertEquals(0L, CleanupLogic.dHash(rising))
        val falling = IntArray(72) { 8 - it % 9 }
        assertEquals(-1L, CleanupLogic.dHash(falling))
        val firstRowFalls = IntArray(72) { if (it < 9) 8 - it else 0 }
        assertEquals(0xFFL, CleanupLogic.dHash(firstRowFalls))
    }

    @Test
    fun dHashFromArgbUsesLuminance() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val pixels = IntArray(72) { if (it % 9 == 0) white else black }
        val hash = CleanupLogic.dHashFromArgb(pixels)
        assertEquals(8, java.lang.Long.bitCount(hash))
        assertEquals(255, CleanupLogic.greyscale(white))
        assertEquals(0, CleanupLogic.greyscale(black))
    }

    @Test(expected = IllegalArgumentException::class)
    fun dHashRejectsWrongSize() {
        CleanupLogic.dHash(IntArray(64))
    }

    @Test
    fun hammingCountsDifferentBits() {
        assertEquals(0, CleanupLogic.hamming(0x1234L, 0x1234L))
        assertEquals(1, CleanupLogic.hamming(0L, 1L))
        assertEquals(64, CleanupLogic.hamming(0L, -1L))
        assertEquals(2, CleanupLogic.hamming(0b1010L, 0b0110L))
    }

    @Test
    fun unionFindMergesTransitively() {
        val groups = CleanupLogic.groupWithUnionFind(6, sequenceOf(0 to 2, 2 to 4, 1 to 5))
        assertEquals(listOf(listOf(0, 2, 4), listOf(1, 5)), groups)
        assertEquals(emptyList<List<Int>>(), CleanupLogic.groupWithUnionFind(3, emptySequence()))
    }

    @Test
    fun similarGroupsUseDistanceThreshold() {
        val base = 0x0F0F_F0F0_1234_5678L
        val near = base xor 0b11_1111L
        val tooFar = base xor 0b111_1111L
        val other = base.inv()
        val nearOther = other xor (1L shl 40) xor (1L shl 3)
        val groups = CleanupLogic.similarGroups(listOf(base, near, tooFar, other, nearOther))
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4)), groups)
    }

    @Test
    fun similarGroupsFindPairsSplitAcrossBands() {
        val a = 0L
        val b = (1L shl 0) or (1L shl 10) or (1L shl 19) or (1L shl 28) or (1L shl 37) or (1L shl 46)
        assertEquals(6, CleanupLogic.hamming(a, b))
        assertEquals(listOf(listOf(0, 1)), CleanupLogic.similarGroups(listOf(a, b)))
        val c = b or (1L shl 55)
        assertEquals(emptyList<List<Int>>(), CleanupLogic.similarGroups(listOf(a, c)))
    }

    @Test
    fun similarGroupsMatchBruteForce() {
        val random = java.util.Random(42)
        val seeds = List(20) { random.nextLong() }
        val hashes = seeds.flatMap { seed -> List(4) { var h = seed; repeat(random.nextInt(9)) { h = h xor (1L shl random.nextInt(64)) }; h } }
        val pairs = sequence {
            for (i in hashes.indices) for (j in i + 1 until hashes.size) if (CleanupLogic.hamming(hashes[i], hashes[j]) <= 6) yield(i to j)
        }
        assertEquals(CleanupLogic.groupWithUnionFind(hashes.size, pairs), CleanupLogic.similarGroups(hashes))
    }

    @Test
    fun choosesWhichCopyToKeep() {
        val copies = listOf(
            KeepCandidate("/storage/emulated/0/Pictures/b.jpg", 2_000),
            KeepCandidate("/storage/emulated/0/WhatsApp/a.jpg", 1_000),
            KeepCandidate("/storage/emulated/0/DCIM/Camera/c.jpg", 3_000),
        )
        assertEquals(1, CleanupLogic.chooseKeeper(copies, KeepRule.Oldest))
        assertEquals(2, CleanupLogic.chooseKeeper(copies, KeepRule.Newest))
        assertEquals(2, CleanupLogic.chooseKeeper(copies, KeepRule.Camera))
        val noCamera = copies.take(2)
        assertEquals(1, CleanupLogic.chooseKeeper(noCamera, KeepRule.Camera))
    }

    @Test
    fun keeperTiesBreakByPath() {
        val copies = listOf(KeepCandidate("/z.jpg", 5), KeepCandidate("/a.jpg", 5))
        assertEquals(1, CleanupLogic.chooseKeeper(copies, KeepRule.Oldest))
        assertEquals(1, CleanupLogic.chooseKeeper(copies, KeepRule.Newest))
        val cameras = listOf(KeepCandidate("/DCIM/Camera/new.jpg", 9), KeepCandidate("/DCIM/Camera/old.jpg", 1))
        assertEquals(1, CleanupLogic.chooseKeeper(cameras, KeepRule.Camera))
    }

    private data class Fake(val name: String, val size: Long, val head: String, val body: String)

    @Test
    fun groupsExactDuplicatesWithQuickThenFullHash() {
        val big = 200_000L
        val items = listOf(
            Fake("a", big, "h1", "f1"),
            Fake("b", big, "h1", "f1"),
            Fake("c", big, "h1", "f2"),
            Fake("d", big, "h2", "f1"),
            Fake("e", 10, "s", "s"),
            Fake("f", 10, "s", "s"),
            Fake("g", 11, "s", "s"),
            Fake("h", 0, "z", "z"),
            Fake("i", 0, "z", "z"),
        )
        val fullHashed = mutableListOf<String>()
        val groups = CleanupLogic.groupExactDuplicates(
            items,
            sizeOf = { it.size },
            quickHash = { it.head },
            fullHash = { fullHashed.add(it.name); it.body },
        )
        assertEquals(listOf(listOf("a", "b"), listOf("e", "f")), groups.map { g -> g.map { it.name } })
        assertEquals(listOf("a", "b", "c"), fullHashed)
    }

    @Test
    fun exactDuplicatesSkipUnreadableFiles() {
        val items = listOf(Fake("a", 100_000, "h", "f"), Fake("b", 100_000, "h", "f"), Fake("c", 100_000, "h", "f"))
        val groups = CleanupLogic.groupExactDuplicates(
            items,
            sizeOf = { it.size },
            quickHash = { if (it.name == "c") null else it.head },
            fullHash = { if (it.name == "b") null else it.body },
        )
        assertEquals(emptyList<List<Fake>>(), groups)
    }

    @Test
    fun cameraPathDetection() {
        assertTrue(CleanupLogic.isCameraPath("/storage/emulated/0/DCIM/Camera/IMG.jpg"))
        assertTrue(CleanupLogic.isCameraPath("/storage/emulated/0/dcim/camera/IMG.jpg"))
        assertFalse(CleanupLogic.isCameraPath("/storage/emulated/0/DCIM/Screenshots/IMG.jpg"))
    }
}
