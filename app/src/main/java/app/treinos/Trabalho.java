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

/** Atualiza os dados em segundo plano e envia o aviso da manhã. */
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
        return false; // volta a correr na hora seguinte
    }

    /** Uma vez por dia, quando já houver dados da noite. */
    static void avisar(Context c, LocalDateTime agora) {
        LocalDate hoje = agora.toLocalDate();
        if (!Dados.opcoes(c).getBoolean("aviso", false) || agora.getHour() < 5 || agora.getHour() >= 13 || !podeAvisar(c)) return;
        if (hoje.toString().equals(Dados.opcoes(c).getString("avisado", null))) return;
        JSONObject dados = Dados.objeto(new File(c.getFilesDir(), Dados.GARMIN)), dias = dados.optJSONObject("dias");
        Double sono = J.num(dias, 4, hoje + ".sono");
        if (sono == null) return;
        List<String> maus = new ArrayList<>(), numeros = new ArrayList<>();
        for (JSONObject s : J.lista(Contas.sinais(dias, hoje))) if (!s.optBoolean("bom")) maus.add(s.optString("nome") + ": " + s.optString("texto"));
        Double hrv = J.num(dias, 0, hoje + ".hrv"), fc = J.num(dias, 0, hoje + ".fc_repouso");
        if (hrv != null) numeros.add("HRV " + hrv.intValue() + " ms");
        if (fc != null) numeros.add("FC em repouso " + fc.intValue() + " bpm");
        String frase = Contas.frase(dados, hoje), texto = (frase == null ? "" : frase + ". ") + (maus.isEmpty() ? "Tudo dentro do normal. " + String.join(", ", numeros) : "Atenção. " + String.join(". ", maus));
        mostrar(c, "Dormiste " + Contas.horas(sono), texto);
        Dados.opcoes(c).edit().putString("avisado", hoje.toString()).apply();
    }

    /** Falso se as notificações da app, ou só as deste aviso, estiverem desligadas no Android. */
    static boolean podeAvisar(Context c) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        NotificationChannel canal = n.getNotificationChannel(CANAL);
        return n.areNotificationsEnabled() && (canal == null || canal.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static void criarCanal(Context c) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CANAL, "Aviso de manhã", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static void mostrar(Context c, String titulo, String texto) {
        criarCanal(c);
        c.getSystemService(NotificationManager.class).notify(1, new Notification.Builder(c, CANAL).setSmallIcon(R.drawable.ic_aviso).setContentTitle(titulo)
                .setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto)).setAutoCancel(true).setContentIntent(abrir(c)).build());
    }

    /** Logo que o aviso fica mesmo ligado, mostra um exemplo, uma só vez, para se ver que funciona. */
    static void confirmar(Context c) {
        if (!Dados.opcoes(c).getBoolean("por_confirmar", false) || !Dados.opcoes(c).getBoolean("aviso", false) || !podeAvisar(c)) return;
        Dados.opcoes(c).edit().putBoolean("por_confirmar", false).commit();
        mostrar(c, "O aviso de manhã está ligado", "É aqui que te digo como dormiste e se estás pronto para treinar.");
    }

    static PendingIntent abrir(Context c) {
        // O mesmo pedido que o ícone da app faz: se já estiver aberta, volta para onde estava.
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE);
    }
}
