package com.accessbridgeai

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import com.accessbridgeai.data.ReminderDataSource
import com.accessbridgeai.ui.screens.RemindersScreen
import com.accessbridgeai.ui.theme.AccessbridgeAIITheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReminderReviewTest {
    @get:Rule val compose=createComposeRule()
    @Test fun reminderCannotSaveUntilReviewIsConfirmed() {
        var previews=0;var saves=0;var draft=JSONObject()
        val fake=object:ReminderDataSource {
            override suspend fun list()=emptyList<JSONObject>()
            override suspend fun preview(details:JSONObject):JSONObject {
                previews++;draft=details
                return JSONObject().put("challenge_id","review-token").put("expires_at","5 minutes").put("details",details)
            }
            override suspend fun confirm(token:String):JSONObject {assertEquals("review-token",token);saves++;return draft}
            override suspend fun record(row:JSONObject,status:String)=row
            override suspend fun cancel(row:JSONObject)=row
        }
        compose.setContent {AccessbridgeAIITheme {RemindersScreen(onBack={},dataSource=fake)}}
        compose.onNodeWithText("Medicine name").performScrollTo().performTextInput("Test medicine")
        compose.onNodeWithText("Dose exactly as instructed").performScrollTo().performTextInput("2.5 mg")
        compose.onNodeWithText("First reminder: YYYY-MM-DD HH:mm").performScrollTo().performTextInput("2027-01-09 08:30")
        compose.onNodeWithText("Review reminder").performScrollTo().performClick()
        compose.waitUntil {previews==1}
        compose.runOnIdle {assertEquals(0,saves);assertEquals("2.5 mg",draft.getString("dose_text"))}
        compose.onNodeWithText("Confirm and save").performScrollTo().performClick()
        compose.waitUntil {saves==1}
    }
}
