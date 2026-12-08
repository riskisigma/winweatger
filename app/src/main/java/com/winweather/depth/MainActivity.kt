package com.winweather.depth

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var tvCityName: TextView
    private lateinit var dotsContainer: LinearLayout
    private lateinit var aquaCapsuleBar: LinearLayout
    private lateinit var aquaDot: View
    private lateinit var tvAquaStatus: TextView
    private lateinit var btnSceneMode: TextView
    private lateinit var weatherDepthView: WeatherDepthView
    private lateinit var tvHumidity: TextView
    private lateinit var tvWind: TextView
    private lateinit var tvRainProb: TextView
    private lateinit var tvUv: TextView
    private lateinit var hourlyContainer: LinearLayout
    private lateinit var dailyContainer: LinearLayout
    private lateinit var tvAqiValue: TextView
    private lateinit var tvPm25: TextView
    private lateinit var sunHorizonView: SunHorizonView
    private lateinit var tvSunrise: TextView
    private lateinit var tvSunset: TextView

    private lateinit var cardMetrics: View
    private lateinit var cardHourly: View
    private lateinit var cardDaily: View
    private lateinit var cardAqiSun: View

    private var cities = mutableListOf<City>()
    private var cityIdx = 0
    private var unit = "C"
    private var windUnit = "kmh"
    private var sceneOverride = "auto"
    private var latestState = WeatherRepository.fallbackWeather()

    private val sceneModes = listOf(
        "auto", "clear_day", "cloudy_day", "rain", "storm", "clear_night", "cloudy_night"
    )
    private val sceneShortLabels = mapOf(
        "auto" to "Live",
        "clear_day" to "Cerah",
        "cloudy_day" to "Berawan",
        "rain" to "Hujan",
        "storm" to "Badai",
        "clear_night" to "Malam",
        "cloudy_night" to "Mlm Awan"
    )
    private val sceneFullLabels = listOf(
        "Otomatis (Live Open-Meteo)",
        "Preview: Cerah Siang (Pantulan Cahaya)",
        "Preview: Berawan Siang (Multi-Awan)",
        "Preview: Hujan (Awan Gelap & Rintik)",
        "Preview: Badai Petir (Kilat & Awan Badai)",
        "Preview: Cerah Malam (Bulan & Bintang)",
        "Preview: Berawan Malam (Awan & Bulan)"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        loadPrefs()

        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        tvCityName = findViewById(R.id.tvCityName)
        dotsContainer = findViewById(R.id.dotsContainer)
        aquaCapsuleBar = findViewById(R.id.aquaCapsuleBar)
        aquaDot = findViewById(R.id.aquaDot)
        tvAquaStatus = findViewById(R.id.tvAquaStatus)
        btnSceneMode = findViewById(R.id.btnSceneMode)
        weatherDepthView = findViewById(R.id.weatherDepthView)
        tvHumidity = findViewById(R.id.tvHumidity)
        tvWind = findViewById(R.id.tvWind)
        tvRainProb = findViewById(R.id.tvRainProb)
        tvUv = findViewById(R.id.tvUv)
        hourlyContainer = findViewById(R.id.hourlyContainer)
        dailyContainer = findViewById(R.id.dailyContainer)
        tvAqiValue = findViewById(R.id.tvAqiValue)
        tvPm25 = findViewById(R.id.tvPm25)
        sunHorizonView = findViewById(R.id.sunHorizonView)
        tvSunrise = findViewById(R.id.tvSunrise)
        tvSunset = findViewById(R.id.tvSunset)

        cardMetrics = findViewById(R.id.cardMetrics)
        cardHourly = findViewById(R.id.cardHourly)
        cardDaily = findViewById(R.id.cardDaily)
        cardAqiSun = findViewById(R.id.cardAqiSun)

        val btnPrev = findViewById<TextView>(R.id.btnPrevCity)
        val btnNext = findViewById<TextView>(R.id.btnNextCity)
        val btnAddQuick = findViewById<TextView>(R.id.btnAddCityQuick)
        val btnSettings = findViewById<TextView>(R.id.btnSettings)
        val cityTitleArea = findViewById<View>(R.id.cityTitleArea)

        // Attach ColorOS 17 Luminous Spring Physics to interactive controls
        listOf(btnPrev, btnNext, btnAddQuick, btnSceneMode, btnSettings, aquaCapsuleBar).forEach {
            FluidSpringPhysics.attachTactileSpring(it, 0.92f)
        }

        swipeRefreshLayout.setColorSchemeColors(Color.parseColor("#7AB8FF"), Color.parseColor("#FFFFFF"))
        swipeRefreshLayout.setProgressBackgroundColorSchemeColor(Color.parseColor("#182132"))
        swipeRefreshLayout.setOnRefreshListener {
            updateAquaCapsule("Memperbarui atmosfer...", "#7AB8FF")
            loadCityWeather(animateCards = false)
        }

        weatherDepthView.onSwipeCity = { delta ->
            switchCity(delta)
        }

        btnPrev.setOnClickListener { switchCity(-1) }
        btnNext.setOnClickListener { switchCity(1) }
        btnAddQuick.setOnClickListener { openCityManagerSheet() }
        cityTitleArea.setOnClickListener { openCityManagerSheet() }
        aquaCapsuleBar.setOnClickListener { openCityManagerSheet() }

        btnSceneMode.setOnClickListener {
            val idx = sceneModes.indexOf(sceneOverride)
            sceneOverride = sceneModes[(idx + 1) % sceneModes.size]
            savePrefs()
            renderState()
            FluidSpringPhysics.pulseSpring(aquaCapsuleBar, 1.05f)
        }
        btnSettings.setOnClickListener { openSettingsSheet() }

        rebuildDots()
        renderState()
        loadCityWeather(animateCards = true)
    }

    private fun updateAquaCapsule(message: String, dotHex: String) {
        tvAquaStatus.text = message
        val d = resources.displayMetrics.density
        aquaDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(dotHex))
            setSize((6 * d).toInt(), (6 * d).toInt())
        }
        FluidSpringPhysics.pulseSpring(aquaCapsuleBar, 1.04f)
    }

    private fun loadPrefs() {
        val prefs = getSharedPreferences("win_weather_depth_prefs", Context.MODE_PRIVATE)
        unit = prefs.getString("unit", "C") ?: "C"
        windUnit = prefs.getString("wind_unit", "kmh") ?: "kmh"
        sceneOverride = prefs.getString("scene_override", "auto") ?: "auto"
        cityIdx = prefs.getInt("city_idx", 0)

        val citiesJson = prefs.getString("cities_json", null)
        cities.clear()
        if (citiesJson != null) {
            try {
                val arr = JSONArray(citiesJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    cities.add(
                        City(
                            name = obj.getString("name"),
                            region = obj.optString("region", ""),
                            country = obj.optString("country", ""),
                            lat = obj.getDouble("lat"),
                            lon = obj.getDouble("lon")
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }
        if (cities.isEmpty()) {
            cities.addAll(WeatherRepository.DEFAULT_CITIES)
        }
        if (cityIdx !in cities.indices) {
            cityIdx = 0
        }
    }

    private fun savePrefs() {
        val prefs = getSharedPreferences("win_weather_depth_prefs", Context.MODE_PRIVATE)
        val arr = JSONArray()
        for (c in cities) {
            arr.put(
                JSONObject().apply {
                    put("name", c.name)
                    put("region", c.region)
                    put("country", c.country)
                    put("lat", c.lat)
                    put("lon", c.lon)
                }
            )
        }
        prefs.edit()
            .putString("unit", unit)
            .putString("wind_unit", windUnit)
            .putString("scene_override", sceneOverride)
            .putInt("city_idx", cityIdx)
            .putString("cities_json", arr.toString())
            .apply()

        // Notify Home Screen Widget to sync with active city
        try {
            val intent = Intent(this, WeatherAppWidget::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            }
            val ids = AppWidgetManager.getInstance(application)
                .getAppWidgetIds(ComponentName(application, WeatherAppWidget::class.java))
            if (ids.isNotEmpty()) {
                intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                sendBroadcast(intent)
            }
        } catch (_: Exception) {
        }
    }

    private fun formatTemp(celsius: Double): Int {
        return if (unit == "F") {
            (celsius * 9.0 / 5.0 + 32.0).roundToInt()
        } else {
            celsius.roundToInt()
        }
    }

    private fun formatWind(kmh: Double): String {
        return if (windUnit == "ms") {
            val ms = (kmh / 3.6 * 10.0).roundToInt() / 10.0
            "$ms m/s"
        } else {
            "${kmh.roundToInt()} km/j"
        }
    }

    private fun switchCity(delta: Int) {
        if (cities.isEmpty()) return
        cityIdx = (cityIdx + delta + cities.size) % cities.size
        savePrefs()
        rebuildDots()
        FluidSpringPhysics.pulseSpring(tvCityName, 1.06f)
        loadCityWeather(animateCards = true, directionSign = delta)
    }

    private fun rebuildDots() {
        dotsContainer.removeAllViews()
        val d = resources.displayMetrics.density
        for (i in cities.indices) {
            val active = (i == cityIdx)
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ((if (active) 14 else 5) * d).toInt(),
                    (3.5f * d).toInt()
                ).apply {
                    marginStart = (2 * d).toInt()
                    marginEnd = (2 * d).toInt()
                }
                background = GradientDrawable().apply {
                    cornerRadius = 2f * d
                    setColor(if (active) Color.argb(230, 255, 255, 255) else Color.argb(60, 255, 255, 255))
                }
            }
            dotsContainer.addView(dot)
        }
    }

    private fun loadCityWeather(animateCards: Boolean = false, directionSign: Int = 1) {
        val city = cities[cityIdx]
        tvCityName.text = city.name
        if (animateCards) {
            FluidSpringPhysics.cascadeEntrance(
                listOf(cardMetrics, cardHourly, cardDaily, cardAqiSun),
                directionSign
            )
        }
        lifecycleScope.launch {
            latestState = WeatherRepository.fetchWeather(city)
            swipeRefreshLayout.isRefreshing = false
            renderState()
        }
    }

    private fun renderState() {
        val d = resources.displayMetrics.density
        val city = cities[cityIdx]
        tvCityName.text = city.name
        btnSceneMode.text = sceneShortLabels[sceneOverride] ?: "Live"

        val condOverrides = mapOf(
            "clear_day" to "Cerah Terik",
            "cloudy_day" to "Berawan Sebagian",
            "rain" to "Hujan Ringan",
            "storm" to "Badai Petir",
            "clear_night" to "Cerah Malam",
            "cloudy_night" to "Berawan Malam"
        )
        val activeScene = if (sceneOverride == "auto") latestState.scene else sceneOverride
        val activeCond = if (sceneOverride == "auto") latestState.condition else (condOverrides[sceneOverride] ?: latestState.condition)

        val tVal = formatTemp(latestState.tempC)
        val fVal = formatTemp(latestState.feelsLikeC)
        val hiVal = formatTemp(latestState.tempMaxC)
        val loVal = formatTemp(latestState.tempMinC)

        weatherDepthView.updateState(
            scene = activeScene,
            temp = "${tVal}°",
            cond = activeCond,
            feels = "Terasa ${fVal}°",
            hiLo = "T: ${hiVal}°   R: ${loVal}°"
        )

        // Update ColorOS 17 Aqua Dynamics Capsule tip based on live weather
        val (tipText, dotColor) = when (activeScene) {
            "rain" -> "Sedia payung • Peluang hujan ${latestState.rainProb}%" to "#66B2FF"
            "storm" -> "Waspada petir • Angin ${formatWind(latestState.windKmh)}" to "#FFB866"
            "clear_day" -> "Langit cerah • UV ${latestState.uvIndex.roundToInt()} • ${cities.size} kota" to "#FFD466"
            "clear_night", "cloudy_night" -> "Malam tenang • Kelembapan ${latestState.humidity}%" to "#9BB8FF"
            else -> "${cities.size} kota tersimpan • Ketuk + tambah kota" to "#6EE7B7"
        }
        updateAquaCapsule(tipText, dotColor)

        tvHumidity.text = "${latestState.humidity}%"
        tvWind.text = formatWind(latestState.windKmh)
        tvRainProb.text = "${latestState.rainProb}%"
        tvUv.text = when {
            activeScene == "clear_night" || activeScene == "cloudy_night" -> "0 (Mlm)"
            latestState.uvIndex >= 8.0 -> "${latestState.uvIndex.roundToInt()} Sangat Tinggi"
            latestState.uvIndex >= 6.0 -> "${latestState.uvIndex.roundToInt()} Tinggi"
            latestState.uvIndex >= 3.0 -> "${latestState.uvIndex.roundToInt()} Sedang"
            else -> "${latestState.uvIndex.roundToInt()} Rendah"
        }

        // Air Quality & Sun Horizon
        val aqiLabel = when {
            latestState.aqi <= 20 -> "Sangat Baik"
            latestState.aqi <= 40 -> "Baik"
            latestState.aqi <= 60 -> "Sedang"
            else -> "Kurang Sehat"
        }
        tvAqiValue.text = "${latestState.aqi} • $aqiLabel"
        tvPm25.text = "PM2.5: ${latestState.pm25} µg/m³"
        tvSunrise.text = latestState.sunrise
        tvSunset.text = latestState.sunset
        sunHorizonView.setProgress(latestState.dayProgress)

        // Photorealistic Hourly Forecast Row
        hourlyContainer.removeAllViews()
        for (slot in latestState.hourly) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvT = TextView(this).apply {
                text = slot.time
                setTextColor(Color.parseColor("#8EA0BC"))
                textSize = 11f
                gravity = Gravity.CENTER
            }
            val ivIcon = ImageView(this).apply {
                setImageBitmap(RealisticAtmosphericRenderer.generatePhotorealisticWeatherIcon(slot.iconKey, 72))
                layoutParams = LinearLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt()).apply {
                    topMargin = (7 * d).toInt()
                    bottomMargin = (7 * d).toInt()
                }
            }
            val tvV = TextView(this).apply {
                text = "${formatTemp(slot.tempC)}°"
                setTextColor(Color.parseColor("#F4F7FC"))
                textSize = 13f
                gravity = Gravity.CENTER
            }
            col.addView(tvT)
            col.addView(ivIcon)
            col.addView(tvV)
            hourlyContainer.addView(col)
        }

        // Photorealistic 5-Day Forecast Rows with Spring Thermal Range Bar
        dailyContainer.removeAllViews()
        val dailyList = latestState.daily
        if (dailyList.isNotEmpty()) {
            val gMin = dailyList.minOf { formatTemp(it.minC) }
            val gMax = dailyList.maxOf { formatTemp(it.maxC) }

            for (daySlot in dailyList) {
                val dMin = formatTemp(daySlot.minC)
                val dMax = formatTemp(daySlot.maxC)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
                }
                val tvDay = TextView(this).apply {
                    text = daySlot.day
                    setTextColor(Color.parseColor("#E6EEF9"))
                    textSize = 13f
                    layoutParams = LinearLayout.LayoutParams((68 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                val ivIcon = ImageView(this).apply {
                    setImageBitmap(RealisticAtmosphericRenderer.generatePhotorealisticWeatherIcon(daySlot.iconKey, 68))
                    layoutParams = LinearLayout.LayoutParams((26 * d).toInt(), (26 * d).toInt())
                }
                val spacer = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                }
                val tvMin = TextView(this).apply {
                    text = "${dMin}°"
                    setTextColor(Color.parseColor("#9BB0CC"))
                    textSize = 12.5f
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams((34 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                val rangeBar = TempRangeBarView(this).apply {
                    layoutParams = LinearLayout.LayoutParams((76 * d).toInt(), (5 * d).toInt()).apply {
                        marginStart = (8 * d).toInt()
                        marginEnd = (8 * d).toInt()
                    }
                    setRange(gMin, gMax, dMin, dMax)
                }
                val tvMax = TextView(this).apply {
                    text = "${dMax}°"
                    setTextColor(Color.parseColor("#F4F7FC"))
                    textSize = 12.5f
                    gravity = Gravity.START
                    layoutParams = LinearLayout.LayoutParams((34 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                }

                row.addView(tvDay)
                row.addView(ivIcon)
                row.addView(spacer)
                row.addView(tvMin)
                row.addView(rangeBar)
                row.addView(tvMax)
                dailyContainer.addView(row)
            }
        }
    }

    private fun openCityManagerSheet() {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_cities, null)
        dialog.setContentView(view)

        val etCityQuery = view.findViewById<EditText>(R.id.etCityQuery)
        val btnRunCitySearch = view.findViewById<TextView>(R.id.btnRunCitySearch)
        val popularCitiesRow = view.findViewById<LinearLayout>(R.id.popularCitiesRow)
        val tvCityListHeader = view.findViewById<TextView>(R.id.tvCityListHeader)
        val cityItemsContainer = view.findViewById<LinearLayout>(R.id.cityItemsContainer)
        val btnDoneCities = view.findViewById<TextView>(R.id.btnDoneCities)

        FluidSpringPhysics.attachTactileSpring(btnRunCitySearch, 0.93f)
        FluidSpringPhysics.attachTactileSpring(btnDoneCities, 0.94f)

        val d = resources.displayMetrics.density

        fun addCityIfMissing(newCity: City, switchToIt: Boolean = true) {
            val existingIdx = cities.indexOfFirst {
                it.name.equals(newCity.name, ignoreCase = true) && abs(it.lat - newCity.lat) < 0.08
            }
            if (existingIdx >= 0) {
                if (switchToIt) cityIdx = existingIdx
            } else {
                cities.add(newCity)
                if (switchToIt) cityIdx = cities.size - 1
            }
            savePrefs()
            rebuildDots()
        }

        fun renderSavedCitiesList() {
            cityItemsContainer.removeAllViews()
            tvCityListHeader.text = "Kota Tersimpan (${cities.size}) — Ketuk untuk buka:"
            for (i in cities.indices) {
                val c = cities[i]
                val isCurrent = (i == cityIdx)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(if (isCurrent) R.drawable.bg_primary_btn else R.drawable.bg_input_field)
                    setPadding((14 * d).toInt(), (11 * d).toInt(), (12 * d).toInt(), (11 * d).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (7 * d).toInt() }
                }
                FluidSpringPhysics.attachTactileSpring(row, 0.96f)

                val textCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        cityIdx = i
                        savePrefs()
                        rebuildDots()
                        loadCityWeather(animateCards = true)
                        dialog.dismiss()
                    }
                }
                val tvName = TextView(this).apply {
                    text = if (isCurrent) "●  ${c.name}" else c.name
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                val sub = c.subtitle()
                textCol.addView(tvName)
                if (sub.isNotEmpty()) {
                    val tvSub = TextView(this).apply {
                        text = sub
                        setTextColor(if (isCurrent) Color.parseColor("#DCEBFF") else Color.parseColor("#8EA0BC"))
                        textSize = 11f
                    }
                    textCol.addView(tvSub)
                }

                val btnDel = TextView(this).apply {
                    text = "Hapus"
                    setTextColor(if (cities.size > 1) Color.parseColor("#FF9B9B") else Color.parseColor("#556677"))
                    textSize = 12f
                    setPadding((10 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt())
                    setOnClickListener {
                        if (cities.size > 1) {
                            cities.removeAt(i)
                            if (cityIdx >= cities.size) cityIdx = cities.size - 1
                            savePrefs()
                            rebuildDots()
                            renderSavedCitiesList()
                        }
                    }
                }

                row.addView(textCol)
                row.addView(btnDel)
                cityItemsContainer.addView(row)
            }
        }

        // Populate Quick-Add Popular City Chips
        popularCitiesRow.removeAllViews()
        for (pop in WeatherRepository.POPULAR_CITIES) {
            val chip = TextView(this).apply {
                text = "+ ${pop.name}"
                setTextColor(Color.parseColor("#DCEBFF"))
                textSize = 12f
                setBackgroundResource(R.drawable.bg_pill_btn)
                setPadding((12 * d).toInt(), (7 * d).toInt(), (12 * d).toInt(), (7 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (7 * d).toInt() }
                setOnClickListener {
                    addCityIfMissing(pop, switchToIt = true)
                    renderSavedCitiesList()
                    FluidSpringPhysics.pulseSpring(this, 1.08f)
                }
            }
            FluidSpringPhysics.attachTactileSpring(chip, 0.92f)
            popularCitiesRow.addView(chip)
        }

        renderSavedCitiesList()

        fun executeSearch() {
            val q = etCityQuery.text.toString().trim()
            if (q.length < 2) {
                renderSavedCitiesList()
                return
            }
            tvCityListHeader.text = "Mencari \"$q\"..."
            lifecycleScope.launch {
                val results = WeatherRepository.searchCities(q)
                if (results.isEmpty()) {
                    tvCityListHeader.text = "Kota \"$q\" tidak ditemukan. Daftar tersimpan:"
                    renderSavedCitiesList()
                    return@launch
                }
                tvCityListHeader.text = "Hasil Pencarian (Ketuk untuk menambahkan):"
                cityItemsContainer.removeAllViews()
                for (res in results) {
                    val row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.bg_input_field)
                        setPadding((14 * d).toInt(), (11 * d).toInt(), (14 * d).toInt(), (11 * d).toInt())
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = (7 * d).toInt() }
                        setOnClickListener {
                            addCityIfMissing(res, switchToIt = true)
                            etCityQuery.setText("")
                            renderSavedCitiesList()
                        }
                    }
                    FluidSpringPhysics.attachTactileSpring(row, 0.96f)
                    val tvResName = TextView(this@MainActivity).apply {
                        text = "+ Tambah ${res.name}"
                        setTextColor(Color.parseColor("#8CC4FF"))
                        textSize = 14f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                    }
                    val tvResSub = TextView(this@MainActivity).apply {
                        text = res.subtitle()
                        setTextColor(Color.parseColor("#8EA0BC"))
                        textSize = 11.5f
                    }
                    row.addView(tvResName)
                    if (res.subtitle().isNotEmpty()) row.addView(tvResSub)
                    cityItemsContainer.addView(row)
                }
            }
        }

        btnRunCitySearch.setOnClickListener { executeSearch() }
        etCityQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                executeSearch()
                true
            } else {
                false
            }
        }

        btnDoneCities.setOnClickListener {
            loadCityWeather(animateCards = true)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun openSettingsSheet() {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_settings, null)
        dialog.setContentView(view)

        val btnUnitC = view.findViewById<TextView>(R.id.btnUnitC)
        val btnUnitF = view.findViewById<TextView>(R.id.btnUnitF)
        val btnWindKmh = view.findViewById<TextView>(R.id.btnWindKmh)
        val btnWindMs = view.findViewById<TextView>(R.id.btnWindMs)
        val spinnerScene = view.findViewById<Spinner>(R.id.spinnerSceneMode)
        val btnManageCities = view.findViewById<TextView>(R.id.btnOpenCityManagerFromSettings)
        val btnCloseSettings = view.findViewById<TextView>(R.id.btnCloseSettings)

        listOf(btnUnitC, btnUnitF, btnWindKmh, btnWindMs, btnManageCities, btnCloseSettings).forEach {
            FluidSpringPhysics.attachTactileSpring(it, 0.94f)
        }

        var draftUnit = unit
        var draftWind = windUnit
        var draftScene = sceneOverride

        fun updateUnitButtons() {
            btnUnitC.setBackgroundResource(if (draftUnit == "C") R.drawable.bg_primary_btn else R.drawable.bg_input_field)
            btnUnitC.setTextColor(if (draftUnit == "C") Color.WHITE else Color.parseColor("#D4E0F2"))
            btnUnitF.setBackgroundResource(if (draftUnit == "F") R.drawable.bg_primary_btn else R.drawable.bg_input_field)
            btnUnitF.setTextColor(if (draftUnit == "F") Color.WHITE else Color.parseColor("#D4E0F2"))

            btnWindKmh.setBackgroundResource(if (draftWind == "kmh") R.drawable.bg_primary_btn else R.drawable.bg_input_field)
            btnWindKmh.setTextColor(if (draftWind == "kmh") Color.WHITE else Color.parseColor("#D4E0F2"))
            btnWindMs.setBackgroundResource(if (draftWind == "ms") R.drawable.bg_primary_btn else R.drawable.bg_input_field)
            btnWindMs.setTextColor(if (draftWind == "ms") Color.WHITE else Color.parseColor("#D4E0F2"))
        }
        updateUnitButtons()

        btnUnitC.setOnClickListener {
            draftUnit = "C"
            updateUnitButtons()
        }
        btnUnitF.setOnClickListener {
            draftUnit = "F"
            updateUnitButtons()
        }
        btnWindKmh.setOnClickListener {
            draftWind = "kmh"
            updateUnitButtons()
        }
        btnWindMs.setOnClickListener {
            draftWind = "ms"
            updateUnitButtons()
        }

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, sceneFullLabels)
        spinnerScene.adapter = adapter
        spinnerScene.setSelection(sceneModes.indexOf(draftScene).coerceAtLeast(0))
        spinnerScene.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                draftScene = sceneModes[pos]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnManageCities.setOnClickListener {
            dialog.dismiss()
            openCityManagerSheet()
        }

        btnCloseSettings.setOnClickListener {
            unit = draftUnit
            windUnit = draftWind
            sceneOverride = draftScene
            savePrefs()
            renderState()
            dialog.dismiss()
        }

        dialog.show()
    }
}
