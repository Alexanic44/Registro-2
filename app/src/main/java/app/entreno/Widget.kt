package app.entreno
import android.app.*
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

fun open(c: Context): PendingIntent = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

/** Actualiza widget y notificación según el estado del entrenamiento. */
fun refresh(c: Context) {
  val d = Data(c)
  val work = d.time("work"); val set = if (d.time("end") > 0) 0L else d.time("set"); val rest = d.time("rest")
  val since = if (set > 0) set else if (rest > 0) rest else work
  val text = if (work == 0L) "Toca para empezar" else if (set > 0) "Serie en curso" else if (rest > 0) "Descanso" else "Entrenando"
  val v = RemoteViews(c.packageName, R.layout.widget)
  v.setTextViewText(R.id.title, text)
  v.setViewVisibility(R.id.chrono, if (since > 0) View.VISIBLE else View.GONE)
  v.setChronometer(R.id.chrono, SystemClock.elapsedRealtime() - (System.currentTimeMillis() - since), null, since > 0)
  v.setOnClickPendingIntent(R.id.root, open(c))
  AppWidgetManager.getInstance(c).updateAppWidget(ComponentName(c, Widget::class.java), v)
  val nm = c.getSystemService(NotificationManager::class.java)
  if (rest > 0 && set == 0L) {
    nm.createNotificationChannel(NotificationChannel("r", "Descanso", NotificationManager.IMPORTANCE_LOW))
    nm.notify(1, Notification.Builder(c, "r").setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Descanso")
      .setContentText(d.p.getString("cur", "")).setUsesChronometer(true).setWhen(rest).setOngoing(true)
      .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(open(c)).build())
  } else nm.cancel(1)
}

class Widget : AppWidgetProvider() {
  override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = refresh(c)
}
