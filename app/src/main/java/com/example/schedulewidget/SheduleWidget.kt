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
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WidgetData(
    val title: String = "Загрузка...",
    val time: String = "",
    val subject: String = "",
    val hint: String = "",
    val upcoming: String = ""
)

object ScheduleRepository {
    const val REMOTE_URL = "https://cdn.jsdelivr.net/gh/trionirooo/schedule@main/schedule.json""

        fun refresh(ctx: Context) {
        try {
            val url = java.net.URL(REMOTE_URL)
            val conn = url.openConnection()
            conn.connectTimeout = 5000 // Ждем ответ максимум 5 секунд
            conn.readTimeout = 5000
            val raw = conn.getInputStream().bufferedReader().use { it.readText() }
            File(ctx.filesDir, "schedule.json").writeText(raw)
        } catch (_: Exception) {}
    }

    fun loadData(ctx: Context): WidgetData {
        val f = File(ctx.filesDir, "schedule.json")
        if (!f.exists()) return WidgetData(title = "Обновление...")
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
            WidgetData(title = "Ошибка JSON")
        }
    }
}

class ScheduleWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        withContext(Dispatchers.IO) { ScheduleRepository.refresh(context) }
        provideContent { WidgetContent(ScheduleRepository.loadData(context)) }
    }
}

@Composable
private fun WidgetContent(data: WidgetData) {
    Row(
        modifier = GlanceModifier.fillMaxSize().background(Color(0xFFC08538)).cornerRadius(24.dp).padding(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        // ЛЕВАЯ КОЛОНКА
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

        // ПРАВАЯ КОЛОНКА (ДАЛЬШЕ)
        if (data.upcoming.isNotBlank()) {
            // Вот тут мы добавили {} в конце, чтобы исправить ошибку
            Box(modifier = GlanceModifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.2f)).padding(end = 8.dp)) {}
            
            Column(modifier = GlanceModifier.defaultWeight().padding(start = 8.dp)) {
                Text(
                    text = data.upcoming, 
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 11.sp),
                    maxLines = 5
                )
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
        ScheduleRepository.refresh(applicationContext)
        ScheduleWidget().updateAll(applicationContext)
        return Result.success()
    }
}
