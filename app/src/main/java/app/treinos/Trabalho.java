package app.treinos;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Updates the data in the background and sends the morning notification. */
public final class Trabalho extends JobService {
    private static final int ID = 1;
    static final String CANAL = "manha";
    private volatile Thread fio;

    static void agendar(Context c) {
        JobScheduler j = c.getSystemService(JobScheduler.class);
        if (j.getPendingJob(ID) != null) return;
        j.schedule(new JobInfo.Builder(ID, new ComponentName(c, Trabalho.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true).setPersisted(true).setPeriodic(3600_000L).build());
    }

    static void cancelar(Context c) {
        c.getSystemService(JobScheduler.class).cancel(ID);
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        fio = new Thread(() -> {
            try {
                if (Dados.precisa(this, LocalDateTime.now())) Dados.atualizar(this, Dados.rede, t -> {});
                avisar(this, LocalDateTime.now());
                Widget.atualizar(this);
            } finally {
                jobFinished(p, false);
            }
        }, "atualizar");
        fio.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        Thread f = fio;
        if (f != null) f.interrupt();
        return false; // runs again the next hour
    }

    /** Once a day, when the night's data is in. */
    static void avisar(Context c, LocalDateTime agora) {
        LocalDate hoje = agora.toLocalDate();
        if (!Dados.opcoes(c).getBoolean("aviso", false) || agora.getHour() < 5 || agora.getHour() >= 13 || !podeAvisar(c)) return;
        if (hoje.toString().equals(Dados.opcoes(c).getString("avisado", null))) return;
        JSONObject dados = Dados.objeto(new File(c.getFilesDir(), Dados.GARMIN)), dias = dados.optJSONObject("dias");
        Double sono = J.num(dias, 4, hoje + ".sono");
        if (sono == null) return;
        List<String> maus = new ArrayList<>();
        for (JSONObject s : J.lista(Contas.sinais(dias, hoje))) if (!s.optBoolean("bom")) maus.add(Lingua.t(s.optString("nome")) + ": " + s.optString("texto"));
        Double hrv = J.num(dias, 0, hoje + ".hrv"), fc = J.num(dias, 0, hoje + ".fc_repouso");
        String numeros = hrv != null && fc != null ? Lingua.t("HRV {0} ms, FC em repouso {1} bpm", hrv.intValue(), fc.intValue())
                : hrv != null ? "HRV " + hrv.intValue() + " ms" : fc != null ? Lingua.t("FC em repouso {0} bpm", fc.intValue()) : "";
        String frase = Contas.frase(dados, hoje), texto = (frase == null ? "" : frase + ". ") + (maus.isEmpty() ? Lingua.t("Tudo dentro do normal.") + " " + numeros : Lingua.t("Atenção.") + " " + String.join(". ", maus));
        mostrar(c, Lingua.t("Dormiste {0}", Contas.horas(sono)), texto);
        Dados.opcoes(c).edit().putString("avisado", hoje.toString()).apply();
    }

    /** False if the app's notifications, or only this one, are turned off in Android. */
    static boolean podeAvisar(Context c) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        NotificationChannel canal = n.getNotificationChannel(CANAL);
        return n.areNotificationsEnabled() && (canal == null || canal.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static void criarCanal(Context c) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CANAL, Lingua.t("Aviso de manhã"), NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static void mostrar(Context c, String titulo, String texto) {
        criarCanal(c);
        c.getSystemService(NotificationManager.class).notify(1, new Notification.Builder(c, CANAL).setSmallIcon(R.drawable.ic_aviso).setContentTitle(titulo)
                .setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto)).setAutoCancel(true).setContentIntent(abrir(c)).build());
    }

    /** As soon as the notification is really on, shows an example, just once, to see that it works. */
    static void confirmar(Context c) {
        if (!Dados.opcoes(c).getBoolean("por_confirmar", false) || !Dados.opcoes(c).getBoolean("aviso", false) || !podeAvisar(c)) return;
        Dados.opcoes(c).edit().putBoolean("por_confirmar", false).commit();
        mostrar(c, Lingua.t("O aviso de manhã está ligado"), Lingua.t("É aqui que te digo como dormiste e se estás pronto para treinar."));
    }

    static PendingIntent abrir(Context c) {
        // The same request the app's icon makes: if it is already open, it goes back to where it was.
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE);
    }
}
