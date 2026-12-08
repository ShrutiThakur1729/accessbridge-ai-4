package com.accessbridgeai.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.accessbridgeai.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.concurrent.TimeUnit

class AuthSession(context: Context) {
    private companion object { val profileSyncMutex = Mutex() }
    private class AuthRequestException(val status: Int) : IllegalStateException("Sign-in failed. Check the code or try again later.")
    private val prefs = context.getSharedPreferences("auth_session", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey("accessbridge-session", null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("accessbridge-session", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun read(): JSONObject? = runCatching {
        val bytes = Base64.decode(prefs.getString("sealed", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0,12)))
        JSONObject(String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)), Charsets.UTF_8))
    }.getOrNull()
    private fun save(data: JSONObject) {
        if (!data.has("expires_at")) data.put("expires_at", System.currentTimeMillis()/1000 + data.optLong("expires_in",3600))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key())
        prefs.edit().putString("sealed",Base64.encodeToString(cipher.iv + cipher.doFinal(data.toString().toByteArray()),Base64.NO_WRAP)).apply()
    }
    fun token(): String? = read()?.takeIf { it.optLong("expires_at") > System.currentTimeMillis()/1000 + 30 }?.optString("access_token")?.takeIf { it.isNotBlank() }
    fun clear() { prefs.edit().clear().apply() }
    private suspend fun post(path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        check(BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()) { "Sign-in is not configured." }
        val request = Request.Builder().url(BuildConfig.SUPABASE_URL + "/auth/v1/" + path)
            .header("apikey",BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use {
            if (!it.isSuccessful) throw AuthRequestException(it.code)
            JSONObject(it.body?.string() ?: "{}")
        }
    }
    suspend fun requestOtp(phone: String) { post("otp",JSONObject().put("phone",phone).put("create_user",true)) }
    suspend fun verifyOtp(phone: String, code: String) {
        val result = post("verify",JSONObject().put("phone",phone).put("token",code).put("type","sms"))
        check(result.optString("access_token").isNotBlank()); save(result)
    }
    suspend fun refresh(): Boolean {
        val refresh = read()?.optString("refresh_token")?.takeIf { it.isNotBlank() } ?: return false
        return try { save(post("token?grant_type=refresh_token",JSONObject().put("refresh_token",refresh))); true }
        catch (e: CancellationException) { throw e }
        catch (e: AuthRequestException) { if (e.status == 400 || e.status == 401) clear(); false }
        catch (_: Exception) { false }
    }
    suspend fun syncProfile(profile: UserProfile?, spoken: String, response: String) = profileSyncMutex.withLock { withContext(Dispatchers.IO) {
        val session=read() ?: error("Sign in required")
        val owner=session.getJSONObject("user").getString("id")
        val access=token() ?: error("Session expired")
        val rows=listOf("profiles" to JSONObject().put("owner_id",owner).put("display_name",profile?.name ?: ""),
            "language_preferences" to JSONObject().put("owner_id",owner).put("spoken_language",spoken).put("response_language",response))
        for ((table,body) in rows) {
            coroutineContext.ensureActive()
            val request=Request.Builder().url(BuildConfig.SUPABASE_URL+"/rest/v1/$table?on_conflict=owner_id")
                .header("apikey",BuildConfig.SUPABASE_PUBLISHABLE_KEY).header("Authorization","Bearer $access")
                .header("Prefer","resolution=merge-duplicates")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            client.newCall(request).execute().use { check(it.isSuccessful) { "Profile sync unavailable. Please retry." } }
        }
    } }
}
