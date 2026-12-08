package com.accessbridgeai

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Rect
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

class AccessibilityAgentService : AccessibilityService() {

    private var voiceAssistantManager: VoiceAssistantManager? = null
    private var cloudSpeech: CloudSpeechController? = null
    private var pendingTranscript: String? = null
    private var clarificationContext: String? = null
    private var screenRevision = 0L
    private var capturedRevision = -1L
    private var snapshotToken = ""
    private var snapshotTime = 0L
    private var snapshotContent = ""
    private val seenDirectives = linkedSetOf<String>()
    private var executedDirectiveId = ""
    private val cancelledTasks = linkedSetOf<String>()
    private fun cancelCurrentTask() {
        currentTaskId?.let { cancelledTasks.add(it) }
        if (cancelledTasks.size > 100) cancelledTasks.remove(cancelledTasks.first())
        currentTaskId = null
        snapshotToken = ""
    }
    private var webSocketManager: WebSocketManager? = null
    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript

    private val _speechState = MutableStateFlow("IDLE")
    val speechState: StateFlow<String> = _speechState

    private val _connectionStatus = MutableStateFlow(false)
    val connectionStatus: StateFlow<Boolean> = _connectionStatus

    private var currentTaskId: String? = null
    private var currentOriginalIntent: String? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private val directiveMutex = Mutex()
    private var authReconnectJob: Job? = null
    private var windowChangeDeferred: CompletableDeferred<Unit>? = null
    private val executionAttempts = mutableMapOf<String, Int>()

    // Phase 1 Universal DOM Extraction metadata
    private var isInputFocusedInCapture = false
    private var focusedHintInCapture: String? = null
    private var activePackageInCapture: String? = null

    data class ActionResult(
        val success: Boolean,
        val status: String,
        val errorMessage: String? = null,
        val packageLaunched: String? = null,
        val nodeContext: JSONObject? = null
    )

    companion object {
        private val _instance = MutableStateFlow<AccessibilityAgentService?>(null)
        val serviceInstance: StateFlow<AccessibilityAgentService?> = _instance

        var instance: AccessibilityAgentService?
            get() = _instance.value
            private set(value) {
                _instance.value = value
            }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        
        // Configure service flags programmatically for maximum reliability
        val info = serviceInfo
        info.flags = info.flags or 
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or 
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        serviceInfo = info

        instance = this
        Log.d("AccessibilityAgent", "Accessibility Service Connected & Active!")
        initializeComponents()
        setupAccessibilityButton()
    }

    private fun setupAccessibilityButton() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val controller = accessibilityButtonController
            controller.registerAccessibilityButtonCallback(object : AccessibilityButtonController.AccessibilityButtonCallback() {
                override fun onClicked(controller: AccessibilityButtonController?) {
                    startAssistant()
                }

                override fun onAvailabilityChanged(controller: AccessibilityButtonController?, available: Boolean) {
                    Log.d("AccessibilityAgent", "Accessibility Button available: $available")
                }
            })
        }
    }

    private fun initializeComponents() {
        webSocketManager = WebSocketManager(
            serverUrl = BuildConfig.GATEWAY_URL,
            accessToken = { com.accessbridgeai.data.AuthSession(this).token() },
            onMessageReceived = { json -> serviceScope.launch {
                if (json.optString("type") == "SPEECH_CAPABILITIES") {
                    cloudSpeech?.available = json.optBoolean("cloud_speech")
                } else if (cloudSpeech?.receive(json) != true) directiveMutex.withLock { handleBackendDirective(json) }
            } },
            onConnectionStatusChanged = { connected ->
                Log.d("AccessibilityAgent", "WebSocket connected: $connected")
                _connectionStatus.value = connected
                if (!connected) serviceScope.launch { cloudSpeech?.available = false; cloudSpeech?.cancel() }
            }
        )
        webSocketManager?.connect()

        voiceAssistantManager = VoiceAssistantManager(
            context = this,
            onSpeechRecognized = { transcript ->
                _partialTranscript.value = transcript
                pendingTranscript = transcript
                _speechState.value = "REVIEW_TRANSCRIPT"
            },
            onSpeechStateChanged = { state ->
                Log.d("AccessibilityAgent", "Speech State: $state")
                _speechState.value = state
                if (state == "LISTENING") {
                    _partialTranscript.value = "" // Clear when starting, not finishing
                }
            },
            onPartialResults = { partial ->
                _partialTranscript.value = partial
            }
        )
        cloudSpeech = CloudSpeechController(this,
            send = { webSocketManager?.sendPayload(it) ?: false },
            language = { com.accessbridgeai.data.SessionManager(this).spokenLanguage },
            responseLanguage = { com.accessbridgeai.data.SessionManager(this).selectedLanguage ?: "en" },
            state = { _speechState.value = it },
            transcript = { pendingTranscript = it; _partialTranscript.value = it; _speechState.value = "REVIEW_TRANSCRIPT" },
            nativeRecognition = { voiceAssistantManager?.startListening() },
            nativeSpeech = { text, language -> voiceAssistantManager?.speak(text, language) })
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType in listOf(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                AccessibilityEvent.TYPE_WINDOWS_CHANGED, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                AccessibilityEvent.TYPE_VIEW_SCROLLED, AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)) screenRevision++
        
        // Principal Engineer Note: Screen scraping only happens after state is fully settled.
        // We trigger the completion specifically on TYPE_WINDOW_STATE_CHANGED for reliability.
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                Log.d("AccessibilityAgent", "Window state settled: ${event.packageName}")
                windowChangeDeferred?.complete(Unit)
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // We could optionally complete here, but window state is the strongest signal for "settled"
            }
        }
    }

    override fun onKeyEvent(event: android.view.KeyEvent?): Boolean {
        // Handled by system shortcut (Volume keys), but could be used here if flagRequestFilterKeyEvents was set
        return super.onKeyEvent(event)
    }

    fun startAssistant() {
        cancelCurrentTask()
        voiceAssistantManager?.stopSpeaking()
        pendingTranscript = null
        cloudSpeech?.toggleRecording()
    }

    fun confirmTranscript() {
        val text = pendingTranscript ?: return
        pendingTranscript = null
        _speechState.value = "THINKING"
        sendTranscriptToBackend(clarificationContext?.let { "$it\n$text" } ?: text)
        clarificationContext = null
    }

    fun cancelSpeech() { cancelCurrentTask(); pendingTranscript = null; clarificationContext = null; cloudSpeech?.cancel(); voiceAssistantManager?.cancel() }
    fun reconnectAuthenticated() {
        authReconnectJob?.cancel()
        webSocketManager?.disconnect()
        authReconnectJob = serviceScope.launch {
            val auth = com.accessbridgeai.data.AuthSession(this@AccessibilityAgentService)
            if (auth.token() != null || auth.refresh()) webSocketManager?.connect()
        }
    }
    fun signOut() { authReconnectJob?.cancel(); cancelSpeech(); webSocketManager?.disconnect(); currentTaskId = null }

    fun sendPayload(payload: JSONObject) {
        val success = webSocketManager?.sendPayload(payload) ?: false
        if (success) {
            Log.d("AccessibilityAgent", "Successfully queued payload for transmission.")
        } else {
            Log.e("AccessibilityAgent", "Failed to send payload via WebSocket. Connection state: ${_connectionStatus.value}")
        }
    }

    /**
     * LOCAL DEBUG: Prints the JSON payload matching the WebSocket format directly to Logcat.
     * Allows local verification of DOM extraction and metadata enrichment.
     */
    fun testOfflineDomCompression() {
        serviceScope.launch {
            Log.d("AccessibilityAgent", "Running offline Phase 1 DOM extraction test...")
            val screenState = captureScreenStateWithRetry()
            val payload = JSONObject().apply {
                put("type", "OFFLINE_TEST")
                put("task_id", "test-offline-task")
                put("timestamp", System.currentTimeMillis())
            }
            attachScreenContext(payload, screenState)
            Log.d("AccessibilityAgent", "Offline DOM capture completed")
        }
    }

    private fun sendTranscriptToBackend(transcript: String) {
        val taskId = java.util.UUID.randomUUID().toString()
        currentTaskId = taskId
        currentOriginalIntent = transcript
        executionAttempts.clear()
        
        serviceScope.launch {
            val screenState = captureScreenStateWithRetry()
            val payload = JSONObject().apply {
                put("type", "USER_INTENT")
                put("task_id", taskId)
                put("transcript", transcript)
                put("spoken_language", com.accessbridgeai.data.SessionManager(this@AccessibilityAgentService).spokenLanguage)
                put("original_transcript", transcript)
                put("normalized_transcript", transcript)
                put("detected_language", JSONObject.NULL)
                put("session_language", com.accessbridgeai.data.SessionManager(this@AccessibilityAgentService).selectedLanguage ?: "en")
                put("timestamp", System.currentTimeMillis())
            }
            attachScreenContext(payload, screenState)
            Log.d("AccessibilityAgent", "Sending voice task")
            sendPayload(payload)
        }
    }

    private suspend fun handleBackendDirective(json: JSONObject) {
        try {
            val speechResponse = json.optString("speech_response")
            val actionType = json.optString("action_type")
            val targetText = json.optString("target_text")
            val packageName = json.optString("package_name")
            val textToType = json.optString("text_to_type")
            val scrollDirection = json.optString("scroll_direction")
            val executionMode = json.optString("execution_mode")
            val error = json.optString("error")
            val isCompleted = json.optBoolean("is_completed", false)
            val taskId = json.optString("task_id")
            if (taskId in cancelledTasks) return
            if (taskId.isNotBlank() && currentTaskId != null && taskId != currentTaskId) return
            if (error == "CLARIFICATION_REQUIRED") clarificationContext = currentOriginalIntent
            val tapX = if (json.has("tap_x") && !json.isNull("tap_x")) json.optDouble("tap_x") else Double.NaN
            val tapY = if (json.has("tap_y") && !json.isNull("tap_y")) json.optDouble("tap_y") else Double.NaN

            if (taskId.isNotEmpty()) {
                currentTaskId = taskId
            }

            Log.d("AccessibilityAgent", "Processing directive: $actionType, task_id: $currentTaskId")

            // 3. Text-to-Speech (TTS) Execution
            if (speechResponse.isNotBlank()) {
                cloudSpeech?.speak(speechResponse, json.optString("language_code", "en"))
            }

            if (actionType == "FINISH" || actionType == "HARD_STOP" || error == "HARD_STOP" || isCompleted) {
                Log.d("AccessibilityAgent", "Task finished or safety intercept: $actionType error=$error")
                return
            }

            var actionResult: ActionResult? = null
            val directiveId = json.optString("directive_id")
            if (directiveId.isBlank() || !seenDirectives.add(directiveId)) return
            executedDirectiveId = directiveId
            if (seenDirectives.size > 100) seenDirectives.remove(seenDirectives.first())
            val activePackage = rootInActiveWindow?.let { root -> root.packageName?.toString().also { root.recycle() } } ?: ""
            if (!ScreenGuard.permits(snapshotToken, json.optString("screen_token"), screenRevision, capturedRevision,
                android.os.SystemClock.elapsedRealtime() - snapshotTime, json.optString("expected_package"), activePackage)) {
                sendFeedbackAfterAction(ActionResult(false, "STALE_SCREEN", "Screen changed; a fresh plan is required."), actionType, targetText, immediate = true)
                return
            }
            snapshotToken = "" // A snapshot authorizes at most one action.

            when (actionType) {
                "OPEN_APP" -> {
                    if (!packageName.isNullOrBlank()) {
                        actionResult = openAppByPackage(packageName, targetText)
                    } else {
                        actionResult = ActionResult(false, "INVALID_ARGUMENT", "Package name is missing in OPEN_APP directive.")
                    }
                }
                "CLICK" -> {
                    actionResult = when {
                        executionMode == "COORDINATE" && !tapX.isNaN() && !tapY.isNaN() ->
                            clickAtNormalized(tapX, tapY)
                        !targetText.isNullOrBlank() -> clickElementByText(targetText)
                        !tapX.isNaN() && !tapY.isNaN() -> clickAtNormalized(tapX, tapY)
                        else -> ActionResult(false, "INVALID_ARGUMENT", "Target text is missing for CLICK.")
                    }
                }
                "TYPE_TEXT" -> {
                    actionResult = if (!textToType.isNullOrBlank()) typeTextIntoFocusedNode(textToType)
                                 else ActionResult(false, "INVALID_ARGUMENT", "Text to type is missing for TYPE_TEXT.")
                }
                "SCROLL" -> {
                    actionResult = performScroll(scrollDirection)
                }
                "SWIPE_UP" -> {
                    val success = swipeUpToOpenDrawer()
                    actionResult = ActionResult(success, if (success) "SUCCESS" else "GESTURE_FAILED")
                }
                "SWIPE_HORIZONTAL" -> {
                    val direction = json.optString("direction", "LEFT")
                    val success = scrollLauncherPage(direction)
                    actionResult = ActionResult(success, if (success) "SUCCESS" else "GESTURE_FAILED")
                }
                "NONE" -> actionResult = ActionResult(true, "SUCCESS")
            }

            if (actionType != "NONE" && actionResult != null) {
                val targetNode = when (actionType) {
                    "OPEN_APP" -> actionResult.packageLaunched ?: packageName
                    "CLICK" -> targetText
                    "TYPE_TEXT" -> targetText
                    else -> targetText
                }
                // OPEN_APP result is now delayed until the target app actually renders nodes
                // to avoid sending empty screen_state payloads to the backend.
                sendFeedbackAfterAction(
                    result = actionResult,
                    actionType = actionType,
                    targetNode = targetNode,
                    targetPackage = actionResult.packageLaunched ?: packageName,
                    immediate = false,
                    debounce = !actionResult.success
                )
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            Log.e("AccessibilityAgent", "Error parsing backend directive", e)
        }
    }

    override fun onInterrupt() {
        cancelSpeech()
        Log.d("AccessibilityAgent", "Accessibility Service Interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        voiceAssistantManager?.release()
        cloudSpeech?.release()
        webSocketManager?.disconnect()
        instance = null
    }

    // --- Screen Automation Actions ---

    // Resolve one exact, visible label in the active application before taking any action.
    fun clickElementByText(text: String): ActionResult {
        val target = normalizeLabel(text)
        if (target.isBlank()) return ActionResult(false, "INVALID_ARGUMENT", "A target label is required.")
        val root = rootInActiveWindow ?: return ActionResult(false, "NODE_MISSING", "No active application window.")
        val matches = mutableListOf<AccessibilityNodeInfo>()
        var visited = 0
        var truncated = false
        fun collect(node: AccessibilityNodeInfo, depth: Int) {
            if (++visited > 2000 || depth > 60) { truncated = true; return }
            if (node.isPassword) return
            val labels = listOf(node.text, node.contentDescription, node.viewIdResourceName)
            if (node.isVisibleToUser && node.isEnabled && labels.any { normalizeLabel(it?.toString().orEmpty()) == target }) {
                matches.add(AccessibilityNodeInfo.obtain(node))
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                try { collect(child, depth + 1) } finally { child.recycle() }
            }
        }
        try {
            collect(root, 0)
            if (truncated) return ActionResult(false, "AMBIGUOUS_TARGET", "Screen is too large to resolve safely.")
            if (matches.size != 1) return ActionResult(false,
                if (matches.isEmpty()) "NODE_MISSING" else "AMBIGUOUS_TARGET",
                "An exact, unique visible target is required.")
            val node = matches.single()
            val context = getNodeContext(node)
            var candidate: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
            while (candidate != null) {
                val current = candidate
                try {
                    if (current.windowId != root.windowId || current.packageName != root.packageName ||
                        !current.isEnabled || !current.isVisibleToUser) break
                    if (current.isClickable) {
                        val success = current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        return ActionResult(success, if (success) "SUCCESS" else "ACTION_FAILED", nodeContext = context)
                    }
                    if (current == root) break
                    candidate = current.parent
                } finally { current.recycle() }
            }
            return ActionResult(false, "NOT_CLICKABLE", "Matched element has no enabled click action.", nodeContext = context)
        } finally {
            matches.forEach { it.recycle() }
            root.recycle()
        }
    }

    private fun normalizeLabel(value: String): String = java.text.Normalizer.normalize(value,
        java.text.Normalizer.Form.NFKC).trim().lowercase(java.util.Locale.ROOT)

    private fun getNodeContext(node: AccessibilityNodeInfo): JSONObject {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return JSONObject().apply {
            put("text", node.text ?: "")
            put("content_description", node.contentDescription ?: "")
            put("resource_id", node.viewIdResourceName ?: "")
            put("class_name", node.className ?: "")
            put("bounds", rect.toShortString())
            put("is_clickable", node.isClickable)
            put("is_editable", node.isEditable)
            put("is_visible", node.isVisibleToUser)
            put("is_enabled", node.isEnabled)
            put("is_focused", node.isFocused)
        }
    }

    private suspend fun dispatchAwait(gesture: GestureDescription): Boolean =
        withTimeoutOrNull(2500) {
            suspendCancellableCoroutine { continuation ->
                val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(true)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }, android.os.Handler(mainLooper))
                if (!accepted && continuation.isActive) continuation.resume(false)
            }
        } ?: false

    private suspend fun clickAtNormalized(normalizedX: Double, normalizedY: Double): ActionResult {
        if (!normalizedX.isFinite() || !normalizedY.isFinite() || normalizedX !in 0.0..1.0 || normalizedY !in 0.0..1.0)
            return ActionResult(false, "INVALID_ARGUMENT", "Tap coordinates are outside the screen.")
        val metrics = resources.displayMetrics
        val path = Path().apply { moveTo((normalizedX * (metrics.widthPixels - 1)).toFloat(),
            (normalizedY * (metrics.heightPixels - 1)).toFloat()) }
        val success = dispatchAwait(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 100)).build())
        return ActionResult(success, if (success) "SUCCESS" else "GESTURE_FAILED")
    }

    // 2. Launch external apps safely
    private fun launchApp(packageName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(intent)
            Log.d("AccessibilityAgent", "Successfully launched: $packageName")
            true
        } catch (e: Exception) {
            Log.e("AccessibilityAgent", "Failed to launch $packageName", e)
            false
        }
    }

    private fun openAppByPackage(packageName: String?, appName: String? = null): ActionResult {
        var targetPackage = packageName

        // 1. Resolve package name dynamically if not provided or if direct launch fails
        if (targetPackage.isNullOrBlank() && !appName.isNullOrBlank()) {
            targetPackage = AppResolver.findPackageByLabel(this, appName)
        }

        // 2. Attempt launch with resolved or provided package
        if (!targetPackage.isNullOrBlank()) {
            if (launchApp(targetPackage)) {
                return ActionResult(true, "SUCCESS", packageLaunched = targetPackage)
            }
        }
        
        // 3. Fallback: Query all installed applications (Safety net if queryIntentActivities missed it)
        if (!appName.isNullOrBlank()) {
            Log.d("AccessibilityAgent", "Standard launch failed, querying all installed apps for: '$appName'")
            val apps = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
            for (appInfo in apps) {
                val label = appInfo.loadLabel(packageManager).toString()
                if (label.equals(appName, ignoreCase = true)) {
                    val foundPackage = appInfo.packageName
                    if (launchApp(foundPackage)) {
                        return ActionResult(true, "SUCCESS", packageLaunched = foundPackage)
                    }
                }
            }
        }

        return ActionResult(false, "FAILED", "App with label '$appName' not found or not launchable.")
    }

    suspend fun swipeUpToOpenDrawer(): Boolean {
        val metrics = resources.displayMetrics
        val path = Path().apply {
            moveTo(metrics.widthPixels / 2f, metrics.heightPixels * 0.85f)
            lineTo(metrics.widthPixels / 2f, metrics.heightPixels * 0.15f)
        }
        return dispatchAwait(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build())
    }

    suspend fun scrollLauncherPage(direction: String): Boolean {
        if (direction !in listOf("LEFT", "RIGHT")) return false
        val metrics = resources.displayMetrics
        val path = Path().apply {
            moveTo(metrics.widthPixels * if (direction == "RIGHT") 0.2f else 0.8f, metrics.heightPixels / 2f)
            lineTo(metrics.widthPixels * if (direction == "RIGHT") 0.8f else 0.2f, metrics.heightPixels / 2f)
        }
        return dispatchAwait(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build())
    }

    // Typing only edits the focused field; submission requires a separate verified directive.
    fun typeTextIntoFocusedNode(textToType: String): ActionResult {
        val root = rootInActiveWindow ?: return ActionResult(false, "NODE_MISSING", "No active window.")
        val target = try { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } finally { root.recycle() }
            ?: return ActionResult(false, "NODE_MISSING", "Select an input field first.")
        try {
            if (!target.isEditable || !target.isEnabled || !target.isVisibleToUser || target.isPassword)
                return ActionResult(false, "INVALID_TARGET", "The focused field cannot be edited safely.")
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
            }
            val success = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            return ActionResult(success, if (success) "SUCCESS" else "ACTION_FAILED", nodeContext = getNodeContext(target))
        } finally { target.recycle() }
    }

    fun performScroll(direction: String): ActionResult {
        val action = when (direction.uppercase(java.util.Locale.ROOT)) {
            "BACKWARD", "UP" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            "FORWARD", "DOWN" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else -> return ActionResult(false, "INVALID_ARGUMENT", "Scroll direction is required.")
        }
        val root = rootInActiveWindow ?: return ActionResult(false, "NODE_MISSING", "No active window.")
        val matches = mutableListOf<AccessibilityNodeInfo>()
        var visited = 0
        var truncated = false
        fun collect(node: AccessibilityNodeInfo, depth: Int) {
            if (++visited > 2000 || depth > 60) { truncated = true; return }
            if (node.isScrollable && node.isVisibleToUser && node.isEnabled)
                matches.add(AccessibilityNodeInfo.obtain(node))
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                try { collect(child, depth + 1) } finally { child.recycle() }
            }
        }
        try {
            collect(root, 0)
            if (truncated || matches.size != 1)
                return ActionResult(false, "AMBIGUOUS_TARGET", "One visible scroll container is required.")
            val target = matches.single()
            val success = target.performAction(action)
            return ActionResult(success, if (success) "SUCCESS" else "ACTION_FAILED", nodeContext = getNodeContext(target))
        } finally {
            matches.forEach { it.recycle() }
            root.recycle()
        }
    }

    private fun sendFeedbackAfterAction(
        result: ActionResult,
        actionType: String,
        targetNode: String?,
        targetPackage: String? = null,
        immediate: Boolean = false,
        debounce: Boolean = false,
        capturedTaskId: String? = currentTaskId,
        capturedOriginalIntent: String? = currentOriginalIntent
    ) {
        val feedbackDirectiveId = executedDirectiveId
        val beforeContent = snapshotContent
        serviceScope.launch {
            if (capturedTaskId == null || capturedTaskId != currentTaskId || capturedTaskId in cancelledTasks) return@launch
            if (debounce) {
                Log.d("AccessibilityAgent", "Debouncing feedback payload by 1200ms to allow UI settlement...")
                delay(1200)
            }

            if (!immediate) {
                // Wait for UI to settle: either by event or timeout
                windowChangeDeferred = CompletableDeferred()
                withTimeoutOrNull(2000) {
                    windowChangeDeferred?.await()
                }
                windowChangeDeferred = null
                
                // Requirement: Wait at least 600ms for TYPE_WINDOW_STATE_CHANGED settlement or animations
                delay(600)
            }
            
            // Scrape enriched screen state after the specified settlement delay
            if (capturedTaskId != currentTaskId || capturedTaskId in cancelledTasks) return@launch
            val screenState = captureScreenStateWithRetry()
            if (capturedTaskId != currentTaskId || capturedTaskId in cancelledTasks) return@launch
            
            var finalSuccess = result.success
            var finalStatus = result.status
            var finalErrorMessage = result.errorMessage
            val afterContent = screenState.optJSONArray("screenElements")?.toString().orEmpty() + screenState.optString("current_package_name")
            if (finalSuccess && !immediate && afterContent == beforeContent) {
                finalSuccess = false
                finalStatus = "UNVERIFIED_ACTION"
                finalErrorMessage = "No observable screen change after the action."
            }
            val attemptKey = "$actionType:${targetNode ?: targetPackage ?: ""}"
            val executionAttempt = if (result.success) {
                executionAttempts.remove(attemptKey)
                0
            } else {
                (executionAttempts[attemptKey] ?: 0) + 1
            }.also { if (!result.success) executionAttempts[attemptKey] = it }

            // Verification: Ensure requested app is indeed in foreground (only if not immediate)
            if (!immediate && actionType == "OPEN_APP" && targetPackage != null && result.success) {
                val currentPackage = rootInActiveWindow?.packageName?.toString() ?: ""
                if (currentPackage != targetPackage) {
                    finalSuccess = false
                    finalStatus = "TRANSITION_FAILED"
                    finalErrorMessage = "App transition failed. Current package: '$currentPackage', Expected: '$targetPackage'"
                    Log.w("AccessibilityAgent", finalErrorMessage)
                }
            }

            // Ensure we only send SUCCESS if we actually have active screen elements in Phase 1 structure
            val elements = screenState.optJSONArray("screenElements")
            if (!immediate && finalSuccess && (elements == null || elements.length() == 0)) {
                finalSuccess = false
                finalStatus = "EMPTY_UI_STATE"
                finalErrorMessage = "Action appeared successful but no UI elements were captured after settlement."
                Log.w("AccessibilityAgent", finalErrorMessage)
            }

            val payload = JSONObject().apply {
                put("type", "USER_INTENT_FEEDBACK")
                put("executed_directive_id", feedbackDirectiveId)
                put("task_id", capturedTaskId ?: "")
                put("original_intent", capturedOriginalIntent ?: "")
                put("action_status", if (finalSuccess) "SUCCESS" else "FAILED")
                
                put("status", finalStatus)
                put("action", actionType)
                put("target_action", actionType)
                put("target_node", targetNode ?: "")
                put("execution_attempt", executionAttempt)
                if (targetPackage != null) put("target_package", targetPackage)
                if (result.nodeContext != null) put("node_context", result.nodeContext)

                if (!finalSuccess) {
                    put("failure_reason", finalErrorMessage ?: finalStatus)
                    put("error_message", finalErrorMessage ?: finalStatus)
                }

                put("timestamp", System.currentTimeMillis())
            }
            attachScreenContext(payload, screenState)
            
            Log.d("AccessibilityAgent", "Dispatching execution feedback")
            val sendSuccess = webSocketManager?.sendPayload(payload) ?: false
            if (!sendSuccess) {
                Log.e("AccessibilityAgent", "CRITICAL: Feedback payload failed to send. Task ID: $capturedTaskId")
            }
        }
    }

    // --- Screen State Extraction (Task 5 Phase 1 - Robustified) ---

    private suspend fun captureScreenStateWithRetry(): JSONObject {
        var retries = 5 // Increased retries to handle slow-loading apps or animations
        var finalResult = JSONObject()
        
        // Initial debounce/delay for UI settlement after action
        delay(500)

        while (retries > 0) {
            val currentBatch = JSONArray()
            // Reset metadata for each attempt
            isInputFocusedInCapture = false
            focusedHintInCapture = null
            activePackageInCapture = null

            // Prioritize rootInActiveWindow for the main app content
            val activeRoot = rootInActiveWindow
            val windowsList = windows
            
            var nodesCaptured = 0

            if (activeRoot != null) {
                val pkg = activeRoot.packageName?.toString() ?: ""
                activePackageInCapture = pkg
                if (!pkg.contains("com.android.systemui", ignoreCase = true)) {
                    traverseAndExtract(activeRoot, currentBatch)
                    nodesCaptured = currentBatch.length()
                }
                activeRoot.recycle()
            }

            // If active root didn't give us much, or to be thorough, check other windows
            if (nodesCaptured == 0 && windowsList.isNotEmpty()) {
                for (window in windowsList) {
                    val root = window.root ?: continue
                    val pkg = root.packageName?.toString() ?: ""
                    if (pkg.contains("com.android.systemui", ignoreCase = true)) {
                        root.recycle()
                        continue
                    }
                    traverseAndExtract(root, currentBatch)
                    root.recycle()
                }
            }

            if (currentBatch.length() > 0) {
                finalResult = JSONObject().apply {
                    put("screen_revision", screenRevision)
                    put("screenElements", currentBatch)
                    put("current_package_name", activePackageInCapture ?: "")
                    put("active_input_focused", isInputFocusedInCapture)
                    put("focused_hint", focusedHintInCapture ?: JSONObject.NULL)
                }
                Log.d("AccessibilityAgent", "Successfully captured ${currentBatch.length()} elements.")
                break
            }
            
            Log.d("AccessibilityAgent", "UI extraction returned 0 elements, retrying... ($retries left)")
            delay(400) // Increased poll interval for stability
            retries--
        }

        // Return empty structure if all retries fail
        if (finalResult.length() == 0) {
            Log.w("AccessibilityAgent", "Failed to capture any UI elements after all retries.")
            finalResult = JSONObject().apply {
                put("screen_revision", screenRevision)
                put("screenElements", JSONArray())
                put("current_package_name", activePackageInCapture ?: "")
                put("active_input_focused", false)
                put("focused_hint", JSONObject.NULL)
            }
        }
        
        return finalResult
    }

    private suspend fun attachScreenContext(payload: JSONObject, screenState: JSONObject) {
        capturedRevision = screenState.optLong("screen_revision", -1)
        snapshotTime = android.os.SystemClock.elapsedRealtime()
        snapshotToken = java.util.UUID.randomUUID().toString()
        snapshotContent = screenState.optJSONArray("screenElements")?.toString().orEmpty() + screenState.optString("current_package_name")
        payload.put("screen_token", snapshotToken)
        val elements = screenState.optJSONArray("screenElements") ?: JSONArray()
        payload.put("screen_state", elements)
        payload.put("screenElements", elements)
        payload.put("current_package_name", screenState.optString("current_package_name"))
        payload.put("current_app_package", screenState.optString("current_package_name"))
        payload.put("active_input_focused", screenState.optBoolean("active_input_focused"))
        val hint = screenState.optString("focused_hint")
        if (hint.isNotBlank() && hint != "null") {
            payload.put("focused_hint", hint)
        }
        if (elements.length() == 0) {
            val screenshot = captureScreenshotBase64()
            if (!screenshot.isNullOrBlank()) {
                payload.put("screenshot_base64", screenshot)
            }
        }
    }

    private suspend fun captureScreenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.w("AccessibilityAgent", "Screenshot capture requires API 30+; skipping Service 03 fallback image.")
            return null
        }
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val buffer = screenshot.hardwareBuffer
                        val bitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            ?.copy(Bitmap.Config.ARGB_8888, false)
                        buffer.close()
                        if (bitmap == null) {
                            continuation.resume(null)
                            return
                        }
                        val maxWidth = 720
                        val scaled = if (bitmap.width > maxWidth) {
                            val height = (bitmap.height.toFloat() / bitmap.width * maxWidth).toInt().coerceAtLeast(1)
                            Bitmap.createScaledBitmap(bitmap, maxWidth, height, true)
                        } else {
                            bitmap
                        }
                        val out = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 55, out)
                        continuation.resume(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
                    } catch (e: Exception) {
                        Log.e("AccessibilityAgent", "Failed to encode screenshot for Service 03", e)
                        continuation.resume(null)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    Log.w("AccessibilityAgent", "takeScreenshot failed errorCode=$errorCode")
                    continuation.resume(null)
                }
            })
        }
    }

    private fun traverseAndExtract(rootNode: AccessibilityNodeInfo, array: JSONArray) {
        val stack = mutableListOf<AccessibilityNodeInfo>()
        stack.add(AccessibilityNodeInfo.obtain(rootNode))

        while (stack.isNotEmpty()) {
            val node = stack.removeAt(stack.size - 1)
            val nodePackage = node.packageName?.toString() ?: ""
            if (node.isPassword) { node.recycle(); continue }

            // 1. SYSTEM UI FILTERING - Skip nodes from SystemUI or overlays
            if (nodePackage.contains("com.android.systemui", ignoreCase = true)) {
                node.recycle()
                continue
            }

            // 2. ENRICHED METADATA EXTRACTION
            if (activePackageInCapture == null && nodePackage.isNotEmpty()) {
                activePackageInCapture = nodePackage
            }

            if (node.isEditable && node.isFocused) {
                isInputFocusedInCapture = true
                focusedHintInCapture = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    node.hintText?.toString() ?: node.text?.toString()
                } else {
                    node.text?.toString()
                }
            }

            val nodeObj = JSONObject().apply {
                put("text", node.text?.toString() ?: "")
                put("content_description", node.contentDescription?.toString() ?: "")
                put("resource_id", node.viewIdResourceName ?: "")
                put("class_name", node.className?.toString() ?: "")
                put("package_name", nodePackage)
                put("is_clickable", node.isClickable)
                put("is_editable", node.isEditable)
                put("is_focused", node.isFocused)
                put("is_scrollable", node.isScrollable)
                put("is_visible", node.isVisibleToUser)
                put("is_enabled", node.isEnabled)
                put("is_checked", node.isChecked)
                put("is_selected", node.isSelected)

                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                // Use standard [left,top][right,bottom] or explicit keys for backend clarity
                put("bounds", JSONObject().apply {
                    put("left", bounds.left)
                    put("top", bounds.top)
                    put("right", bounds.right)
                    put("bottom", bounds.bottom)
                })
            }
            array.put(nodeObj)

            // Add children to stack in reverse order to maintain DFS left-to-right order if needed, 
            // but standard DFS is fine here.
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    stack.add(child)
                }
            }
            node.recycle()
        }
    }
}
