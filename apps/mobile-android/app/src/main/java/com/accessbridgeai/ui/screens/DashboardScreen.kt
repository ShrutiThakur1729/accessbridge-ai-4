  package com.accessbridgeai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.accessbridgeai.data.SessionManager
import com.accessbridgeai.data.AuthSession
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.accessbridgeai.data.UserProfile

@Composable
fun DashboardScreen(
    userProfile: UserProfile?,
    isAccessibilityEnabled: Boolean,
    isBatteryOptimizationIgnored: Boolean = true,
    isConnected: Boolean = false,
    partialTranscript: String = "",
    speechState: String = "IDLE",
    onEnableAccessibility: () -> Unit,
    onIgnoreBatteryOptimization: () -> Unit = {},
    onMicClick: () -> Unit,
    onReminders: () -> Unit = {},
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val session = remember(context) { SessionManager(context) }
    var spokenLanguage by remember { mutableStateOf(session.spokenLanguage) }
    var responseLanguage by remember { mutableStateOf(session.selectedLanguage ?: "en") }
    var languageStatus by remember { mutableStateOf("") }
    LaunchedEffect(spokenLanguage, responseLanguage) {
        if (session.isLoggedIn) {
            try {
                AuthSession(context).syncProfile(session.getUserProfile(), spokenLanguage, responseLanguage)
                languageStatus = ""
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { languageStatus = "Language settings saved on this device. Cloud sync unavailable." }
        }
    }
    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Person, contentDescription = null)
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = userProfile?.name ?: "User",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        if (isConnected) Color(0xFF4CAF50) else Color(0xFFF44336),
                                        CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isConnected) "Connected" else "Disconnected",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                IconButton(onClick = onLogout) {
                    Icon(Icons.Default.Settings, contentDescription = "Sign out")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Button(onClick=onReminders,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text("Medication reminders") }
            if (!isAccessibilityEnabled) {
                Surface(
                    color = Color(0xFFFFF3E0),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, tint = Color(0xFFEF6C00))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Accessibility Service Disabled",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFE65100),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Enable it to allow the assistant to interact with other apps.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFEF6C00)
                            )
                        }
                        Button(
                            onClick = onEnableAccessibility,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Enable", fontSize = 12.sp)
                        }
                    }
                }
            }

            if (!isBatteryOptimizationIgnored) {
                Surface(
                    color = Color(0xFFE8EAF6),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, tint = Color(0xFF3F51B5))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Battery Optimization Active",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFF283593),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Disable to prevent service termination in background.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF3F51B5)
                            )
                        }
                        Button(
                            onClick = onIgnoreBatteryOptimization,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3F51B5)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Fix", fontSize = 12.sp)
                        }
                    }
                }
            }

            LanguageChoice("I speak", spokenLanguage, speechState == "IDLE") {
                session.spokenLanguage = it
                spokenLanguage = it
            }
            LanguageChoice("Reply language", responseLanguage, speechState == "IDLE") {
                session.selectedLanguage = it
                responseLanguage = it
            }
            if (languageStatus.isNotEmpty()) Text(languageStatus, style = MaterialTheme.typography.bodySmall)
            Spacer(modifier = Modifier.height(24.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(200.dp)
            ) {
                // Outer glow effect (simplified)
                Surface(
                    shape = CircleShape,
                    color = Color(0xFFE3F2FD),
                    modifier = Modifier.fillMaxSize()
                ) {}
                
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF2196F3),
                    modifier = Modifier
                        .size(140.dp)
                        .clickable { onMicClick() },
                    shadowElevation = 8.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Mic,
                            contentDescription = "Speak",
                            modifier = Modifier.size(64.dp),
                            tint = Color.White
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
            if (speechState == "REVIEW_TRANSCRIPT") {
                Text("Check medicine names, dose and time before continuing.")
                Button(onClick = { com.accessbridgeai.AccessibilityAgentService.instance?.confirmTranscript() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Confirm request") }
            }
            if (speechState != "IDLE") {
                OutlinedButton(onClick = { com.accessbridgeai.AccessibilityAgentService.instance?.cancelSpeech() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Cancel speech") }
            }
            
            Text(
                text = when {
                    speechState == "RECORDING" -> "Recording — tap the microphone to finish (20 seconds maximum)"
                    speechState == "REVIEW_TRANSCRIPT" -> partialTranscript
                    speechState == "SPEAKING" -> "Assistant is speaking..."
                    speechState == "THINKING" -> "Processing..."
                    partialTranscript.isNotEmpty() -> partialTranscript
                    speechState == "LISTENING" -> "I'm listening..."
                    else -> "Ready to Listen"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            
            Text(
                text = when {
                    speechState == "LISTENING" -> "Listening..."
                    speechState == "SPEAKING" -> "Responding to your request"
                    speechState == "THINKING" -> "Finding the best way to help"
                    else -> "Tap the microphone and tell me what you need help with."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LanguageChoice(title: String, selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val languages = mapOf("en" to "English", "hi" to "हिन्दी", "mr" to "मराठी")
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text("$title: ${languages[selected] ?: selected}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            languages.forEach { (code, label) ->
                DropdownMenuItem(text = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { expanded = false; onSelect(code) })
            }
        }
    }
}
