package com.spotlight.app.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.spotlight.app.content.LibraryDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedDraftTest {
    private val stream = Uri.parse("content://example.test/photo")

    @Test fun imageShareAcceptsOnlyGrantedContentAndWaitsForTheUser() {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, stream)
            putExtra(Intent.EXTRA_TEXT, "附加说明")
        }
        assertNull(sharedDraft(share).image?.uri)
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val draft = sharedDraft(share)
        assertTrue(draft.external)
        assertEquals("附加说明", draft.body)
        assertEquals(stream, draft.image?.uri)
        assertFalse(requireNotNull(draft.image).reading)
        share.putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///example.png"))
        assertNotNull(sharedDraft(share).image?.error)
        assertNull(sharedDraft(share).image?.uri)
        share.removeExtra(Intent.EXTRA_STREAM)
        share.clipData = ClipData.newRawUri("image", stream)
        assertEquals(stream, sharedDraft(share).image?.uri)
    }

    @Test fun sharedPlainTextIsBoundedAndNeverInterpretedAsAnImage() {
        val draft = sharedDraft(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, " x ".repeat(200))
            putExtra(Intent.EXTRA_TEXT, "笔记".repeat(5_000))
            putExtra(Intent.EXTRA_STREAM, stream)
        })
        assertEquals(100, draft.title.length)
        assertEquals(LibraryDb.MAX_SAVED_LENGTH, draft.body.length)
        assertTrue(draft.truncated)
        assertNull(draft.image)
    }
}
