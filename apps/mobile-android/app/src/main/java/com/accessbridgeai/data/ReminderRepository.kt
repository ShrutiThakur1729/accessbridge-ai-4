package com.accessbridgeai.data

import android.content.Context
import com.accessbridgeai.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

interface ReminderDataSource {
    suspend fun list():List<JSONObject>
    suspend fun preview(details:JSONObject):JSONObject
    suspend fun confirm(token:String):JSONObject
    suspend fun record(row:JSONObject,status:String):JSONObject
    suspend fun cancel(row:JSONObject):JSONObject
}
class ReminderRepository(context: Context):ReminderDataSource {
    private val auth=AuthSession(context)
    private val client=OkHttpClient.Builder().callTimeout(20,TimeUnit.SECONDS).build()
    private val base=BuildConfig.GATEWAY_URL.replaceFirst("wss://","https://").replaceFirst("ws://","http://").trimEnd('/')+"/api/reminders"
    private suspend fun request(path:String, body:JSONObject?=null):String=withContext(Dispatchers.IO) {
        check(BuildConfig.DEBUG || base.startsWith("https://")) { "Secure reminder service is not configured." }
        if(auth.token()==null) auth.refresh()
        val token=auth.token() ?: error("Sign in again to use reminders.")
        val builder=Request.Builder().url(base+path).header("Authorization","Bearer $token")
        if(body!=null) builder.post(body.toString().toRequestBody("application/json".toMediaType()))
        client.newCall(builder.build()).execute().use {
            val text=it.body?.string() ?: ""
            check(it.isSuccessful) { if(it.code==401) "Sign in again to use reminders." else "Could not save or load reminders. Check the details and retry." }
            text
        }
    }
    override suspend fun list():List<JSONObject> {
        val result=mutableListOf<JSONObject>()
        for(offset in 0..10000 step 100) {
            val rows=JSONArray(request("?offset=$offset"))
            for(i in 0 until rows.length())result.add(rows.getJSONObject(i))
            if(rows.length()<100)return result
        }
        error("Too many schedules to load. No device reminder settings were changed.")
    }
    override suspend fun preview(details:JSONObject)=JSONObject(request("/preview",details))
    override suspend fun confirm(token:String)=row(request("/confirm",JSONObject().put("challenge_id",token).put("confirmed",true)))
    override suspend fun record(row:JSONObject,status:String)=row(request("/${row.getString("id")}/doses",JSONObject().put("due_at",row.getString("scheduled_at")).put("status",status)))
    override suspend fun cancel(row:JSONObject)=row(request("/${row.getString("id")}/cancel",JSONObject().put("due_at",row.getString("scheduled_at")).put("confirmed",true)))
    private fun row(text:String):JSONObject=if(text.trimStart().startsWith("[")) JSONArray(text).getJSONObject(0) else JSONObject(text)
}
