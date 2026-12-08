package com.accessbridgeai.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.accessbridgeai.data.AuthSession

@Composable
fun LoginScreen(
    onLoginSuccess: (String) -> Unit,
    onNavigateToSignup: () -> Unit
) {
    var mobileNumber by remember { mutableStateOf("") }
    var otpSent by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf(false) }
    var otp by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(48.dp))
        
        Text(
            text = "Welcome Back",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        
        Text(
            text = "Choose your preferred way to access Access Bridge.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp)
        )

        Spacer(modifier = Modifier.height(48.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Phone, contentDescription = null, tint = Color(0xFF2196F3))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Mobile Number", fontWeight = FontWeight.Bold)
                }
                Text("Quick access via 6-digit OTP", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                
                Spacer(modifier = Modifier.height(16.dp))
                
                OutlinedTextField(
                    value = mobileNumber,
                    enabled = !otpSent && !busy,
                    onValueChange = { mobileNumber = it },
                    label = { Text("Mobile Number") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    prefix = { Text("+91 ") }
                )
                
                if (otpSent) {
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = otp,
                        enabled = !verified && !busy,
                        onValueChange = { otp = it },
                        label = { Text("Enter OTP") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
                
                Button(
                    enabled = !busy && mobileNumber.matches(Regex("[0-9]{10}")) && (!otpSent || verified || otp.matches(Regex("[0-9]{6}"))),
                    onClick = {
                        scope.launch {
                            busy = true; error = ""
                            try {
                                val auth = AuthSession(context)
                                if (!otpSent) { auth.requestOtp("+91$mobileNumber"); otpSent = true }
                                else {
                                    if (!verified) {
                                        auth.verifyOtp("+91$mobileNumber",otp)
                                        verified = true
                                    }
                                    val session=com.accessbridgeai.data.SessionManager(context)
                                    auth.syncProfile(session.getUserProfile(),session.spokenLanguage,session.selectedLanguage ?: "en")
                                    onLoginSuccess(mobileNumber)
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = e.message ?: "Unable to sign in" }
                            finally { busy = false }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2ECC71))
                ) {
                    Text(when { busy -> "Please wait…"; verified -> "Finish sign in"; otpSent -> "Verify & Login"; else -> "Send OTP" }, fontSize = 16.sp)
                }
                if (otpSent && !verified) {
                    TextButton(enabled = !busy, onClick = { otpSent = false; otp = ""; error = "" },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Change number or request a new code") }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
        
        Text("OR CONTINUE WITH", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        
        Spacer(modifier = Modifier.height(16.dp))
        
        OutlinedButton(
            enabled = false,
            onClick = { /* Google Sign In */ },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("Continue with Google", color = Color.Black)
        }

        Spacer(modifier = Modifier.height(24.dp))
        
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Don't have an account?", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onNavigateToSignup) {
                Text("Get Started", color = Color(0xFF2ECC71), fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.weight(1f))
        
        Surface(
            color = Color(0xFFE3F2FD),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Phone, contentDescription = null, modifier = Modifier.size(20.dp), tint = Color(0xFF2196F3))
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text("Safe & Secure", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("Your login is protected by industry standard encryption.", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
