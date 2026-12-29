package app.entreno
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.health.connect.*
import android.health.connect.datatypes.*
import android.net.Uri
import android.os.*
import android.view.Gravity
import android.widget.*
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

class MainActivity : Activity() {
  private val d by lazy { Data(this) }
  private var menu = false
  private var folder = false
  private val health = arrayOf("android.permission.health.READ_EXERCISE", "android.permission.health.READ_DISTANCE")

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 2)
  }
  override fun onResume() { super.onResume(); draw() }

  private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
  private fun LinearLayout.button(t: String, f: () -> Unit) = Button(context).apply { text = t; isAllCaps = false; setOnClickListener { f() } }.also { addView(it) }
  private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
  private fun sync() { refresh(this); draw()
    if (!d.p.contains("uri")) return
    val app = applicationContext
    io.execute { if (!Data(app).export()) Handler(Looper.getMainLooper()).post { Toast.makeText(app, "El Excel no se actualizó", Toast.LENGTH_LONG).show() } }
  }

  private fun wheel(values: List<String>, start: Int) = NumberPicker(this).apply {
    minValue = 0; maxValue = values.size - 1; displayedValues = values.toTypedArray()
    value = start.coerceIn(0, values.size - 1); wrapSelectorWheel = false
    descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
  }

  private fun draw() {
    val main = column()
    main.button("☰") { menu = true; draw() }.layoutParams = LinearLayout.LayoutParams(160, -2)
    main.addView(TextView(this).apply { text = "REGISTRO"; textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
    val work = d.time("work")
    if (work == 0L) main.button("Empezar entrenamiento") { d.save("work", System.currentTimeMillis()); sync() }
    else training(main, work)
    main.button("Notas") { ask("notes", d.p.getString("notes", "")!!, true) }
    main.button("Abrir Excel") { openExcel() }

    val root = FrameLayout(this)
    root.addView(ScrollView(this).apply { addView(main) })
    if (menu) {
      root.addView(FrameLayout(this).apply { setBackgroundColor(0xAA000000.toInt()); setOnClickListener { menu = false; draw() } })
      root.addView(ScrollView(this).apply { setBackgroundColor(0xFF1B1012.toInt()); isClickable = true; addView(side()) },
        FrameLayout.LayoutParams(resources.displayMetrics.widthPixels * 4 / 5, -1))
    }
    setContentView(root)
  }

  private fun training(main: LinearLayout, work: Long) {
    val set = d.time("set"); val rest = d.time("rest"); val end = d.time("end")
    val running = set > 0 && end == 0L
    val since = if (running) set else if (rest > 0) rest else work
    main.addView(TextView(this).apply { text = if (running) "Serie en curso" else if (rest > 0) "Descanso" else "Entrenamiento ${fmt(work)}"; gravity = Gravity.CENTER })
    main.addView(Chronometer(this).apply { textSize = 48f; gravity = Gravity.CENTER; setTextColor(0xFFFF4352.toInt())
      base = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - since); start() })
    main.addView(TextView(this).apply { text = "Tiempo total"; gravity = Gravity.CENTER })
    main.addView(Chronometer(this).apply { textSize = 24f; gravity = Gravity.CENTER
      base = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - work); start() })
    val ex = d.exercises().objs()
    if (ex.isEmpty()) return
    val sets = d.array("sets").objs()
    val pick = wheel(ex.map { it.getString("n") }, ex.indexOfFirst { it.getString("n") == d.p.getString("cur", "") })
    pick.isEnabled = set == 0L
    val box = LinearLayout(this).apply { gravity = Gravity.CENTER }
    var read: (JSONObject) -> Unit = {}
    fun build() {
      box.removeAllViews()
      val e = ex[pick.value]
      val prev = sets.lastOrNull { it.getString("e") == e.getString("n") } ?: JSONObject()
      fun add(label: String, w: NumberPicker) = w.also { box.addView(column().apply { setPadding(8, 8, 8, 8); addView(TextView(context).apply { text = label }); addView(w) }) }
      val reps = (0..100).map { "$it" }
      val step = d.step(); val kg = (0..160).map { "${it * step}" }
      fun kilos(label: String, key: String) = add(label, wheel(kg, Math.round(prev.optDouble(key, 0.0) / step).toInt()))
      val timed = e.optBoolean("c"); val sides = e.optBoolean("s")
      val r = if (!timed && !sides) add("Reps", wheel(reps, prev.optInt("r", 8))) else null
      val l = if (!timed && sides) add("Izq.", wheel(reps, prev.optInt("l", 8))) else null
      val rt = if (!timed && sides) add("Der.", wheel(reps, prev.optInt("d", 8))) else null
      val w = if (e.optBoolean("w")) kilos("Lastre kg", "b") else null
      val modes = listOf("Sin", "Kilos") + d.bands()
      var mode: NumberPicker? = null; var ak: NumberPicker? = null
      if (e.optBoolean("a")) {
        val start = if (prev.has("a")) 1 else modes.indexOf(prev.optString("g")).coerceAtLeast(0)
        mode = add("Asistencia", wheel(modes, start)); ak = kilos("Asist. kg", "a")
        ak.isEnabled = start == 1
        mode.setOnValueChangedListener { _, _, v -> ak.isEnabled = v == 1 }
      }
      read = { o ->
        o.put("e", e.getString("n"))
        r?.let { o.put("r", it.value) }; l?.let { o.put("l", it.value) }; rt?.let { o.put("d", it.value) }
        w?.let { o.put("b", it.value * step) }
        mode?.let { if (it.value == 1) o.put("a", ak!!.value * step) else if (it.value > 1) o.put("g", modes[it.value]) }
      }
    }
    pick.setOnValueChangedListener { _, _, _ -> build() }
    main.addView(pick)
    main.addView(HorizontalScrollView(this).apply { isFillViewport = true; addView(box) })
    if (end > 0) build() else box.removeAllViews()
    fun store(until: Long) {
      val o = JSONObject().put("w", work).put("t", set).put("u", until); read(o)
      d.save("sets", d.array("sets").put(o)); d.save("set", 0); d.save("end", 0)
    }
    main.button(if (running) "■ PARAR SERIE" else if (end > 0) "✔ GUARDAR SERIE" else "▶ EMPEZAR SERIE") {
      val now = System.currentTimeMillis()
      d.save("cur", ex[pick.value].getString("n"))
      if (set == 0L) { d.save("set", now); d.save("rest", 0); d.save("end", 0) }
      else if (running) {
        d.save("rest", now)
        if (ex[pick.value].let { it.optBoolean("c") && !it.optBoolean("a") && !it.optBoolean("w") }) { build(); store(now) } else d.save("end", now)
      } else store(end)
      sync()
    }
    main.addView(TextView(this).apply { gravity = Gravity.CENTER
      text = sets.filter { it.optLong("w") == work }.groupingBy { it.getString("e") }.eachCount().entries.joinToString("\n") { "${it.key}: ${it.value} series" } })
    if (set == 0L) {
      main.button("Borrar última serie") {
        val a = d.array("sets")
        if (a.length() > 0 && a.getJSONObject(a.length() - 1).optLong("w") == work) { a.remove(a.length() - 1); d.save("sets", a); sync() }
      }
      main.button("Finalizar entrenamiento") {
        val end = System.currentTimeMillis()
        d.save("works", d.array("works").put(JSONObject().put("s", work).put("e", end)))
        d.save("work", 0); d.save("rest", 0); sync()
        toast("Duración: ${DateUtilsText(end - work)}")
      }
    }
  }
  private fun DateUtilsText(ms: Long) = android.text.format.DateUtils.formatElapsedTime(ms / 1000)

  private fun side() = column().apply {
    button((if (folder) "📂" else "📁") + " Ejercicios") { folder = !folder; draw() }
    if (folder) {
      d.exercises().objs().forEachIndexed { i, e ->
        addView(LinearLayout(context).apply {
          button(e.getString("n")) { edit(i) }.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
          listOf("▲" to -1, "▼" to 1).forEach { (t, delta) -> button(t) { move(i, i + delta) }.layoutParams = LinearLayout.LayoutParams(130, -2) }
        })
      }
      button("+ Añadir ejercicio") { edit(-1) }
    }
    button("Gomas") { ask("bands", d.bands().joinToString(", ")) }
    button("Paso de kilos: ${d.step()}") { ask("step", d.step().toString()) }
    button(if (d.p.contains("uri")) "Vaciar historial y empezar de cero" else "Crear archivo Excel") {
      val create = { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(XLSX).putExtra(Intent.EXTRA_TITLE, "registro.xlsx"), 1) }
      if (!d.p.contains("uri")) create()
      else if (d.time("work") > 0) toast("Finaliza antes el entrenamiento")
      else AlertDialog.Builder(this@MainActivity).setTitle("¿Vaciar el historial?")
        .setMessage("Se borrarán de la app los entrenamientos, las series y las actividades de Strava. Elige un nombre nuevo para conservar el Excel anterior.")
        .setNegativeButton("Cancelar", null).setPositiveButton("Elegir archivo nuevo") { _, _ -> create() }.show()
    }
    button("Importar de Strava") { strava() }
  }

  private fun move(i: Int, j: Int) {
    val a = d.exercises()
    if (j !in 0 until a.length()) return
    val x = a.getJSONObject(i); a.put(i, a.getJSONObject(j)); a.put(j, x); d.save("ex", a); draw()
  }

  private fun ask(key: String, value: String, multi: Boolean = false) {
    val t = EditText(this).apply { setText(value); if (multi) minLines = 8; gravity = Gravity.TOP }
    AlertDialog.Builder(this).setView(t).setPositiveButton("Guardar") { _, _ ->
      var v = t.text.toString()
      if (key == "step") v = v.replace(',', '.')
      if (key != "step" || (v.toDoubleOrNull() ?: 0.0) > 0) d.save(key, v)
      sync()
    }.show()
  }

  private fun edit(i: Int) {
    val all = d.exercises()
    val e = if (i < 0) JSONObject() else all.getJSONObject(i)
    val box = column()
    val name = EditText(this).apply { hint = "Nombre"; setText(e.optString("n")) }
    box.addView(name)
    val checks = listOf("a" to "Permite asistencia", "w" to "Permite lastre", "s" to "Izquierda y derecha", "c" to "Solo tiempo").map { (k, label) ->
      k to CheckBox(this).apply { text = label; isChecked = e.optBoolean(k) }.also { box.addView(it) }
    }
    val dialog = AlertDialog.Builder(this).setView(box).setPositiveButton("Guardar") { _, _ ->
      val n = name.text.toString().trim()
      if (n.isNotEmpty()) {
        e.put("n", n); checks.forEach { (k, c) -> e.put(k, c.isChecked) }
        if (i < 0) all.put(e)
        d.save("ex", all); draw()
      }
    }
    if (i >= 0) dialog.setNeutralButton("Eliminar") { _, _ -> all.remove(i); d.save("ex", all); draw() }
    dialog.show()
  }

  private fun openExcel() {
    val uri = d.p.getString("uri", null) ?: return toast("Crea primero el archivo en el menú ☰")
    try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), XLSX).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    catch (e: Exception) { toast("Instala Excel u otra app de hojas de cálculo") }
  }

  override fun onActivityResult(req: Int, res: Int, data: Intent?) {
    val uri = data?.data ?: return
    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    if (d.p.contains("uri")) d.p.edit().remove("sets").remove("works").remove("cardio").remove("cur").commit()
    d.save("uri", uri); sync()
  }

  override fun onRequestPermissionsResult(req: Int, p: Array<out String>, r: IntArray) {
    if (req == 3 && r.isNotEmpty() && r.all { it == PackageManager.PERMISSION_GRANTED }) strava()
  }

  /** Lee de Health Connect las actividades de Strava de los últimos 30 días. */
  private fun strava() {
    if (Build.VERSION.SDK_INT < 34) return toast("Importar requiere Android 14 o posterior")
    if (health.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) return requestPermissions(health, 3)
    val kinds = mapOf(ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING to "Correr",
      ExerciseSessionType.EXERCISE_SESSION_TYPE_WALKING to "Caminar", ExerciseSessionType.EXERCISE_SESSION_TYPE_BIKING to "Bici")
    read(ExerciseSessionRecord::class.java) { sessions ->
      read(DistanceRecord::class.java) { dist ->
        val saved = JSONObject(d.p.getString("cardio", "{}")!!)
        var n = 0
        for (s in sessions) {
          val kind = kinds[s.exerciseType] ?: continue
          if (s.metadata.dataOrigin.packageName != "com.strava") continue
          val meters = dist.filter { it.metadata.dataOrigin.packageName == "com.strava" && it.startTime < s.endTime && it.endTime > s.startTime }.sumOf { it.distance.inMeters }
          saved.put(s.metadata.id, JSONObject().put("k", kind).put("s", s.startTime.toEpochMilli()).put("e", s.endTime.toEpochMilli()).put("km", Math.round(meters / 10) / 100.0))
          n++
        }
        d.save("cardio", saved); toast("$n actividades de Strava"); sync()
      }
    }
  }

  private fun <T : Record> read(type: Class<T>, done: (List<T>) -> Unit) {
    val range = TimeInstantRangeFilter.Builder().setStartTime(Instant.now().minus(30, ChronoUnit.DAYS)).setEndTime(Instant.now()).build()
    getSystemService(HealthConnectManager::class.java).readRecords(
      ReadRecordsRequestUsingFilters.Builder(type).setTimeRangeFilter(range).setPageSize(5000).build(), mainExecutor,
      object : OutcomeReceiver<ReadRecordsResponse<T>, HealthConnectException> {
        override fun onResult(r: ReadRecordsResponse<T>) = done(r.records)
        override fun onError(e: HealthConnectException) { toast("No se pudo leer Health Connect") }
      })
  }
}
