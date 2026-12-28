package app.treinos;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;
import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Sleep, HRV, resting heart rate and Body Battery on the home screen. */
public final class Widget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        m.updateAppWidget(ids, vista(c, LocalDate.now()));
    }

    static void atualizar(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids = m.getAppWidgetIds(new ComponentName(c, Widget.class));
        if (ids != null && ids.length > 0) m.updateAppWidget(ids, vista(c, LocalDate.now()));
    }

    static RemoteViews vista(Context c, LocalDate hoje) {
        JSONObject dados = Dados.objeto(new File(c.getFilesDir(), Dados.GARMIN)), dias = dados.optJSONObject("dias");
        if (dias == null) dias = new JSONObject();
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setTextViewText(R.id.nome_sono, Lingua.t("Sono"));
        v.setTextViewText(R.id.nome_fc, Lingua.t("FC repouso"));
        // Only Garmin has Body Battery: with the other brands its place goes to the steps.
        Double bateria = Contas.ultimo(dias, hoje, "bateria_max"), passos = bateria == null ? Contas.ultimo(dias, hoje, "passos") : null;
        v.setTextViewText(R.id.nome_bateria, passos != null ? Lingua.t("Passos") : Lingua.t("Bateria"));
        Double sono = Contas.ultimo(dias, hoje, "sono");
        v.setTextViewText(R.id.sono, sono == null ? "–" : Contas.horas(sono));
        v.setTextViewText(R.id.hrv, inteiro(Contas.ultimo(dias, hoje, "hrv")));
        v.setTextViewText(R.id.fc, inteiro(Contas.ultimo(dias, hoje, "fc_repouso")));
        v.setTextViewText(R.id.bateria, inteiro(passos != null ? passos : bateria));
        List<String> maus = new ArrayList<>();
        String frase = Contas.frase(dados, hoje);
        List<JSONObject> sinais = J.lista(Contas.sinais(dias, hoje));
        for (JSONObject s : sinais) if (!s.optBoolean("bom")) maus.add(Lingua.t(s.optString("nome") + "|widget"));
        v.setTextViewText(R.id.estado, sinais.isEmpty() ? Lingua.t("Ainda sem dados") : maus.isEmpty() ? frase != null ? frase : Lingua.t("✓ Tudo dentro do normal")
                : "! " + (frase != null ? frase.substring(0, frase.indexOf(':')) + ". " : "") + Lingua.t("Atenção: {0}", String.join(", ", maus)));
        v.setOnClickPendingIntent(R.id.widget, Trabalho.abrir(c));
        return v;
    }

    private static String inteiro(Double v) {
        return v == null ? "–" : String.valueOf(Math.round(v));
    }
}
