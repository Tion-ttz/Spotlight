package com.spotlight.app.content

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LibraryDbTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val name = "personal_library_device_test.db"
    private lateinit var db: LibraryDb
    private val now = LocalDate.of(2024, 3, 1)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val album = Album("content://test/tree/album", "截图")
    private val first = PhotoFile("content://test/one", "第一张.jpg", now.atStartOfDay(zone).toInstant().toEpochMilli() - 1, album.uri)
    private val second = PhotoFile("content://test/two", "另一张.png", first.modified + 1)
    private val features = PictureFeatures("上 海\n快递  6032", listOf("蓝色", "截图"), ByteArray(48) { 86 }, false)

    @Before fun prepare() {
        app.deleteDatabase(name)
        db = LibraryDb(app, name)
    }

    @After fun clean() {
        db.close()
        app.deleteDatabase(name)
    }

    @Test fun importResumeRefreshAndDropStaleTasks() {
        db.add(listOf(first), album)
        db.add(listOf(second))
        db.complete(first, 0, features)
        db.close()
        db = LibraryDb(app, name)
        assertEquals(listOf(second), db.queue())
        val query = PhotoQuery.parse("昨天 蓝色 上海 6032", now, zone)
        val photo = db.photos(query, 5).single()
        assertEquals(first.uri, photo.uri)
        assertEquals(0, db.photos(PhotoQuery.parse("今天 蓝色", now, zone), 5).size)
        db.add(listOf(first), album)
        assertEquals(1, db.info().queued)
        db.complete(second, 0, features)
        assertEquals(second.uri, db.similar(photo).single().uri)
        val replacement = first.copy(modified = 100)
        db.add(listOf(replacement), album)
        db.complete(first, 0, features)
        assertEquals(listOf(replacement), db.queue())
        db.add(emptyList(), album)
        db.complete(replacement, 0, features)
        assertNull(db.photos(query, 5).firstOrNull())
        assertEquals(1, db.info().photos)
        db.removeAlbum(album.uri)
        assertEquals(listOf(second.uri), db.grants())
        db.clearPictures()
        assertEquals(LibraryInfo(), db.info())
    }

    @Test fun dissimilarImagesDoNotFillTheResultsInSmallAlbums() {
        db.add(listOf(first, second))
        db.complete(first, 0, features)
        db.complete(second, 0, features.copy(tags = listOf("狗"), signature = ByteArray(48) { 220.toByte() }))
        assertEquals(0, db.similar(db.photos(PhotoQuery.parse("狗"), 1).single()).size)
        assertEquals(setOf("截图", "狗", "蓝色"), db.info().suggestions.toSet())
    }

    @Test fun partialResultsAreSearchableAndRetryable() {
        db.add(listOf(second))
        db.complete(second, 0, features.copy(partial = true))
        assertEquals(1, db.info().incomplete)
        assertEquals(1, db.photos(PhotoQuery.parse("蓝色 6032"), 1).size)
        db.retry()
        assertEquals(listOf(second), db.queue())
        db.removePhoto(second.uri)
        db.complete(second, 0, features)
        assertEquals(0, db.info().photos)
    }

    @Test fun aFolderCanScopeSearchAndBeRenamedWithoutAnotherScan() {
        db.add(listOf(first), album.copy(name = "WeChat 图片"))
        db.add(listOf(second))
        db.complete(first, 0, features)
        db.complete(second, 0, features)
        assertEquals(first.uri, db.photos(PhotoQuery.parse("wechat 6032"), 5).single().uri)
        db.add(listOf(first), album.copy(name = "微信"))
        assertEquals(0, db.info().queued)
        assertEquals(0, db.photos(PhotoQuery.parse("wechat 6032"), 5).size)
        assertEquals(first.uri, db.photos(PhotoQuery.parse("微信 快递"), 5).single().uri)
    }

    @Test fun savedItemsAreDeduplicatedAndKeptSeparateFromPhotos() {
        db.save("旧标题", "旅 行\nhttps://example.org/Trip")
        db.save("新标题", "旅 行\nhttps://example.org/Trip")
        db.add(listOf(second))
        assertEquals(1, db.info().saved)
        assertEquals(0, db.saved("%", 4).size)
        val item = db.saved("旅行 TRIP", 4).single()
        assertEquals("新标题", item.title)
        db.removeSaved(item.id)
        assertEquals(0, db.info().saved)
        assertEquals(1, db.info().photos)
    }
}
