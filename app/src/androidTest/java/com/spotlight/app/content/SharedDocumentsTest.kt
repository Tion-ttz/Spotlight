package com.spotlight.app.content

import android.app.appsearch.AppSearchManager
import android.app.appsearch.AppSearchSchema
import android.app.appsearch.AppSearchSession
import android.app.appsearch.GenericDocument
import android.app.appsearch.PutDocumentsRequest
import android.app.appsearch.SearchSpec
import android.app.appsearch.SetSchemaRequest
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SdkSuppress(minSdkVersion = 31)
class SharedDocumentsTest {
    @Test fun globalIndexFindsAnAuthorizedDocument() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val executor = Executors.newFixedThreadPool(2)
        try {
            val manager = requireNotNull(app.getSystemService(AppSearchManager::class.java))
            val created = CompletableFuture<AppSearchSession>()
            manager.createSearchSession(
                AppSearchManager.SearchContext.Builder("SpotlightDeviceTest").build(), executor,
            ) { created.complete(it.resultValue) }
            created.get(30, TimeUnit.SECONDS).use { session ->
                val schema = AppSearchSchema.Builder("SpotlightTestNote")
                    .addProperty(
                        AppSearchSchema.StringPropertyConfig.Builder("title")
                            .setIndexingType(AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
                            .setTokenizerType(AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
                            .build(),
                    )
                    .addProperty(AppSearchSchema.StringPropertyConfig.Builder("url").build())
                    .build()
                val ready = CompletableFuture<Boolean>()
                session.setSchema(
                    SetSchemaRequest.Builder().addSchemas(schema).build(), executor, executor,
                ) { ready.complete(it.isSuccess) }
                check(ready.get(30, TimeUnit.SECONDS))
                val title = "SpotlightFixtureTrain 青岛游记"
                class NoteBuilder : GenericDocument.Builder<NoteBuilder>("samples", "1", "SpotlightTestNote")
                val entry = NoteBuilder().setPropertyString("title", title)
                    .setPropertyString("url", "https://example.org/train").build()
                try {
                    val inserted = CompletableFuture<Boolean>()
                    session.put(PutDocumentsRequest.Builder().addGenericDocuments(entry).build(), executor) {
                        inserted.complete(it.isSuccess)
                    }
                    check(inserted.get(30, TimeUnit.SECONDS))
                    val hits = runBlocking { sharedDocuments(app, "SpotlightFixture") }
                    val result = requireNotNull(hits).single { it.source == app.packageName && it.title == title }
                    assertEquals("https://example.org/train", result.url)
                } finally {
                    val deleted = CompletableFuture<Boolean>()
                    session.remove("", SearchSpec.Builder().build(), executor) { deleted.complete(it.isSuccess) }
                    check(deleted.get(30, TimeUnit.SECONDS))
                }
            }
        } finally {
            executor.shutdown()
        }
    }
}
