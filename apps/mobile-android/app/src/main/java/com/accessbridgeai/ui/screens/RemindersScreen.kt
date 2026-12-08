package com.accessbridgeai.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.accessbridgeai.data.ReminderRepository
import com.accessbridgeai.data.ReminderDataSource
import com.accessbridgeai.data.ReminderTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.TimeZone
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.accessbridgeai.ReminderNotifications

@Composable
fun RemindersScreen(onBack:()->Unit,dataSource:ReminderDataSource?=null) {
    val context=LocalContext.current
    val repository=remember(dataSource) {dataSource ?: ReminderRepository(context)}
    val scope=rememberCoroutineScope()
    var rows by remember {mutableStateOf(emptyList<JSONObject>())}
    var medicine by remember {mutableStateOf("")}
    var dose by remember {mutableStateOf("")}
    var time by remember {mutableStateOf("")}
    val zone=remember {TimeZone.getDefault().id}
    var recurrence by remember {mutableStateOf("none")}
    var review by remember {mutableStateOf<JSONObject?>(null)}
    var cancelling by remember {mutableStateOf<JSONObject?>(null)}
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    var loaded by remember {mutableStateOf(false)}
    val notifications=remember {ReminderNotifications(context)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {granted->
        message=if(granted) "Reminder notifications enabled." else "Notifications are disabled. Due reminders remain visible here."
    }
    LaunchedEffect(rows,loaded) { if(loaded)try {notifications.sync(rows)} catch(_:Exception) {message="Schedules loaded. Device notifications could not be scheduled; check Android settings."} }
    suspend fun reload() {rows=repository.list();loaded=true}
    fun run(action:suspend ()->Unit) {
        if(busy)return
        busy=true;message=""
        scope.launch {try {action()} catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.message ?: "Reminders unavailable. Please retry."} finally {busy=false}}
    }
    LaunchedEffect(Unit) { run {reload()} }
    if(cancelling!=null) AlertDialog(onDismissRequest={if(!busy)cancelling=null},
        title={Text("Cancel this reminder?")},text={Text(cancelling!!.getString("medicine_name")+"\n"+cancelling!!.getString("dose_text"))},
        confirmButton={TextButton(onClick={run {repository.cancel(cancelling!!);cancelling=null;reload();message="Reminder cancelled."}},enabled=!busy){Text("Confirm cancellation")}},
        dismissButton={TextButton(onClick={cancelling=null},enabled=!busy){Text("Keep reminder")}})
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        TextButton(onClick=onBack,enabled=!busy,modifier=Modifier.heightIn(min=48.dp)){Text("Back")}
        Text("Medication reminders",style=MaterialTheme.typography.headlineMedium)
        OutlinedButton(onClick={if(Build.VERSION.SDK_INT>=33)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else message="Check notification permissions in Android settings."},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Enable reminder notifications")}
        Text("Android may delay notifications to save battery. Due reminders remain visible below.")
        Text("Enter the medicine and dose from your existing instructions. AccessBridge does not choose or change your treatment.")
        if(review==null) {
            OutlinedTextField(medicine,{medicine=it},label={Text("Medicine name")},enabled=!busy,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(dose,{dose=it},label={Text("Dose exactly as instructed")},enabled=!busy,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(time,{time=it},label={Text("First reminder: YYYY-MM-DD HH:mm")},enabled=!busy,modifier=Modifier.fillMaxWidth())
            Text("Timezone: $zone")
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("none" to "Once","daily" to "Daily","weekly" to "Weekly").forEach {(code,label)->
                    FilterChip(selected=recurrence==code,onClick={recurrence=code},label={Text(label)},enabled=!busy,modifier=Modifier.heightIn(min=48.dp))
                }
            }
            Button(onClick={run {
                val at=ReminderTime.parseLocal(time,zone)
                review=repository.preview(JSONObject().put("medicine_name",medicine).put("dose_text",dose)
                    .put("scheduled_at",ReminderTime.iso(at)).put("timezone",zone).put("recurrence",recurrence))
            }},enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)){Text("Review reminder")}
        } else {
            val details=review!!.getJSONObject("details")
            Text("Review before saving",style=MaterialTheme.typography.titleLarge)
            Text("${details.getString("medicine_name")}\n${details.getString("dose_text")}\n$time ($zone)\nRepeats: ${details.getString("recurrence")}")
            Text("Review expires at ${review!!.getString("expires_at")}. No reminder is saved until you confirm.")
            Button(onClick={run {
                repository.confirm(review!!.getString("challenge_id"));review=null
                message="Reminder saved. Notification delivery depends on this device's settings."
                reload()
            }},enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)){Text("Confirm and save")}
            OutlinedButton(onClick={review=null},enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)){Text("Edit or cancel")}
        }
        if(busy) CircularProgressIndicator()
        if(message.isNotBlank()) Text(message,style=MaterialTheme.typography.bodyLarge)
        HorizontalDivider()
        Text("Your schedules",style=MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick={run {reload()}},enabled=!busy,modifier=Modifier.heightIn(min=48.dp)){Text("Refresh")}
        if(rows.isEmpty()&&!busy) Text("No reminders loaded.")
        rows.forEach { row->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(row.getString("medicine_name"),style=MaterialTheme.typography.titleMedium)
                    Text(row.getString("dose_text"))
                    Text("${ReminderTime.display(row.getString("scheduled_at"),row.getString("timezone"))} (${row.getString("timezone")}) · ${row.getString("recurrence")}")
                    val overdue=row.getString("status")=="scheduled" && ReminderTime.parseInstant(row.getString("scheduled_at"))<System.currentTimeMillis()
                    Text(if(overdue) "Overdue — no dose recorded" else "Status: ${row.getString("status")}")
                    if(row.getString("status")=="scheduled") {
                        OutlinedButton(onClick={cancelling=row},enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Cancel reminder")}
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            listOf("taken" to "Mark taken","skipped" to "Mark skipped").forEach {(value,label)->
                                OutlinedButton(onClick={run {repository.record(row,value);reload();message="Dose recorded as $value."}},enabled=!busy,
                                    modifier=Modifier.weight(1f).heightIn(min=56.dp)){Text(label)}
                            }
                        }
                    }
                }
            }
        }
    }
}
