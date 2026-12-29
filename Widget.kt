package app.entreno
import android.app.*
import android.content.Context
import android.content.Intent

fun open(c: Context): PendingIntent = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

/** Actualiza la notificación según el estado del entrenamiento. */
fun refresh(c: Context) {
  val d = Data(c)
  val set = if (d.time("end") > 0) 0L else d.time("set"); val rest = d.time("rest")
  val nm = c.getSystemService(NotificationManager::class.java)
  if (rest > 0 && set == 0L) {
    nm.createNotificationChannel(NotificationChannel("r", "Descanso", NotificationManager.IMPORTANCE_LOW))
    nm.notify(1, Notification.Builder(c, "r").setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Descanso")
      .setContentText(d.p.getString("cur", "")).setUsesChronometer(true).setWhen(rest).setOngoing(true)
      .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(open(c)).build())
  } else nm.cancel(1)
}

