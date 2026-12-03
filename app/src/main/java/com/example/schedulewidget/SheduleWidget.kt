package com.example.schedulewidget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.appwidget.*
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import androidx.work.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WidgetData(
    val title: String = "НЕТ СЕТИ",
    val time: String = "",
    val subject: String = "Проверьте интернет",
    val hint: String = "",
    val upcoming: String = ""
)

object ScheduleRepository {
    // Ссылка вынесена прямо сюда, в одну строчку
    private val jsonUrl = "https://cdn.jsdelivr.net/gh/trionirooo/schedule@main/schedule.json"

    fun refresh(ctx: Context) {
        try {
            val conn = URL(jsonUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "GET"
            
            if (conn.responseCode == 200) {
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                File(ctx.filesDir, "schedule.json").writeText(raw)
            }
            conn.disconnect()
        } catch (e: Exception) {
            // Ошибка сети, покажем кэш
        }
    }

    fun loadData(ctx: Context): WidgetData {
        val f = File(ctx.filesDir, "schedule.json")
        if (!f.exists()) return WidgetData()
        
        return try {
            val root = JSONObject(f.readText())
            WidgetData(
                title = root.optString("title", "СЕГОДНЯ"),
                time = root.optString("time", ""),
                subject = root.optString("subject", ""),
                hint = root.optString("hint", ""),
                upcoming = root.optString("upcoming", "")
            )
        } catch (e: Exception) {
            WidgetData(title = "ОШИБКА", subject = "Ошибка чтения")
        }
    }
}

class ScheduleWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val cached = withContext(Dispatchers.IO) { ScheduleRepository.loadData(context) }
        provideContent { WidgetContent(cached) }
        withContext(Dispatchers.IO) { ScheduleRepository.refresh(context) }
    }
}

@Composable
private fun WidgetContent(data: WidgetData) {
    Row(
        modifier = GlanceModifier.fillMaxSize().background(Color(0xFFC08538)).cornerRadius(24.dp).padding(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = GlanceModifier.defaultWeight().padding(end = 8.dp)) {
            Text(data.title, style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.8f)), fontSize = 11.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.padding(bottom = 6.dp))
            
            if (data.time.isNotBlank()) {
                Text(data.time, style = TextStyle(color = ColorProvider(Color.White), fontSize = 22.sp, fontWeight = FontWeight.Bold))
            }
            if (data.subject.isNotBlank()) {
                Text(data.subject, style = TextStyle(color = ColorProvider(Color.White), fontSize = 14.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.padding(top = 2.dp))
            }
            if (data.hint.isNotBlank()) {
                Text(data.hint, style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.8f)), fontSize = 11.sp), modifier = GlanceModifier.padding(top = 2.dp))
            }
        }

        if (data.upcoming.isNotBlank()) {
            Box(modifier = GlanceModifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.2f)).padding(end = 8.dp)) {}
            
            Column(modifier = GlanceModifier.defaultWeight().padding(start = 8.dp)) {
                Text(data.upcoming, style = TextStyle(color = ColorProvider(Color.White), fontSize = 11.sp), maxLines = 5)
            }
        }
    }
}

class ScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ScheduleWidget()
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val req = PeriodicWorkRequestBuilder<ScheduleRefreshWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("schedule_refresh", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class ScheduleRefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        withContext(Dispatchers.IO) { ScheduleRepository.refresh(applicationContext) }
        ScheduleWidget().updateAll(applicationContext)
        return Result.success()
    }
}
