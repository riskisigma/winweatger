package com.winweather.depth

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlin.math.roundToInt

class WeatherAppWidget : AppWidgetProvider() {

    private fun resolvePrimaryCity(context: Context): City {
        val prefs = context.getSharedPreferences("win_weather_depth_prefs", Context.MODE_PRIVATE)
        val idx = prefs.getInt("city_idx", 0)
        val jsonStr = prefs.getString("cities_json", null)
        if (jsonStr != null) {
            try {
                val arr = JSONArray(jsonStr)
                if (arr.length() > 0) {
                    val safeIdx = idx.coerceIn(0, arr.length() - 1)
                    val obj = arr.getJSONObject(safeIdx)
                    return City(
                        name = obj.getString("name"),
                        region = obj.optString("region", ""),
                        country = obj.optString("country", ""),
                        lat = obj.getDouble("lat"),
                        lon = obj.getDouble("lon")
                    )
                }
            } catch (_: Exception) {
            }
        }
        return WeatherRepository.DEFAULT_CITIES.first()
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val city = resolvePrimaryCity(context)
                val state = WeatherRepository.fetchWeather(city)
                val iconBmp = RealisticAtmosphericRenderer.generatePhotorealisticWeatherIcon(state.iconKey, 76)

                for (appWidgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_weather)
                    views.setTextViewText(R.id.tvWidgetTemp, "${state.tempC.roundToInt()}°")
                    views.setTextViewText(R.id.tvWidgetCity, city.name)
                    views.setTextViewText(R.id.tvWidgetCond, "${state.condition} • Terasa ${state.feelsLikeC.roundToInt()}°")
                    views.setImageViewBitmap(R.id.ivWidgetIcon, iconBmp)

                    val intent = Intent(context, MainActivity::class.java)
                    val pi = PendingIntent.getActivity(
                        context,
                        appWidgetId,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widgetRoot, pi)
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
