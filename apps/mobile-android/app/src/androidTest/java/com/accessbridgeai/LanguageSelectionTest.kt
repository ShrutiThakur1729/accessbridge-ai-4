package com.accessbridgeai

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.accessbridgeai.data.AuthSession
import com.accessbridgeai.data.SessionManager
import com.accessbridgeai.ui.screens.DashboardScreen
import com.accessbridgeai.ui.theme.AccessbridgeAIITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LanguageSelectionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun spokenAndReplyLanguagesCanBeChangedIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AuthSession(context).clear()
        val session = SessionManager(context)
        session.spokenLanguage = "en"
        session.selectedLanguage = "en"
        compose.setContent {
            AccessbridgeAIITheme {
                DashboardScreen(userProfile = null, isAccessibilityEnabled = true,
                    onEnableAccessibility = {}, onMicClick = {}, onLogout = {})
            }
        }
        compose.onNodeWithText("I speak: English").performScrollTo().performClick()
        compose.onNodeWithText("हिन्दी").performClick()
        compose.runOnIdle {
            assertEquals("hi", session.spokenLanguage)
            assertEquals("en", session.selectedLanguage)
        }
        compose.onNodeWithText("Reply language: English").performScrollTo().performClick()
        compose.onNodeWithText("मराठी").performClick()
        compose.runOnIdle {
            assertEquals("hi", session.spokenLanguage)
            assertEquals("mr", session.selectedLanguage)
        }
    }
}
