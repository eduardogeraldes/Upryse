package app.treinos;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** The countdown between sets. Android is what wakes the phone at the end, so it works with the screen off and the app closed. */
public final class Descanso extends BroadcastReceiver {
    static final String CONTAGEM = "contagem", FIM = "fim_descanso";
    static final int ID_CONTAGEM = 2, ID_FIM = 3; // 1 is the morning notification
    private static final int MAX = 3600;
    private static final long[] TOQUES = {0, 400, 200, 400, 200, 400};

    static void criarCanais(Context c) {
        NotificationChannel contagem = new NotificationChannel(CONTAGEM, Lingua.t("Contagem do descanso"), NotificationManager.IMPORTANCE_LOW), fim = new NotificationChannel(FIM, Lingua.t("Fim do descanso"), NotificationManager.IMPORTANCE_HIGH);
        contagem.setDescription(Lingua.t("Mostra quanto falta para a série seguinte. Não faz barulho nem vibra."));
        contagem.setShowBadge(false);
        fim.setDescription(Lingua.t("Avisa quando o descanso acaba. Também pode chegar ao relógio."));
        fim.setSound(null, null); // at the end the phone vibrates, even without notifications; here it would vibrate twice
        fim.enableVibration(false);
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(contagem);
        n.createNotificationChannel(fim);
    }

    private static PendingIntent alarme(Context c, String titulo, String texto) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Descanso.class).putExtra("titulo", titulo).putExtra("texto", texto), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Starts counting, in place of any countdown there is. With 0 there is none. */
    static void comecar(Context c, int segundos, String titulo, String texto) {
        if (segundos <= 0) {
            cancelar(c);
            return;
        }
        criarCanais(c);
        vista(c);
        long dura = Math.min(segundos, MAX) * 1000L, quando = SystemClock.elapsedRealtime() + dura;
        AlarmManager a = c.getSystemService(AlarmManager.class);
        PendingIntent p = alarme(c, curto(titulo, Lingua.t("Descanso acabado")), curto(texto, "")); // it is always the same one, so the new alarm takes the place of the previous one
        // On Android 12 this permission can be taken away in the settings. Without it, the notice may come a little late.
        if (Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms()) a.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, p);
        else a.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, p);
        c.getSystemService(NotificationManager.class).notify(ID_CONTAGEM, new Notification.Builder(c, CONTAGEM).setSmallIcon(R.drawable.ic_aviso)
                .setContentTitle(Lingua.t("A descansar")).setContentText(curto(texto, "")).setWhen(System.currentTimeMillis() + dura).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
                .setOngoing(true).setLocalOnly(true).setTimeoutAfter(dura + 1000).setContentIntent(Trabalho.abrir(c)).build());
    }

    static void cancelar(Context c) {
        c.getSystemService(AlarmManager.class).cancel(alarme(c, "", ""));
        c.getSystemService(NotificationManager.class).cancel(ID_CONTAGEM);
        vista(c);
    }

    /** Someone already looking at the app does not need the end notification to stay there. */
    static void vista(Context c) {
        c.getSystemService(NotificationManager.class).cancel(ID_FIM);
    }

    private static String curto(String s, String senao) {
        return s == null || s.trim().isEmpty() ? senao : s.trim().substring(0, Math.min(200, s.trim().length()));
    }

    @Override
    public void onReceive(Context c, Intent i) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        n.cancel(ID_CONTAGEM);
        vibrar(c);
        criarCanais(c);
        n.notify(ID_FIM, new Notification.Builder(c, FIM).setSmallIcon(R.drawable.ic_aviso).setContentTitle(i.getStringExtra("titulo")).setContentText(i.getStringExtra("texto"))
                .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).setTimeoutAfter(10 * 60_000L).setContentIntent(Trabalho.abrir(c)).build());
    }

    private static void vibrar(Context c) {
        Vibrator v = c.getSystemService(Vibrator.class);
        if (v == null || !v.hasVibrator()) return;
        VibrationEffect e = VibrationEffect.createWaveform(TOQUES, -1);
        // Vibrates like an alarm: with the app in the background, Android lets only alarms, calls and notifications vibrate.
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
        else v.vibrate(e, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
    }
}
