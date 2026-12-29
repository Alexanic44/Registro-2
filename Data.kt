package app.entreno
import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun JSONArray.objs() = (0 until length()).map { getJSONObject(it) }
fun fmt(t: Long, f: String = "yyyy-MM-dd HH:mm"): String = SimpleDateFormat(f, Locale.US).format(Date(t))
class Time(val ms: Long)

class Data(private val c: Context) {
  val p = c.getSharedPreferences("d", 0)
  fun exercises() = JSONArray(p.getString("ex", null) ?: """[{"n":"Dominadas","a":true,"w":true},{"n":"Fondos","a":true,"w":true},{"n":"Plancha","c":true}]""")
  fun array(k: String) = JSONArray(p.getString(k, "[]"))
  fun save(k: String, v: Any) = p.edit().putString(k, v.toString()).commit()
  fun time(k: String) = p.getString(k, "0")!!.toLong()
  fun bands() = p.getString("bands", "Ligera, Media, Fuerte")!!.split(",").map { it.trim() }.filter { it.isNotEmpty() }
  fun step() = p.getString("step", "1.25")!!.toDouble()
  fun label(s: JSONObject) = if (s.has("w")) fmt(s.getLong("w")) else fmt(s.getLong("t"), "yyyy-MM-dd")

  fun export(): Boolean {
    val uri = p.getString("uri", null) ?: return false
    return try {
      val sets = array("sets").objs()
      val work = mutableListOf<List<Any?>>(listOf("Entrenamiento", "Duración", "Series"))
      array("works").objs().forEach { w -> work.add(listOf(fmt(w.getLong("s")), Time(w.getLong("e") - w.getLong("s")), sets.count { it.optLong("w") == w.getLong("s") })) }
      val log = mutableListOf<List<Any?>>(listOf("Entrenamiento", "Ejercicio", "Reps", "Reps izq.", "Reps der.", "Lastre (kg)", "Asistencia (kg)", "Goma", "Duración serie", "Descanso"))
      sets.forEachIndexed { i, s ->
        if (i > 0 && label(sets[i - 1]) != label(s)) log.add(emptyList())
        val prev = sets.getOrNull(i - 1)?.takeIf { label(it) == label(s) }
        log.add(listOf(label(s), s.getString("e"), s.opt("r"), s.opt("l"), s.opt("d"), s.opt("b"), s.opt("a"), s.opt("g"),
          if (s.has("u")) Time(s.getLong("u") - s.getLong("t")) else null,
          prev?.let { Time(s.getLong("t") - it.optLong("u", it.getLong("t"))) }))
      }
      val sum = mutableListOf<List<Any?>>(listOf("Entrenamiento", "Ejercicio", "Series"))
      sets.groupBy { label(it) to it.getString("e") }.entries.forEachIndexed { i, x -> val (k, v) = x
        if (i > 0 && sum.last()[0] != k.first) sum.add(emptyList())
        sum.add(listOf(k.first, k.second, v.size)) }
      val cardio = mutableListOf<List<Any?>>(listOf("Fecha", "Actividad", "Duración", "Km"))
      val cj = JSONObject(p.getString("cardio", "{}")!!)
      cj.keys().asSequence().map { cj.getJSONObject(it) }.sortedBy { it.getLong("s") }.forEach {
        cardio.add(listOf(fmt(it.getLong("s")), it.getString("k"), Time(it.getLong("e") - it.getLong("s")), it.getDouble("km"))) }
      val notes = listOf<List<Any?>>(listOf("Notas")) + p.getString("notes", "")!!.lines().map { listOf<Any?>(it) }
      val bytes = java.io.ByteArrayOutputStream()
      write(ZipOutputStream(bytes), listOf("Entrenamientos" to work, "Series" to log, "Resumen" to sum, "Cardio" to cardio, "Notas" to notes))
      c.contentResolver.openOutputStream(Uri.parse(uri), "wt")!!.use { it.write(bytes.toByteArray()) }
      true
    } catch (e: Exception) { false }
  }

  private fun xml(v: Any) = v.toString().replace("&", "&amp;").replace("<", "&lt;")
  private fun cols(head: List<Any?>) = head.mapIndexed { i, h ->
    val w = when (h) { "Entrenamiento", "Fecha" -> 20; "Ejercicio" -> 26; "Duración serie" -> 18; else -> 14 }
    "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>"
  }.joinToString("", "<cols>", "</cols>")

  private fun sheet(rows: List<List<Any?>>) = rows.joinToString("", "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" + cols(rows[0]) + "<sheetData>", "</sheetData></worksheet>") { r ->
    r.joinToString("", "<row>", "</row>") { v -> when (v) {
      null -> "<c/>"
      is Time -> "<c s=\"1\"><v>${v.ms / 86400000.0}</v></c>"
      is Number -> "<c><v>$v</v></c>"
      else -> "<c t=\"inlineStr\"><is><t>${xml(v)}</t></is></c>"
    } }
  }

  private fun write(z: ZipOutputStream, sheets: List<Pair<String, List<List<Any?>>>>) {
    fun add(n: String, x: String) { z.putNextEntry(ZipEntry(n)); z.write(x.toByteArray()); z.closeEntry() }
    val ct = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    val pk = "http://schemas.openxmlformats.org/package/2006"
    val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    val n = 1..sheets.size
    add("[Content_Types].xml", "<Types xmlns=\"$pk/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"$ct.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$ct.styles+xml\"/>" +
      n.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet$it.xml\" ContentType=\"$ct.worksheet+xml\"/>" } + "</Types>")
    add("_rels/.rels", "<Relationships xmlns=\"$pk/relationships\"><Relationship Id=\"r1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
    add("xl/workbook.xml", "<workbook xmlns=\"$main\" xmlns:r=\"$rel\"><sheets>" + n.joinToString("") { "<sheet name=\"${sheets[it - 1].first}\" sheetId=\"$it\" r:id=\"r$it\"/>" } + "</sheets></workbook>")
    add("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"$pk/relationships\">" + n.joinToString("") { "<Relationship Id=\"r$it\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet$it.xml\"/>" } + "<Relationship Id=\"s\" Type=\"$rel/styles\" Target=\"styles.xml\"/></Relationships>")
    add("xl/styles.xml", "<styleSheet xmlns=\"$main\"><numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"[mm]:ss\"/></numFmts><fonts count=\"1\"><font/></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border/></borders><cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"2\"><xf/><xf numFmtId=\"164\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>")
    n.forEach { add("xl/worksheets/sheet$it.xml", sheet(sheets[it - 1].second)) }
    z.finish()
  }
}
