package com.accessbridgeai

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class SpeechLifecycleTest {
    @Test fun unavailableProviderUsesNativeAndCancelledReplyCannotExecute() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var nativeCalls = 0
        var transcripts = 0
        var sends = 0
        instrumentation.runOnMainSync {
            val controller = CloudSpeechController(instrumentation.targetContext,
                send={ sends++; true }, language={ "hi" }, responseLanguage={ "mr" }, state={},
                transcript={ transcripts++ }, nativeRecognition={ nativeCalls++ }, nativeSpeech={ _,_ -> })
            controller.toggleRecording()
            assertEquals(1,nativeCalls)
            controller.cancel()
            assertTrue(controller.receive(JSONObject().put("type","SPEECH_RESULT").put("request_id","stale").put("original_transcript","do something")))
            assertEquals(0,transcripts); assertEquals(0,sends)
            controller.release()
        }
    }
    @Test fun missingAuthSessionDoesNotTreatLocalLoginFlagAsIdentity() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val auth=com.accessbridgeai.data.AuthSession(context); auth.clear()
        val session=com.accessbridgeai.data.SessionManager(context)
        session.isLoggedIn=true
        assertFalse(session.isLoggedIn)
    }
}
