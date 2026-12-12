package com.spotlight.app.ui

import android.app.SearchManager
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import com.spotlight.app.core.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SpotlightScreenTest {
    @get:Rule val compose = createAndroidComposeRule<SpotlightActivity>()
    private lateinit var restore: () -> Unit

    @Before fun setUp() {
        compose.runOnUiThread {
            val prefs = Prefs(compose.activity)
            val oldAuto = prefs.automaticOnline
            val oldDict = prefs.dictionaryEnabled
            val oldCalc = prefs.calculatorEnabled
            val oldPack = prefs.dictionaryPackPath
            restore = {
                prefs.automaticOnline = oldAuto
                prefs.dictionaryEnabled = oldDict
                prefs.calculatorEnabled = oldCalc
                prefs.dictionaryPackPath = oldPack
            }
            prefs.automaticOnline = false
            prefs.dictionaryEnabled = true
            prefs.calculatorEnabled = true
            prefs.dictionaryPackPath = ""
            ViewModelProvider(compose.activity)[SpotlightViewModel::class.java].refreshDynamic()
        }
    }

    @After fun tearDown() {
        if (::restore.isInitialized) compose.runOnUiThread { restore() }
    }

    @Test fun calculateContinueAndClear() {
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("128 × 85%")
        compose.onNodeWithText("= 108.8").assertIsDisplayed()
        compose.onNodeWithText("使用结果继续计算").performClick()
        compose.runOnIdle {
            assertEquals("108.8", ViewModelProvider(compose.activity)[SpotlightViewModel::class.java].state.value.query)
        }
        compose.onNodeWithContentDescription("清空搜索").performClick()
        compose.onNodeWithContentDescription("设置").assertIsDisplayed()
        compose.onNodeWithText("= 108.8").assertDoesNotExist()
    }

    @Test fun offlineWordExplanationCanBeOpenedAndClosed() {
        compose.onNode(hasSetTextAction()).performTextReplacement("hello")
        compose.waitUntil(timeoutMillis = 60_000) {
            compose.onAllNodesWithText("解释").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("解释").performClick()
        compose.onNodeWithText("词语解释").assertIsDisplayed()
        compose.onNodeWithContentDescription("收起解释").performClick()
        compose.onNodeWithText("词语解释").assertDoesNotExist()
    }

    @Test fun repeatedIntentsRefreshAndClearTheSameWindow() {
        val activity = compose.activity
        val model = ViewModelProvider(activity)[SpotlightViewModel::class.java]
        compose.runOnUiThread {
            activity.startActivity(SpotlightActivity.intent(activity).apply {
                action = Intent.ACTION_SEARCH
                putExtra(SearchManager.QUERY, "2+2")
            })
        }
        compose.waitUntil(timeoutMillis = 30_000) { model.state.value.results.calculation == "4" }
        compose.runOnUiThread {
            activity.startActivity(SpotlightActivity.intent(activity).apply {
                action = Intent.ACTION_PROCESS_TEXT
                type = "text/plain"
                putExtra(Intent.EXTRA_PROCESS_TEXT, "3+3")
            })
        }
        compose.waitUntil(timeoutMillis = 30_000) { model.state.value.results.calculation == "6" }
        compose.runOnUiThread { activity.startActivity(SpotlightActivity.intent(activity)) }
        compose.waitUntil(timeoutMillis = 30_000) { model.state.value.query.isEmpty() }
        assertFalse(model.state.value.results.hasAnything)
    }
}
