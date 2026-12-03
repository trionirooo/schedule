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
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Pair(val number: String, val subject: String, val timeRange: String, val start: LocalTime, val end: LocalTime)
data class WidgetData(val mainTitle: String, val mainPair: Pair?, val mainHint: String, val upcoming: List<Pair>)

object ScheduleRepository {
    // ЗАМЕНИ ТВОЙ_ЛОГИН НИЖЕ!
    const val REMOTE_URL = "https://raw.githubusercontent.com/trionirooo/schedule/main/schedule.json"
    private val fmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

    fun refresh(ctx: Context) {
        try {
            val raw = java.net.URL(REMOTE_URL).readText()
            File(ctx.filesDir, "schedule.json").writeText(raw)
        } catch (_: Exception) {}
    }
    fun hasCache(ctx: Context) = File(ctx.filesDir, "schedule.json").exists()

    fun todayPairs(ctx: Context): List<Pair> {
        val f = File(ctx.filesDir, "schedule.json")
        if (!f.exists()) return emptyList()
        try {
            val root = JSONObject(f.readText())
            val arr = root.optJSONArray("pairs") ?: return emptyList()
            val bells = root.getJSONObject("bells")
            val out = mutableListOf<Pair>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val num = o.optString("pair")
                val range = o.optString("time").ifBlank { bells.optString(num, "") }
                val p = range.split("-")
                if (p.size != 2) continue
                out.add(Pair(num, o.optString("text"), range, LocalTime.parse(p[0].trim(), fmt), LocalTime.parse(p[1].trim(), fmt)))
            }
            return out.sortedBy { it.start }
        } catch (e: Exception) { return emptyList() }
    }

    fun getWidgetData(ctx: Context): WidgetData {
        val now = LocalTime.now()
        val pairs = todayPairs(ctx)
        if (pairs.isEmpty()) return WidgetData("СЕГОДНЯ", null, "На сегодня всё", emptyList())

        val current = pairs.firstOrNull { now >= it.start && now < it.end }
        if (current != null) {
            val left = Duration.between(now, current.end).toMinutes()
            return WidgetData("СЕЙЧАС ИДЁТ", current, "осталось $left мин", pairs.filter { it.start > current.start })
        }

        val next = pairs.firstOrNull { it.start > now }
        if (next != null) {
            val toStart = Duration.between(now, next.start).toMinutes()
            val hint = if (toStart < 60) "через $toStart мин" else "в ${next.start}"
            return WidgetData("СЛЕДУЮЩИЙ УРОК", next, hint, pairs.filter { it.start > next.start })
        }

        return WidgetData("ПАРЫ ОКОНЧЕНЫ", null, "На сегодня всё", emptyList())
    }
}

class ScheduleWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        if (!ScheduleRepository.hasCache(context)) withContext(Dispatchers.IO) { ScheduleRepository.refresh(context) }
        provideContent { WidgetContent(ScheduleRepository.getWidgetData(context)) }
    }
}

@Composable
private fun WidgetContent(data: WidgetData) {
    Row(
        modifier = GlanceModifier.fillMaxSize().background(Color(0xFFC08538)).cornerRadius(24.dp).padding(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = GlanceModifier.defaultWeight().padding(end = 12.dp)) {
            Text(data.mainTitle, style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.8f)), fontSize = 11.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.padding(bottom = 8.dp))
            if (data.mainPair != null) {
                Text(data.mainPair.timeRange.replace("-", " – "), style = TextStyle(color = ColorProvider(Color.White), fontSize = 22.sp, fontWeight = FontWeight.Bold))
                Text(data.mainPair.subject, style = TextStyle(color = ColorProvider(Color.White), fontSize = 14.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.padding(top = 4.dp))
                Text(data.mainHint, style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.8f)), fontSize = 11.sp), modifier = GlanceModifier.padding(top = 2.dp))
            } else {
                Text(data.mainHint, style = TextStyle(color = ColorProvider(Color.White), fontSize = 16.sp, fontWeight = FontWeight.Bold))
            }
        }
        if (data.upcoming.isNotEmpty()) {
            Box(modifier = GlanceModifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.2f)).padding(end = 12.dp))
            Column(modifier = GlanceModifier.defaultWeight().padding(start = 12.dp)) {
                Text("ДАЛЬШЕ", style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.8f)), fontSize = 10.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.padding(bottom = 6.dp))
                data.upcoming.take(3).forEach { pair ->
                    Row(modifier = GlanceModifier.padding(bottom = 6.dp)) {
                        Column {
                            Text("${pair.number}. ${pair.subject}", style = TextStyle(color = ColorProvider(Color.White), fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                            Text(pair.start.toString(), style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.7f)), fontSize = 10.sp))
                        }
                    }
                }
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