package com.spotlight.app.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import com.spotlight.app.core.Prefs
import com.spotlight.app.core.ThemeMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<SettingsActivity>()

    @Test fun themeAppliesImmediatelyAndAutomaticOnlineRequiresConfirmation() {
        val prefs = Prefs(compose.activity)
        val original = prefs.themeMode
        val auto = prefs.automaticOnline
        val model = ViewModelProvider(compose.activity)[SettingsViewModel::class.java]
        try {
            compose.runOnUiThread { model.change { automaticOnline = false; themeMode = ThemeMode.SYSTEM } }
            compose.onNodeWithText("深色").performClick().assertIsSelected()
            compose.onNodeWithText("浅色").performClick().assertIsSelected()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("自动联网查询"))
            val toggle = compose.onNodeWithText("自动联网查询")
            toggle.assertIsOff().performClick()
            compose.onNodeWithText("开启自动联网查询？").assertIsDisplayed()
            compose.onNodeWithText("取消").performClick()
            toggle.assertIsOff()
            assertFalse(prefs.automaticOnline)
            toggle.performClick()
            compose.onNodeWithText("开启").performClick()
            toggle.assertIsOn()
            assertTrue(prefs.automaticOnline)
            toggle.performClick().assertIsOff()
        } finally {
            compose.runOnUiThread { model.change { automaticOnline = auto; themeMode = original } }
        }
    }
}
