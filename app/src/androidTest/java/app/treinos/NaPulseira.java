package app.treinos;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.health.connect.AggregateRecordsGroupedByDurationResponse;
import android.health.connect.AggregateRecordsGroupedByPeriodResponse;
import android.health.connect.AggregateRecordsRequest;
import android.health.connect.AggregateRecordsResponse;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.LocalTimeRangeFilter;
import android.health.connect.ReadRecordsRequestUsingFilters;
import android.health.connect.ReadRecordsResponse;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord;
import android.health.connect.datatypes.AggregationType;
import android.health.connect.datatypes.DataOrigin;
import android.health.connect.datatypes.DistanceRecord;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.FloorsClimbedRecord;
import android.health.connect.datatypes.HeartRateRecord;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.RestingHeartRateRecord;
import android.health.connect.datatypes.SleepSessionRecord;
import android.health.connect.datatypes.StepsRecord;
import android.health.connect.datatypes.TotalCaloriesBurnedRecord;
import android.health.connect.datatypes.WeightRecord;
import android.os.OutcomeReceiver;
import android.service.notification.StatusBarNotification;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** The connection to the watches and bands of other brands, with what PulseiraFalsa wrote to Health Connect. The permissions are given or taken back outside, before each case. */
@TargetApi(34)
final class NaPulseira {
    private static final int VISTOS = 29; // days ago that are whole for sure: without the permission for more, Android shows only the last 30

    private final NoTelemovel t;
    private final Context c;
    private final Rede rede;
    private final Inventados x = new Inventados(LocalDate.now(), ZoneId.systemDefault());
    private Activity a;

    NaPulseira(NoTelemovel t, Context c, Rede rede) {
        this.t = t;
        this.c = c;
        this.rede = rede;
    }

    void correr(String caso) throws Exception {
        Rede verdadeira = Dados.rede;
        Dados.rede = rede;
        try {
            if (caso.equals("sonda")) sonda();
            else if (caso.equals("ler")) ler();
            else if (caso.equals("confere")) confere();
            else if (caso.equals("corrigido")) corrigido();
            else if (caso.equals("parte")) parte();
            else if (caso.equals("mais")) mais();
            else if (caso.equals("nada")) nada();
            else if (caso.equals("fechada")) fechada();
            else if (caso.equals("falha")) falha();
            else if (caso.equals("dia")) dia();
            else if (caso.equals("forca")) forca();
            else if (caso.equals("garmin")) garmin();
            else if (caso.equals("desligar")) desligar();
            else if (caso.equals("ajuda")) ajuda();
            else if (caso.equals("aviso")) aviso();
            else if (caso.equals("repouso")) repouso();
            else if (caso.equals("comgarmin")) comGarmin();
            else if (caso.equals("marca")) marca();
            else if (caso.equals("permitir")) permitir();
            else if (caso.equals("alguns")) alguns();
            else if (caso.equals("recusar")) recusar();
            else if (caso.equals("privacidade")) privacidade();
            else throw new IllegalArgumentException(caso);
        } finally {
            Dados.rede = verdadeira;
        }
    }

    // ---------- What Android does ----------

    private interface Pedido<T> {
        void fazer(OutcomeReceiver<T, HealthConnectException> r);
    }

    private static <T> T esperar(Pedido<T> p) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        p.fazer(new OutcomeReceiver<T, HealthConnectException>() {
            @Override
            public void onResult(T r) {
                f.complete(r);
            }

            @Override
            public void onError(HealthConnectException erro) {
                f.completeExceptionally(erro);
            }
        });
        try {
            return f.get(120, TimeUnit.SECONDS);
        } catch (ExecutionException erro) {
            throw erro.getCause() instanceof HealthConnectException h ? new IllegalStateException("Health Connect " + h.getErrorCode() + ": " + h.getMessage(), h) : erro;
        }
    }

    private <T extends Record> List<T> entre(Class<T> tipo, long de, long ate) throws Exception {
        HealthConnectManager m = c.getSystemService(HealthConnectManager.class);
        ReadRecordsRequestUsingFilters<T> p = new ReadRecordsRequestUsingFilters.Builder<>(tipo).setTimeRangeFilter(new TimeInstantRangeFilter.Builder().setStartTime(Instant.ofEpochMilli(de)).setEndTime(Instant.ofEpochMilli(ate)).build()).setPageSize(1000).build();
        ReadRecordsResponse<T> r = esperar(q -> m.readRecords(p, Runnable::run, q));
        return r.getRecords();
    }

    /** How this Android filters by time, which is not written anywhere. Never fails: it is only to know. */
    private void sonda() throws Exception {
        t.ver("autorizadas", true, Saude.permitidas(c));
        abrir();
        t.ver("à vista", true, estado());
        int k = Inventados.DIA_INTEIRO;
        t.ver("registo de um dia inteiro, pedido a meio do dia", true, entre(HeartRateRecord.class, x.as(k, 12, 0), x.as(k, 13, 0)).size());
        t.ver("registo de um dia inteiro, pedido desde o início", true, entre(HeartRateRecord.class, x.as(k, 0, 0), x.as(k, 13, 0)).size());
        t.ver("noite pedida das 3 às 4", true, entre(SleepSessionRecord.class, x.as(2, 3, 0), x.as(2, 4, 0)).size());
        t.ver("noite pedida das 22 às 24", true, entre(SleepSessionRecord.class, x.as(3, 22, 0), x.as(2, 0, 0)).size());
        t.ver("treino pedido a meio", true, entre(ExerciseSessionRecord.class, x.as(2, 19, 10), x.as(2, 19, 20)).size());
        for (int volta = 0; volta < 2; volta++) for (int d = 4; d >= 0; d--) {
            StringBuilder l = new StringBuilder();
            int n = 0;
            for (HeartRateRecord r : entre(HeartRateRecord.class, x.as(d, 0, 0), x.as(d - 1, 0, 0))) {
                n += r.getSamples().size();
                if (r.getStartTime().toEpochMilli() < x.as(d, 1, 0) || r.getStartTime().toEpochMilli() >= x.as(d, 23, 0)) l.append(r.getMetadata().getClientRecordId()).append(' ').append(r.getSamples().size()).append(", ");
            }
            t.ver("coração de há " + d + " dias", true, n + " leituras; " + l);
        }
        HealthConnectManager m = c.getSystemService(HealthConnectManager.class);
        AggregateRecordsRequest.Builder<Object> tudo = new AggregateRecordsRequest.Builder<>(new LocalTimeRangeFilter.Builder().setStartTime(x.hoje.minusDays(44).atStartOfDay()).setEndTime(LocalDateTime.now()).build());
        Map<String, AggregationType<?>> tipos = new TreeMap<>(Map.of("passos", StepsRecord.STEPS_COUNT_TOTAL, "metros", DistanceRecord.DISTANCE_TOTAL, "andares", FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL, "calorias", TotalCaloriesBurnedRecord.ENERGY_TOTAL,
                "ativas", ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, "repouso", RestingHeartRateRecord.BPM_AVG, "peso", WeightRecord.WEIGHT_AVG));
        for (AggregationType<?> tipo : tipos.values()) tudo.addAggregationType(deTudo(tipo));
        long inicio = System.currentTimeMillis();
        List<AggregateRecordsGroupedByPeriodResponse<Object>> porDia = esperar(q -> m.aggregateGroupByPeriod(tudo.build(), Period.ofDays(1), Runnable::run, q));
        t.ver("45 dias de totais", true, porDia.size() + " em " + (System.currentTimeMillis() - inicio) + " ms");
        for (int d : new int[] {0, 10, 14, 15, 16, 43, 44}) if (d < porDia.size()) {
            StringBuilder l = new StringBuilder();
            tipos.forEach((nome, tipo) -> l.append(nome).append(' ').append(porDia.get(d).get(deTudo(tipo))).append(' ').append(porDia.get(d).getZoneOffset(deTudo(tipo))).append("; "));
            t.ver("dia " + porDia.get(d).getStartTime(), true, l);
        }
        inicio = System.currentTimeMillis();
        AggregateRecordsResponse<Object> junto = esperar(q -> m.aggregate(tudo.build(), Runnable::run, q));
        StringBuilder quem = new StringBuilder();
        tipos.forEach((nome, tipo) -> quem.append(nome).append(' ').append(junto.get(deTudo(tipo))).append(' ').append(junto.getDataOrigins(deTudo(tipo)).stream().map(DataOrigin::getPackageName).toList()).append("; "));
        t.ver("tudo somado", true, quem + " em " + (System.currentTimeMillis() - inicio) + " ms");
        for (int dias : new int[] {7, 30}) {
            long antes = System.currentTimeMillis();
            String r;
            try {
                AggregateRecordsRequest.Builder<Long> b = new AggregateRecordsRequest.Builder<>(new TimeInstantRangeFilter.Builder().setStartTime(Instant.ofEpochMilli(x.as(dias - 1, 0, 0))).setEndTime(Instant.ofEpochMilli(x.as(-1, 0, 0))).build());
                for (AggregationType<Long> tipo : List.of(HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX, HeartRateRecord.HEART_MEASUREMENTS_COUNT)) b.addAggregationType(tipo);
                List<AggregateRecordsGroupedByDurationResponse<Long>> l = esperar(q -> m.aggregateGroupByDuration(b.build(), Duration.ofMinutes(30), Runnable::run, q));
                int cheios = 0;
                Instant primeiro = null;
                for (AggregateRecordsGroupedByDurationResponse<Long> g : l) if (g.get(HeartRateRecord.HEART_MEASUREMENTS_COUNT) != null && g.get(HeartRateRecord.HEART_MEASUREMENTS_COUNT) > 0) {
                    if (primeiro == null) primeiro = g.getStartTime();
                    cheios++;
                }
                r = l.size() + " meias horas, " + cheios + " com dados, a primeira " + primeiro + (cheios > 36 * (dias - 1) ? ", pela hora de cada leitura" : ", pelo início de cada registo");
            } catch (Exception erro) {
                r = erro.toString();
            }
            t.ver(dias + " dias em meias horas", true, r + " em " + (System.currentTimeMillis() - antes) + " ms");
        }
    }

    @SuppressWarnings("unchecked")
    private static AggregationType<Object> deTudo(AggregationType<?> tipo) {
        return (AggregationType<Object>) tipo;
    }

    // ---------- Reading everything ----------

    private void ler() throws Exception {
        NoTelemovel.limpar(c);
        abrir();
        Saude.ligar(c);
        t.ver("tudo autorizado", Saude.permitidas(c).size() == Saude.PARTES.length && Saude.podeLer(c), Saude.permitidas(c).size() + ", " + estado());
        long tempo = atualizar(rede);
        t.ver("primeira leitura sem avisos", avisos().length() == 0, avisos() + " em " + tempo + " ms");
        comparar(new TreeSet<>());
        String antes = lidos();
        tempo = atualizar(rede);
        String depois = lidos();
        t.ver("ler outra vez dá o mesmo", avisos().length() == 0 && antes.equals(depois), avisos() + " em " + tempo + " ms " + diferentes(antes, depois));
        for (int d : new int[] {1, 3}) { // as if the last time had been days ago: the window moves, and what was already good stays as it was
            JSONObject dados = Dados.objeto(ficheiro());
            J.por(dados, "ate", x.hoje.minusDays(d).toString());
            Dados.escrever(ficheiro(), dados.toString());
            atualizar(rede);
            t.ver("ler " + d + " dias depois dá o mesmo", avisos().length() == 0 && lidos().equals(depois), diferentes(depois, lidos()));
        }
        Dados.escrever(new File(c.getExternalFilesDir(null), "pulseira.json"), Dados.paraEcra(c)); // so the computer can look at what the phone produced
    }

    /** What the app has, without the calories: the part burned at rest is worked out by Android, which gives a little more or less depending on the dates asked for. */
    private String lidos() {
        JSONObject dados = Dados.objeto(ficheiro());
        for (Iterator<String> i = dados.optJSONObject("dias").keys(); i.hasNext(); ) dados.optJSONObject("dias").optJSONObject(i.next()).remove("calorias");
        return arrumado(dados);
    }

    /** The same data written always in the same order. */
    private static String arrumado(Object v) {
        if (v instanceof JSONArray l) {
            List<String> partes = new ArrayList<>();
            for (int i = 0; i < l.length(); i++) partes.add(arrumado(l.opt(i)));
            return "[" + String.join(",", partes) + "]";
        }
        if (!(v instanceof JSONObject o)) return v instanceof String s ? JSONObject.quote(s) : String.valueOf(v);
        TreeMap<String, String> partes = new TreeMap<>();
        for (Iterator<String> i = o.keys(); i.hasNext(); ) {
            String k = i.next();
            partes.put(k, JSONObject.quote(k) + ":" + arrumado(o.opt(k)));
        }
        return "{" + String.join(",", partes.values()) + "}";
    }

    private String diferentes(String antes, String depois) throws Exception {
        JSONObject a = new JSONObject(antes), b = new JSONObject(depois);
        StringBuilder l = new StringBuilder();
        for (int k = 0; k < 47; k++) {
            String d = x.hoje.minusDays(k).toString(), v = String.valueOf(a.optJSONObject("dias").opt(d)), w = String.valueOf(b.optJSONObject("dias").opt(d));
            if (!v.equals(w)) l.append(d).append(": ").append(v).append(" e depois ").append(w).append("; ");
        }
        return l + (a.optJSONObject("atividades").toString().equals(b.optJSONObject("atividades").toString()) ? "" : "treinos diferentes");
    }

    /** The Health Connect Android 14 came with, before the updates: it does not know the permission to read further back. */
    private boolean primeira() {
        try {
            c.getPackageManager().getPermissionInfo("android.permission.health.READ_HEALTH_DATA_HISTORY", 0);
            return false;
        } catch (PackageManager.NameNotFoundException erro) {
            return true;
        }
    }

    /** Every day against what the band wrote, worked out here from the recipe and not from what the app says. */
    private void comparar(TreeSet<Integer> fora) {
        JSONObject dias = Dados.objeto(ficheiro()).optJSONObject("dias"), atividades = Dados.objeto(ficheiro()).optJSONObject("atividades");
        for (Campo campo : campos()) {
            StringBuilder mal = new StringBuilder();
            int certos = 0, vazios = 0;
            for (int k = 0; k < VISTOS; k++) {
                if (fora.contains(k)) continue;
                Double certo = campo.valor.de(k), app = J.num(dias.optJSONObject(x.hoje.minusDays(k).toString()), 6, campo.nome);
                if (campo.nome.equals("calorias") && primeira() && (k == 0 || x.corrida(k))) { // the first Health Connect makes millions of them where the band left a gap: better none
                    if (app == null) vazios++;
                    else mal.append(" há ").append(k).append(" dias ").append(app);
                    continue;
                }
                if (certo == null && app == null) vazios++;
                else if (certo != null && app != null && Math.abs(certo - app) <= campo.folga) certos++;
                else if (mal.length() < 300) mal.append(" há ").append(k).append(" dias devia ser ").append(certo).append(" e é ").append(app).append(";");
            }
            t.ver("dias: " + campo.nome, mal.length() == 0 && certos > 0, certos + " certos, " + vazios + " vazios" + mal);
        }
        int esperados = 0;
        StringBuilder mal = new StringBuilder();
        for (int k = 0; k < VISTOS; k++) if (x.treino(k) != null) {
            esperados++;
            long[] w = x.treino(k);
            JSONObject o = atividades.optJSONObject(String.valueOf(w[0] / 1000));
            boolean corrida = x.corrida(k);
            Object[][] certo = {{"km", corrida ? Inventados.METROS_CORRIDA / 1000 : 0., .001}, {"duracao_s", (w[1] - w[0]) / 1000., 0.}, {"movimento_s", (w[1] - w[0]) / 1000. - (k == Inventados.COM_PAUSA ? 300 : 0), 0.}, {"fc_media", corrida ? 150. : 120., 1.},
                    {"fc_max", corrida ? 150. : 130., 0.}, {"subida", corrida ? Inventados.SUBIDA : null, 0.}, {"calorias", corrida ? Inventados.KCAL_CORRIDA : 90., 1.}};
            for (Object[] n : certo) {
                Double app = J.num(o, 6, (String) n[0]);
                if (n[1] == null ? app != null : app == null || Math.abs((Double) n[1] - app) > (Double) n[2]) mal.append(" há ").append(k).append(" dias ").append(n[0]).append(" devia ser ").append(n[1]).append(" e é ").append(app).append(";");
            }
            boolean ficheiro = new File(new File(c.getFilesDir(), Dados.FORCA), w[0] / 1000 + ".json").exists();
            if (ficheiro == corrida) mal.append(" há ").append(k).append(" dias o ficheiro da força ").append(ficheiro ? "existe" : "falta").append(";");
        }
        int doDia = 0;
        for (Iterator<String> i = atividades.keys(); i.hasNext(); ) if (Long.parseLong(i.next()) * 1000 >= x.as(VISTOS - 1, 0, 0)) doDia++;
        t.ver("treinos", mal.length() == 0 && doDia == esperados, doDia + " de " + esperados + (mal.length() > 500 ? mal.substring(0, 500) : mal));
        TreeSet<String> nomes = new TreeSet<>();
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) nomes.add(i.next());
        t.ver("dias guardados", true, nomes.size() + ", de " + nomes.first() + " a " + nomes.last() + "; o primeiro: " + dias.optJSONObject(nomes.first()));
        t.ver("quem deu os dados", "[\"app.treinos.test\"]".equals(String.valueOf(Dados.objeto(ficheiro()).optJSONArray("apps"))), Dados.objeto(ficheiro()).optJSONArray("apps"));
    }

    // ---------- What changes ----------

    /** After PulseiraFalsa has corrected a night, deleted two workouts and added one. */
    private void corrigido() throws Exception {
        JSONObject antes = Dados.objeto(ficheiro());
        abrir();
        long tempo = atualizar(rede);
        JSONObject agora = Dados.objeto(ficheiro()), dia = agora.optJSONObject("dias").optJSONObject(x.hoje.minusDays(1).toString()), atividades = agora.optJSONObject("atividades");
        t.ver("noite corrigida", avisos().length() == 0 && Math.abs(J.num(dia, 6, "sono") - horas(dormiu(1)) - 1) < .006 && J.num(dia, 0, "levantou") == 490, dia.opt("sono") + " horas, levantou " + dia.opt("levantou") + ", em " + tempo + " ms");
        String corrida = String.valueOf(x.treino(1)[0] / 1000), forca = String.valueOf(x.treino(2)[0] / 1000), ioga = String.valueOf(x.as(1, 10, 0) / 1000);
        t.ver("treinos apagados na marca saem daqui", antes.optJSONObject("atividades").has(corrida) && antes.optJSONObject("atividades").has(forca) && !atividades.has(corrida) && !atividades.has(forca) && !new File(new File(c.getFilesDir(), Dados.FORCA), forca + ".json").exists(), atividades.length() + " de " + antes.optJSONObject("atividades").length());
        t.ver("treino que chegou depois", atividades.has(ioga), atividades.opt(ioga));
        StringBuilder mal = new StringBuilder();
        for (int k = 0; k < VISTOS; k++) if (k != 1) {
            String d = x.hoje.minusDays(k).toString(), a = arrumado(antes.optJSONObject("dias").opt(d)), b = arrumado(agora.optJSONObject("dias").opt(d));
            if (!a.equals(b)) mal.append(' ').append(d).append(": ").append(a).append(" e agora ").append(b);
        }
        t.ver("os outros dias não mudam", mal.length() == 0, mal);
    }

    /** Only sleep and steps were allowed. */
    private void parte() throws Exception {
        NoTelemovel.limpar(c);
        abrir();
        Saude.ligar(c);
        long tempo = atualizar(rede);
        JSONObject dados = Dados.objeto(ficheiro());
        TreeSet<String> campos = new TreeSet<>();
        for (Iterator<String> i = dados.optJSONObject("dias").keys(); i.hasNext(); ) for (Iterator<String> k = dados.optJSONObject("dias").optJSONObject(i.next()).keys(); k.hasNext(); ) campos.add(k.next());
        t.ver("só o que foi autorizado", Saude.permitidas(c).toString().equals("[SLEEP, STEPS]") && avisos().length() == 0 && campos.toString().equals("[acordado, deitou, levantou, leve, passos, profundo, rem, sono, sono_acordou]") && dados.optJSONObject("atividades").length() == 0,
                Saude.permitidas(c) + " " + campos + " " + avisos() + " em " + tempo + " ms");
        String partes = String.valueOf(Saude.estado(c, dados).optJSONObject("partes"));
        t.ver("o ecrã sabe o que falta", partes.equals("{\"sono\":true,\"fc\":false,\"passos\":true,\"treinos\":false,\"peso\":false}"), partes);
        LocalDate d = x.hoje.minusDays(2);
        Dados.pedirSaude(c, x.hoje.minusDays(20), false);
        t.ver("um dia sem o coração", Dados.pedirSaude(c, d, false) == null && new JSONObject(Dados.curvas(c, d)).optJSONArray("fc").length() == 0 && Dados.pedirSaude(c, d, true) == null && new JSONObject(Conta.extras(c, d)).optJSONArray("fases").length() > 5, Dados.curvas(c, d));
    }

    /** The rest was allowed later: it has to read that from the beginning too, and not only the last week. */
    private void mais() throws Exception {
        abrir();
        long tempo = atualizar(rede);
        t.ver("lê para trás o que foi autorizado agora", Saude.permitidas(c).size() == Saude.PARTES.length && avisos().length() == 0, avisos() + " em " + tempo + " ms");
        comparar(new TreeSet<>());
        for (int k : new int[] {2, 20}) { // both were asked for when the heart was not allowed yet
            String erro = Dados.pedirSaude(c, x.hoje.minusDays(k), false);
            int n = new JSONObject(Dados.curvas(c, x.hoje.minusDays(k))).optJSONArray("fc").length();
            t.ver("há " + k + " dias, a curva do coração aparece depois de o autorizar", n == 720, n + " pontos " + erro);
        }
    }

    /** Everything was taken back in the Android settings. */
    private void nada() throws Exception {
        String antes = Dados.objeto(ficheiro()).optJSONObject("dias").toString();
        abrir();
        atualizar(rede);
        t.ver("sem autorização explica e guarda o que tinha", Saude.permitidas(c).isEmpty() && avisos().toString().equals("[\"O Android já não deixa ler os dados da tua pulseira. Volta a permitir nas Definições.\"]") && Dados.objeto(ficheiro()).optJSONObject("dias").toString().equals(antes), avisos());
        String erro = Dados.pedirSaude(c, x.hoje, false);
        t.ver("um dia sem autorização", true, erro + " " + Dados.curvas(c, x.hoje));
        // Goes to Android's screen from the band's page and comes back without allowing anything.
        esperar(180, () -> js("typeof redesenhar === 'function' && document.getElementById('pagina').innerText.length > 20").equals("true"));
        js("window.vezes = 0; (f => { window.redesenhar = () => { vezes++; f(); }; })(window.redesenhar); abrir('marca'); 1");
        String texto = js("document.getElementById('pagina').innerText").replaceAll("\\s+", " ");
        t.ver("a página da pulseira diz que falta autorização", texto.startsWith("Sem autorização O Android já não deixa a app ler os teus dados."), texto);
        js("vezes = 0; 1");
        carregar("Abrir as autorizações");
        t.ver("abre o ecrã do Android", esperar(60, () -> aFrente(ANDROID)), textos());
        Thread.sleep(2500);
        for (int i = 0; i < 4 && !aFrente(c.getPackageName()); i++) {
            t.comando("input keyevent KEYCODE_BACK");
            Thread.sleep(2500);
        }
        t.ver("ao voltar sem permitir nada, redesenha e diz o mesmo", esperar(30, () -> !js("vezes").equals("0")) && js("document.getElementById('pagina').innerText").replaceAll("\\s+", " ").equals(texto) && !Registo.texto().contains("! página"), js("vezes") + " vezes, " + Registo.texto());
    }

    /** Without its screen in front it does not even try, and nothing can change or complain. Android itself still answers here, because a test counts as open; with the app really closed it refuses. */
    private void fechada() throws Exception {
        String antes = Dados.ler(ficheiro(), ""), estado = Dados.ler(new File(c.getFilesDir(), Dados.ESTADO), "");
        t.ver("fechada não lê", Saude.ligada(c) && !Saude.podeLer(c) && !Dados.precisa(c, LocalDateTime.now().plusDays(1)), estado());
        atualizar(rede);
        t.ver("e não muda nada", Dados.ler(ficheiro(), "").equals(antes) && avisos().length() == 0, avisos() + ", estado antes " + estado + " e depois " + Dados.ler(new File(c.getFilesDir(), Dados.ESTADO), ""));
        t.ver("a hora dos dados só muda se a pulseira tiver sido lida", new JSONObject(estado).optLong("quando") == Dados.objeto(new File(c.getFilesDir(), Dados.ESTADO)).optLong("quando"), Chaves.existe(c, Chaves.LYFTA) ? "com o Lyfta" : "sem o Lyfta");
        String r;
        try {
            r = entre(SleepSessionRecord.class, x.as(2, 0, 0), x.as(1, 0, 0)).size() + " noites";
        } catch (Exception erro) {
            r = erro.toString();
        }
        t.ver("o que o Android responde sem ecrã", true, r);
    }

    /** The workouts cannot be kept, because there is a file where their folder should be: the rest is read all the same, and only once in full. */
    private void falha() throws Exception {
        NoTelemovel.limpar(c);
        abrir();
        Saude.ligar(c);
        File pasta = new File(c.getFilesDir(), Dados.FORCA);
        String[] la = pasta.list();
        t.ver("ainda não há treinos", (!pasta.exists() || la != null && la.length == 0 && pasta.delete()) && pasta.createNewFile(), "");
        long tempo = atualizar(rede);
        JSONObject dados = Dados.objeto(ficheiro());
        String aviso = avisos().toString();
        t.ver("uma parte falha e as outras leem-se", aviso.equals("[\"Não consegui ler as atividades da Saúde Connect.\"]") && dia(dados, 2).has("sono") && dia(dados, 2).has("hrv") && dia(dados, 28).has("passos") && !dados.has("ate") && dados.optLong("falhou") > 0,
                aviso + " em " + tempo + " ms, " + dados.optJSONObject("dias").length() + " dias");

        esperar(120, () -> js("!!ocupado").equals("false")); // the page had also asked for a reading, and it would write over what comes next
        dados = Dados.objeto(ficheiro());
        for (int k : new int[] {3, 20}) dia(dados, k).remove("passos"); // to see which days are read again
        Dados.escrever(ficheiro(), dados.toString());
        String antes = arrumado(dados);
        tempo = atualizar(rede);
        dados = Dados.objeto(ficheiro());
        t.ver("logo a seguir lê só a última semana", avisos().toString().equals(aviso) && dia(dados, 3).has("passos") && !dia(dados, 20).has("passos") && !dados.has("ate"), avisos() + " em " + tempo + " ms");
        J.por(dia(dados, 3), "passos", null);
        t.ver("e não muda mais nada", arrumado(dados.optJSONObject("dias")).equals(arrumado(new JSONObject(antes).optJSONObject("dias"))), diferentes(antes, arrumado(dados)));

        t.ver("já dá para guardar os treinos", pasta.delete(), "");
        tempo = atualizar(rede);
        dados = Dados.objeto(ficheiro());
        t.ver("se a curta correr bem, a completa continua por fazer", avisos().length() == 0 && !dados.has("ate") && !dia(dados, 20).has("passos") && dados.optJSONObject("atividades").length() > 0, avisos() + " em " + tempo + " ms");
        J.por(dados, "falhou", dados.optLong("falhou") - 2 * Inventados.HORA);
        Dados.escrever(ficheiro(), dados.toString());
        tempo = atualizar(rede);
        dados = Dados.objeto(ficheiro());
        t.ver("ao fim de uma hora volta a ler tudo", avisos().length() == 0 && x.hoje.toString().equals(dados.optString("ate")), avisos() + " em " + tempo + " ms");
        comparar(new TreeSet<>());
    }

    private JSONObject dia(JSONObject dados, int k) {
        return dados.optJSONObject("dias").optJSONObject(x.hoje.minusDays(k).toString());
    }

    // ---------- One day ----------

    private void dia() throws Exception {
        abrir();
        Saude.ligar(c);
        for (int k : new int[] {0, 1, Inventados.DIA_INTEIRO, Inventados.PARTIDA, Inventados.SEM_FASES, 20}) {
            LocalDate d = x.hoje.minusDays(k);
            for (File f : new File[] {new File(new File(c.getFilesDir(), Dados.CURVAS), d + ".json"), Conta.ficheiro(c, d)}) if (f.exists() && !f.delete()) t.ver("apagar", false, f);
            long antes = System.currentTimeMillis();
            String erro = Dados.pedirSaude(c, d, false);
            long meio = System.currentTimeMillis();
            erro += Dados.pedirSaude(c, d, true);
            long fim = System.currentTimeMillis();
            JSONObject curvas = new JSONObject(Dados.curvas(c, d)), extras = new JSONObject(Conta.extras(c, d));
            JSONArray fc = curvas.optJSONArray("fc"), hrv = curvas.optJSONArray("hrv"), fases = extras.optJSONArray("fases"), passos = extras.optJSONArray("passos");
            StringBuilder mal = new StringBuilder();
            long[] w = x.treino(k);
            for (int i = 0; i < fc.length(); i++) {
                long quando = x.as(k, 0, 0) + (long) (fc.optJSONArray(i).optDouble(0) * Inventados.MIN);
                double v = fc.optJSONArray(i).optDouble(1), certo = w != null && quando >= w[0] && quando < w[1] ? x.corrida(k) ? 150 : 120 : x.bpm(k, quando);
                if (Math.abs(v - certo) > (certo == 120 ? 10 : 0) && mal.length() < 200) mal.append(" às ").append(Instant.ofEpochMilli(quando)).append(" devia ser ").append(certo).append(" e é ").append(v);
            }
            int minutos = k > 0 ? 1440 : (int) ((antes - x.as(0, 0, 0)) / Inventados.MIN);
            t.ver("há " + k + " dias, curva do coração", erro.equals("nullnull") && mal.length() == 0 && Math.abs(fc.length() - minutos / 2) <= 2 + (k == 0 ? 15 : 0), fc.length() + " pontos em " + (meio - antes) + " ms" + mal);
            t.ver("há " + k + " dias, curva da HRV", x.comHrv(k) ? hrv.length() == 12 : hrv.length() == 0, hrv);
            JSONArray certas = new JSONArray();
            if (k != Inventados.SEM_FASES) for (long[] f : x.fases(k)) certas.put(new JSONArray().put((Object) minuto(k, f[0])).put((Object) minuto(k, f[1])).put((Object) (f[2] == 5 ? 0. : f[2] == 4 ? 1. : f[2] == 6 ? 2. : 3.)));
            if (k == Inventados.PARTIDA) {
                certas.optJSONArray(4).remove(1); // up for forty minutes and not ten, and light sleep until the end
                certas = new JSONArray();
                for (int i = 0; i < 4; i++) certas.put(new JSONArray().put((Object) minuto(k, x.fases(k).get(i)[0])).put((Object) minuto(k, x.fases(k).get(i)[1])).put((Object) new double[] {1, 0, 1, 2}[i]));
                certas.put(new JSONArray().put((Object) minuto(k, x.intervalo()[0])).put((Object) minuto(k, x.intervalo()[1])).put((Object) 3.)).put(new JSONArray().put((Object) minuto(k, x.intervalo()[1])).put((Object) minuto(k, x.levantou(k))).put((Object) 1.));
            }
            t.ver("há " + k + " dias, fases do sono", fases.toString().equals(certas.toString()), fases + (fases.toString().equals(certas.toString()) ? "" : " e devia ser " + certas) + " em " + (fim - meio) + " ms");
            mal = new StringBuilder();
            double soma = 0;
            for (int i = 0; i < passos.length(); i++) {
                int h = (int) (passos.optJSONArray(i).optDouble(0) / 60);
                double v = passos.optJSONArray(i).optDouble(1), certo = x.corrida(k) && h == 18 ? Inventados.PASSOS_CORRIDA : x.passos(k, h);
                soma += v;
                if (v != certo) mal.append(" às ").append(h).append(" devia ser ").append(certo).append(" e é ").append(v);
            }
            t.ver("há " + k + " dias, passos por hora", mal.length() == 0 && soma == x.passosDoDia(k, ate(k)), passos.length() + " horas, " + soma + " passos" + mal);
        }
        long antes = System.currentTimeMillis();
        String erro = Dados.pedirSaude(c, x.hoje.minusDays(20), false) + Dados.pedirSaude(c, x.hoje.minusDays(20), true);
        t.ver("um dia já lido não se pede outra vez", erro.equals("nullnull") && System.currentTimeMillis() - antes < 1500, System.currentTimeMillis() - antes + " ms");
    }

    private double minuto(int k, long quando) {
        return (quando - x.as(k, 0, 0)) / (double) Inventados.MIN;
    }

    // ---------- Own workouts and the other connections ----------

    /** A strength workout logged in the app, finished when the band finished it: twelve sets of a minute and a half. */
    private JSONObject treinoMeu(int k) {
        JSONArray series = new JSONArray();
        long[] w = x.treino(k);
        for (int i = 0; i < 12; i++) series.put(J.obj("exercicio", i < 6 ? "Supino" : "Remo", "peso", 60, "reps", 10, "rir", 2, "quando", w[0] + (i * 180 + 90) * 1000L));
        return J.obj("id", String.valueOf(w[0]), "titulo", "Peito", "inicio", w[0], "fim", w[1], "series", series);
    }

    private JSONArray sessoes() throws Exception {
        return new JSONObject(Dados.paraEcra(c)).optJSONArray("sessoes");
    }

    private void esperarFila(MainActivity.Ponte p, String oque, Condicao c) throws Exception {
        long antes = System.currentTimeMillis();
        while (!c.certa() && System.currentTimeMillis() - antes < 240_000) Thread.sleep(500);
        t.ver(oque, c.certa(), (System.currentTimeMillis() - antes) + " ms");
    }

    private interface Condicao {
        boolean certa() throws Exception;
    }

    private void forca() throws Exception {
        abrir();
        MainActivity.Ponte p = ((MainActivity) a).new Ponte();
        p.registo(true);
        String erro = p.guardarTreino(treinoMeu(6).toString());
        esperarFila(p, "o treino da app junta-se à pulseira" + erro, () -> sessoes().length() > 0);
        JSONObject s = sessoes().optJSONObject(0);
        StringBuilder mal = new StringBuilder();
        JSONArray l = s == null ? new JSONArray() : s.optJSONArray("series");
        for (int i = 0; i < l.length(); i++) if (!(J.ou0(J.num(l.opt(i), 0, "fc_media")) >= 118 && J.ou0(J.num(l.opt(i), 0, "fc_pico")) == 130 && J.ou0(J.num(l.opt(i), 0, "fim_s")) == 90 + 180 * i)) mal.append(' ').append(i + 1).append(": ").append(l.opt(i));
        t.ver("cada série com o coração da pulseira", l.length() == 12 && mal.length() == 0, (s == null ? "" : s.optString("modo") + ", " + s.optString("data") + ", " + l.opt(0)) + mal);
        Chaves.guardar(c, Chaves.LYFTA, "L");
        long tempo = atualizar(rede);
        JSONObject ecra = new JSONObject(Dados.paraEcra(c));
        t.ver("pulseira e Lyfta ao mesmo tempo", avisos().length() == 0 && ecra.optJSONArray("lyfta").length() > 0 && Saude.ligada(c) && sessoes().length() > 0, avisos() + ", " + ecra.optJSONArray("lyfta").length() + " treinos do Lyfta, em " + tempo + " ms");
        comparar(new TreeSet<>());
    }

    private String daPulseira() {
        StringBuilder l = new StringBuilder();
        for (String n : new String[] {Dados.CURVAS, Dados.FORCA, Conta.EXTRAS}) {
            String[] f = new File(c.getFilesDir(), n).list();
            l.append(n).append(' ').append(f == null ? 0 : f.length).append(", ");
        }
        return l + (ficheiro().exists() ? "com garmin.json" : "sem garmin.json");
    }

    /** One watch at a time: with a Garmin key, what the band gave goes away and the own workouts stay. */
    private void garmin() throws Exception {
        abrir();
        Dados.pedirSaude(c, x.hoje.minusDays(1), false);
        t.ver("antes", Saude.ligada(c) && Dados.objeto(ficheiro()).has("apps"), daPulseira());
        MainActivity.Ponte p = ((MainActivity) a).new Ponte();
        p.registo(true);
        t.ver("um treino da app", p.guardarTreino(treinoMeu(6).toString()).isEmpty(), "");
        esperarFila(p, "junto à pulseira", () -> sessoes().length() > 0);
        int meus = Meus.ler(c.getFilesDir()).size();
        p.guardarChaves("chave-secreta-", "");
        t.ver("deixa logo de contar", !Saude.ligada(c), estado());
        esperarFila(p, "chegam os dados do Garmin", () -> {
            JSONObject o = Dados.objeto(ficheiro()); // read only once: in between it is deleted and written again
            return o.optJSONObject("dias") != null && o.optJSONObject("dias").length() > 0 && !o.has("apps");
        });
        String texto = Dados.ler(ficheiro(), "");
        t.ver("não fica nada da pulseira", !texto.contains("fcr_contas") && !texto.contains("app.treinos.test") && !texto.contains(String.valueOf(x.treino(8)[0] / 1000)) && !new File(new File(c.getFilesDir(), Dados.CURVAS), x.hoje.minusDays(1) + ".json").exists(), daPulseira());
        t.ver("os treinos da app ficam", meus > 0 && Meus.ler(c.getFilesDir()).size() == meus, meus + ", sessões " + sessoes().length());
        Thread.sleep(2000);
        t.ver("sem avisos", avisos().length() == 0, avisos());
    }

    private void desligar() throws Exception {
        NoTelemovel.limpar(c);
        abrir();
        Saude.ligar(c);
        atualizar(rede);
        Dados.pedirSaude(c, x.hoje.minusDays(1), false);
        Dados.pedirSaude(c, x.hoje.minusDays(1), true);
        MainActivity.Ponte p = ((MainActivity) a).new Ponte();
        p.registo(true);
        p.guardarTreino(treinoMeu(6).toString());
        esperarFila(p, "tudo ligado", () -> sessoes().length() == 1);
        t.ver("antes", ficheiro().exists(), daPulseira());
        p.desligarSaude();
        t.ver("deixa logo de contar", !Saude.ligada(c) && !Dados.temLigacoes(c), estado());
        esperarFila(p, "apaga o que leu", () -> daPulseira().equals("curvas 0, forca 0, extras 0, sem garmin.json"));
        t.ver("o treino da app fica, sem o coração", Meus.ler(c.getFilesDir()).size() == 1 && sessoes().length() == 0, daPulseira() + ", sessões " + sessoes());
        atualizar(rede);
        t.ver("desligada não volta a ler", !ficheiro().exists() || Dados.objeto(ficheiro()).length() == 0, daPulseira());
    }

    // ---------- Help, notification and widget ----------

    private void ajuda() throws Exception {
        abrir();
        atualizar(rede);
        String r = Registo.relatorio(c);
        t.ver("relatório", r.contains("Saúde Connect: dados de Pulseira de teste") && r.contains("Pode ler: sleep, heart_rate"), r);
        JSONObject dados = Dados.objeto(ficheiro());
        StringBuilder mal = new StringBuilder();
        for (Iterator<String> i = dados.optJSONObject("atividades").keys(); i.hasNext(); ) {
            String id = i.next();
            if (r.contains(id)) mal.append(" treino ").append(id);
        }
        for (Iterator<String> i = dados.optJSONObject("dias").keys(); i.hasNext(); ) {
            String d = i.next();
            if (r.contains(d)) mal.append(" dia ").append(d);
            for (String campo : new String[] {"peso", "sono", "calorias", "passos"}) {
                String v = String.valueOf(dados.optJSONObject("dias").optJSONObject(d).opt(campo)).replaceAll("\\.0$", "");
                if (v.length() > 3 && !v.equals("null") && r.matches("(?s).*\\b" + v.replace(".", "[.,]") + "\\b.*")) mal.append(' ').append(campo).append(' ').append(v);
            }
        }
        t.ver("relatório sem valores da pessoa", mal.length() == 0 && !r.contains("Corrida inventada"), mal);
    }

    private void aviso() throws Exception {
        abrir();
        atualizar(rede);
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.cancelAll();
        Dados.opcoes(c).edit().putBoolean("aviso", true).remove("avisado").commit();
        Trabalho.avisar(c, x.hoje.atTime(8, 0));
        StatusBarNotification[] l = {};
        for (int i = 0; i < 30 && l.length == 0; i++) {
            Thread.sleep(500);
            l = m.getActiveNotifications();
        }
        String texto = l.length == 0 ? "nenhum" : l[0].getNotification().extras.getCharSequence("android.title") + " | " + l[0].getNotification().extras.getCharSequence("android.text");
        t.ver("aviso da manhã", texto.startsWith("Dormiste 7 h 50 | ") && !texto.matches(".*(null|NaN|undefined).*"), texto);
        android.view.View[] v = new android.view.View[1];
        t.runOnMainSync(() -> v[0] = Widget.vista(c, x.hoje).apply(c, new FrameLayout(c)));
        StringBuilder w = new StringBuilder();
        for (int id : new int[] {R.id.nome_sono, R.id.sono, R.id.hrv, R.id.nome_fc, R.id.fc, R.id.nome_bateria, R.id.bateria, R.id.estado}) w.append(((TextView) v[0].findViewById(id)).getText()).append(" / ");
        t.ver("widget", w.toString().startsWith("Sono / 7 h 50 / 40 / FC repouso / " + x.calma(0) + " / Passos / " + x.passosDoDia(0, ate(0)) + " / "), w);
    }

    /** The brand writes its own resting heart rate for every day: that is the one that counts. */
    private void repouso() throws Exception {
        NoTelemovel.limpar(c);
        abrir();
        Saude.ligar(c);
        atualizar(rede);
        JSONObject dias = Dados.objeto(ficheiro()).optJSONObject("dias");
        StringBuilder mal = new StringBuilder();
        for (int k = 0; k < VISTOS; k++) {
            Double v = J.num(dias.optJSONObject(x.hoje.minusDays(k).toString()), 0, "fc_repouso");
            if (v == null || v != 60 + k % 4) mal.append(" há ").append(k).append(" dias ").append(v);
        }
        t.ver("a FC em repouso da marca ganha", avisos().length() == 0 && mal.length() == 0, avisos().toString() + mal);
    }

    /** Looks at what the app itself read, with no test running: nothing is read here. */
    private void confere() throws Exception {
        t.ver("a leitura chegou ao fim", x.hoje.toString().equals(Dados.objeto(ficheiro()).optString("ate")) && avisos().length() == 0, avisos().toString());
        comparar(new TreeSet<>());
    }

    /** Somebody who has a Garmin and has just updated: this connection does not get in the way. */
    private void comGarmin() throws Exception {
        String antes = Dados.ler(ficheiro(), "");
        t.ver("já lá estava", Chaves.existe(c, Chaves.GARMIN) && Dados.objeto(ficheiro()).optJSONObject("dias").length() > 0, antes.length() + " caracteres");
        t.ver("a ligação vem desligada", !Saude.ligada(c) && Saude.permitidas(c).isEmpty() && Dados.temLigacoes(c), estado());
        abrir();
        esperar(180, () -> js("typeof redesenhar === 'function' && document.getElementById('pagina').innerText.length > 200").equals("true"));
        esperar(60, () -> aFrente(c.getPackageName()));
        String pagina = js("document.getElementById('pagina').innerText").replaceAll("\\s+", " ");
        t.ver("abre sem perguntar nada", aFrente(c.getPackageName()) && !Registo.texto().contains("! página") && !pagina.contains("O que usas no pulso"), textos() + pagina.substring(0, Math.min(300, pagina.length())) + Registo.texto());
        android.view.View[] v = new android.view.View[1];
        t.runOnMainSync(() -> v[0] = Widget.vista(c, x.hoje).apply(c, new FrameLayout(c)));
        t.ver("o widget continua com a bateria", ((TextView) v[0].findViewById(R.id.nome_bateria)).getText().toString().equals("Bateria"), ((TextView) v[0].findViewById(R.id.bateria)).getText());
        long tempo = atualizar(rede);
        JSONObject dados = Dados.objeto(ficheiro());
        t.ver("continua a atualizar-se pelo Garmin", avisos().length() == 0 && !Saude.ligada(c) && !dados.has("apps") && dados.optJSONObject("dias").length() >= new JSONObject(antes).optJSONObject("dias").length(), avisos() + " em " + tempo + " ms");
        String r = Registo.relatorio(c);
        t.ver("o relatório não fala do que não usa", !r.contains("Saúde Connect: dados") && !r.contains("Pode ler"), r.split("\n")[2]);
    }

    // ---------- Android's own screens, with a finger ----------

    private static final String ANDROID = "com.android.healthconnect.controller";

    private AccessibilityNodeInfo raiz() {
        return t.getUiAutomation().getRootInActiveWindow();
    }

    private static void nos(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> l) {
        if (n == null) return;
        if (n.getText() != null && n.isVisibleToUser()) l.add(n);
        for (int i = 0; i < n.getChildCount(); i++) nos(n.getChild(i), l);
    }

    private String textos() {
        List<AccessibilityNodeInfo> l = new ArrayList<>();
        nos(raiz(), l);
        StringBuilder s = new StringBuilder(raiz() == null ? "sem janela" : raiz().getPackageName() + ": ");
        for (AccessibilityNodeInfo n : l) s.append(n.getText().toString().replace('\n', ' ')).append(n.isEnabled() ? " | " : " (apagado) | ");
        return s.toString();
    }

    private AccessibilityNodeInfo procurar(String texto) {
        List<AccessibilityNodeInfo> l = new ArrayList<>();
        nos(raiz(), l);
        for (AccessibilityNodeInfo n : l) if (n.getText().toString().matches("(?s)" + texto)) return n;
        return null;
    }

    /** Waits for that text on whatever is in front, scrolling down to look for it, and taps it. */
    private boolean tocar(String texto, int segundos) throws Exception {
        int voltas = 0;
        for (long fim = System.currentTimeMillis() + segundos * 1000L; System.currentTimeMillis() < fim; Thread.sleep(700)) {
            AccessibilityNodeInfo n = procurar(texto);
            if (n != null) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                t.comando("input tap " + r.centerX() + " " + r.centerY());
                Thread.sleep(1500);
                return true;
            }
            if (++voltas % 6 == 0 && raiz() != null && ANDROID.contentEquals(raiz().getPackageName())) t.comando("input swipe 340 1150 340 550 600");
        }
        return false;
    }

    private boolean esperar(int segundos, Condicao c) throws Exception {
        for (long fim = System.currentTimeMillis() + segundos * 1000L; System.currentTimeMillis() < fim; Thread.sleep(500)) if (c.certa()) return true;
        return c.certa();
    }

    private boolean aFrente(String pacote) {
        AccessibilityNodeInfo r = raiz();
        return r != null && r.getPackageName() != null && pacote.contentEquals(r.getPackageName());
    }

    private String js(String codigo) throws Exception {
        return t.js((WebView) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0), codigo);
    }

    private void foto(String nome) throws Exception {
        Bitmap b = t.getUiAutomation().takeScreenshot();
        if (b == null) return;
        try (FileOutputStream f = new FileOutputStream(new File(c.getExternalFilesDir(null), "saude-" + nome + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }

    /** Opens the app as new, with the answers the page gets kept to be looked at. */
    private void comoNova() throws Exception {
        NoTelemovel.limpar(c);
        abrir();
        esperar(180, () -> js("typeof redesenhar === 'function' && document.getElementById('pagina').innerText.length > 20").equals("true"));
        js("window.respostas = []; (f => { window.saudeRespondeu = s => { respostas.push(s); if (f) f(s); }; })(window.saudeRespondeu); 1");
    }

    private void carregar(String botao) throws Exception {
        String r = js("(b => { if (b) b.click(); return !!b; })([...document.querySelectorAll('#pagina button')].find(b => b.textContent === '" + botao + "'))");
        t.ver("botão " + botao, r.equals("true"), r.equals("true") ? "" : js("document.getElementById('pagina').innerText"));
    }

    /** The page asks and Android's screen comes to the front. The first time ever, it shows what Health Connect is before anything else. */
    private boolean pedir() throws Exception {
        if (js("pilha.length").equals("0")) js("abrir('marca'); 1");
        carregar(js("respostas.at(-1) === false").equals("true") ? "Tentar outra vez" : "Ligar");
        boolean veio = esperar(60, () -> aFrente(ANDROID));
        Thread.sleep(2500);
        if (procurar("Get started|Começar") != null) {
            foto("apresentacao");
            t.ver("primeiro o Android explica o que é", true, textos());
            tocar("Get started|Começar", 20);
            Thread.sleep(2500);
        }
        return veio;
    }

    private void lido(String oque) throws Exception {
        boolean ligou = esperar(60, () -> Saude.ligada(c) && aFrente(c.getPackageName()));
        long antes = System.currentTimeMillis();
        boolean leu = esperar(900, () -> Dados.objeto(new File(c.getFilesDir(), Dados.ESTADO)).optLong("quando") > 0);
        t.ver(oque + " e lê sozinha", ligou && leu && avisos().length() == 0 && Dados.objeto(ficheiro()).optJSONObject("dias").length() > 20, avisos() + " " + estado() + ", " + (System.currentTimeMillis() - antes) + " ms");
        long primeira = Dados.objeto(new File(c.getFilesDir(), Dados.ESTADO)).optLong("quando");
        esperar(300, () -> js("!!ocupado").equals("false"));
        t.ver("quando a página acaba, os dados são da primeira leitura", true, "mais " + (Dados.objeto(new File(c.getFilesDir(), Dados.ESTADO)).optLong("quando") - primeira) + " ms; " + js("document.getElementById('pagina').innerText").replaceAll("\\s+", " "));
        Thread.sleep(2500);
        t.ver("a página soube", js("respostas.at(-1)").equals("true") && !Registo.texto().contains("! página"), js("respostas.join(' ')") + ", " + Registo.texto());
    }

    /** Newer phones ask on a second screen about the data from before the last 30 days and about reading with the app closed. */
    private boolean maisDuas(boolean sim) throws Exception {
        String antigos = ".*([Pp]ast data|antigos|passados).*", fundo = ".*(background|segundo plano).*";
        if (!esperar(40, () -> procurar(antigos) != null || procurar(fundo) != null)) return false;
        Thread.sleep(1500);
        foto("mais-duas");
        t.ver("o segundo ecrã", true, textos());
        if (!sim) return tocar("Don.t allow|Não permitir", 30);
        List<AccessibilityNodeInfo> l = new ArrayList<>();
        interruptores(raiz(), l);
        for (AccessibilityNodeInfo n : l) if (!n.isChecked()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            t.comando("input tap " + r.centerX() + " " + r.centerY());
            Thread.sleep(1500);
        }
        foto("mais-duas-ligadas");
        tocar("Allow|Permitir", 30);
        return esperar(30, () -> Saude.pode(c, Saude.HISTORICO) && Saude.pode(c, Saude.FUNDO));
    }

    private static void interruptores(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> l) {
        if (n == null) return;
        if (n.isCheckable()) l.add(n);
        for (int i = 0; i < n.getChildCount(); i++) interruptores(n.getChild(i), l);
    }

    /** The band's app asks to write, and is allowed with a finger. */
    private void marca() throws Exception {
        c.startActivity(new Intent().setClassName("app.treinos.test", "app.treinos.PulseiraFalsa").putExtra("caso", "pede").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        esperar(60, () -> aFrente(ANDROID));
        Thread.sleep(2500);
        if (tocar("Get started|Começar", 5)) Thread.sleep(2500);
        t.ver("a marca pede para escrever", tocar("Allow all|Permitir tudo", 40) && tocar("Allow|Permitir", 40), textos());
        t.ver("e fica com autorização", esperar(30, () -> c.getPackageManager().checkPermission("android.permission.health.WRITE_STEPS", "app.treinos.test") == PackageManager.PERMISSION_GRANTED), "");
    }

    /** Installed from a file and not from the Play Store: this is the way everybody goes through. */
    private void permitir() throws Exception {
        comoNova();
        t.ver("abre o ecrã do Android", pedir(), textos());
        foto("pedido");
        t.ver("permitir tudo", tocar("Allow all|Permitir tudo", 40), textos());
        foto("tudo");
        t.ver("aceitar", tocar("Allow|Permitir", 40), textos());
        if (!primeira()) {
            t.ver("os mais antigos e com a app fechada", maisDuas(true), Saude.pode(c, Saude.HISTORICO) + " " + Saude.pode(c, Saude.FUNDO) + " " + textos());
        }
        lido("com tudo permitido liga");
        t.ver("ficou tudo autorizado", Saude.permitidas(c).size() == Saude.PARTES.length, Saude.permitidas(c));
        TreeSet<String> dias = new TreeSet<>();
        for (Iterator<String> i = Dados.objeto(ficheiro()).optJSONObject("dias").keys(); i.hasNext(); ) dias.add(i.next());
        t.ver("até onde deixa ler", true, dias.size() + " dias, desde " + dias.first() + ": " + Dados.objeto(ficheiro()).optJSONObject("dias").opt(dias.first()));
        foto("ligada");
        comparar(new TreeSet<>());
    }

    private void alguns() throws Exception {
        comoNova();
        pedir();
        t.ver("escolhe só dois", tocar("Sleep|Sono", 40) && tocar("Steps|Passos", 40), textos());
        foto("alguns");
        t.ver("aceitar", tocar("Allow|Permitir", 40), textos());
        if (!primeira()) t.ver("recusar os mais antigos e a app fechada", maisDuas(false), textos());
        lido("só com o sono e os passos liga");
        t.ver("ficou só isso", Saude.permitidas(c).toString().equals("[SLEEP, STEPS]"), Saude.permitidas(c));
        maisAntigo();
    }

    /** Without permission for older data, Android starts in the middle of a day. That one must not show up. */
    private void maisAntigo() throws Exception {
        JSONObject dias = Dados.objeto(ficheiro()).optJSONObject("dias");
        TreeSet<String> nomes = new TreeSet<>();
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) nomes.add(i.next());
        int k = (int) java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(nomes.first()), x.hoje);
        Double app = J.num(dias.optJSONObject(nomes.first()), 0, "passos"), certo = null;
        for (Campo campo : campos()) if (campo.nome.equals("passos")) certo = campo.valor.de(k);
        t.ver("o dia mais antigo está inteiro", app != null && certo != null && Math.abs(app - certo) <= 1, "há " + k + " dias, " + nomes.size() + " dias, passos " + app + ", deviam ser " + certo + ", sono " + dias.optJSONObject(nomes.first()).opt("sono"));
    }

    private void recusar() throws Exception {
        comoNova();
        for (int vez = 1; vez <= 2; vez++) {
            int antes = vez;
            t.ver("pede pela " + vez + ".ª vez", pedir(), textos());
            t.ver("recusar", tocar("Don.t allow|Não permitir|Cancel|Cancelar", 40), textos());
            t.ver("a página sabe que não", esperar(30, () -> aFrente(c.getPackageName()) && js("respostas.length").equals(String.valueOf(antes))) && js("respostas.at(-1)").equals("false") && !Saude.ligada(c) && !ficheiro().exists(), js("respostas.join(' ')") + " " + estado());
        }
        carregar("Tentar outra vez");
        boolean ecra = esperar(12, () -> aFrente(ANDROID));
        t.ver("pela 3.ª vez", true, (ecra ? "ainda pergunta: " + textos() : "o Android responde sozinho") + ", respostas " + (ecra ? "" : js("respostas.join(' ')")));
        if (ecra) {
            tocar("Don.t allow|Não permitir|Cancel|Cancelar", 40);
            esperar(30, () -> aFrente(c.getPackageName()));
        }
        // What the app says in a small message over Android's screen, when that screen is not the one with its own permissions.
        List<String> recados = java.util.Collections.synchronizedList(new ArrayList<>());
        t.getUiAutomation().setOnAccessibilityEventListener(e -> {
            if (e.getEventType() == android.view.accessibility.AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && String.valueOf(e.getClassName()).contains("Toast")) recados.add(e.getPackageName() + ": " + e.getText());
        });
        carregar("Abrir as autorizações");
        t.ver("as autorizações do Android", esperar(60, () -> aFrente(ANDROID)), textos());
        Thread.sleep(1000);
        foto("autorizacoes-recado");
        Thread.sleep(2500);
        t.getUiAutomation().setOnAccessibilityEventListener(null);
        t.ver("diz o que fazer só quando é preciso", primeira() ? recados.isEmpty() : recados.size() == 1 && recados.get(0).contains("Upryse"), recados + " sobre " + textos());
        foto("autorizacoes");
        if (tocar("Get started|Começar", 5)) Thread.sleep(2500);
        if (procurar("Allow all|Permitir tudo") == null) { // newer versions only let the app open the first screen of Health Connect
            t.ver("pelo ecrã principal", tocar("App permissions|Permissões das apps", 40), textos());
            Thread.sleep(2500);
            t.ver("a app na lista", tocar("Upryse", 40), textos());
            Thread.sleep(2500);
        }
        t.ver("permitir lá", tocar("Allow all|Permitir tudo", 40), textos());
        Thread.sleep(2000);
        foto("autorizacoes-tudo");
        for (int i = 0; i < 7 && !aFrente(c.getPackageName()); i++) {
            t.comando("input keyevent KEYCODE_BACK");
            Thread.sleep(2500);
        }
        lido("ao voltar liga");
    }

    /** The link on the permission screen, which Android takes from the app. */
    private void privacidade() throws Exception {
        comoNova();
        pedir();
        AccessibilityNodeInfo n = null;
        for (int i = 0; i < 20 && n == null; i++) {
            n = procurar(".*(privacy policy|política de privacidade).*");
            if (n == null) Thread.sleep(700);
        }
        ClickableSpan[] l = n != null && n.getText() instanceof Spanned s ? s.getSpans(0, s.length(), ClickableSpan.class) : new ClickableSpan[0];
        t.ver("a ligação para a privacidade", l.length == 1, n == null ? textos() : n.getText());
        if (l.length > 0) l[0].onClick(new android.view.View(c));
        t.ver("abre o ecrã da app", esperar(40, () -> aFrente(c.getPackageName()) && textos().contains("O que a app faz com estes dados")), textos());
        Thread.sleep(1500);
        foto("privacidade");
        t.comando("input keyevent KEYCODE_BACK");
        t.ver("e volta à pergunta", esperar(40, () -> aFrente(ANDROID)), textos());
        tocar("Don.t allow|Não permitir|Cancel|Cancelar", 40);
    }

    private interface Valor {
        Double de(int k);
    }

    private static final class Campo {
        final String nome;
        final double folga;
        final Valor valor;

        Campo(String nome, double folga, Valor valor) {
            this.nome = nome;
            this.folga = folga;
            this.valor = valor;
        }
    }

    private List<Campo> campos() {
        List<Campo> l = new ArrayList<>();
        l.add(new Campo("sono", .006, k -> horas(dormiu(k))));
        l.add(new Campo("acordado", .006, k -> k == Inventados.SEM_FASES ? null : horas(x.levantou(k) - x.deitou(k) - dormiu(k))));
        l.add(new Campo("profundo", .006, k -> k == Inventados.SEM_FASES ? null : (Double) (k == Inventados.PARTIDA ? 1 : 1.5)));
        l.add(new Campo("rem", .006, k -> k == Inventados.SEM_FASES ? null : (Double) (k == Inventados.PARTIDA ? .5 : 1.5)));
        l.add(new Campo("leve", .011, k -> k == Inventados.SEM_FASES ? null : (Double) (horas(dormiu(k)) - (k == Inventados.PARTIDA ? 1.5 : 3))));
        l.add(new Campo("deitou", 0, k -> (Double) (10. * (k % 4) - 60)));
        l.add(new Campo("levantou", 0, k -> (Double) (420. + 10 * (k % 3))));
        l.add(new Campo("sono_acordou", 0, k -> k == Inventados.SEM_FASES ? null : (Double) 1.));
        l.add(new Campo("sono_fc", 1, this::fcADormir));
        l.add(new Campo("sono_resp", .06, k -> k < 6 ? (Double) 14.5 : null));
        l.add(new Campo("sono_spo2", 0, k -> k < 6 ? (Double) 96. : null));
        l.add(new Campo("hrv", 0, k -> x.comHrv(k) ? (Double) (40. + k % 7) : null));
        l.add(new Campo("fc_min", 0, k -> (double) x.calma(k)));
        l.add(new Campo("fc_max", 0, k -> (Double) (x.corrida(k) ? 150. : x.forca(k) ? 130. : 82. + k % 9)));
        l.add(new Campo("fc_repouso", 0, k -> (double) x.calma(k)));
        l.add(new Campo("vo2", .06, k -> k == 4 ? (Double) 44.3 : k == 1 ? (Double) 44.8 : null));
        l.add(new Campo("passos", 0, k -> (double) x.passosDoDia(k, ate(k))));
        l.add(new Campo("metros", 1, k -> (Double) ((x.passosDoDia(k, ate(k)) - (x.corrida(k) ? Inventados.PASSOS_CORRIDA : 0)) * .7 + (x.corrida(k) ? Inventados.METROS_CORRIDA : 0))));
        l.add(new Campo("andares", 0, k -> (Double) (5. + k % 3)));
        l.add(new Campo("calorias", 60, k -> (Double) (90. * ate(k) + (x.corrida(k) ? Inventados.KCAL_CORRIDA - 60 : 0)))); // where the band says nothing Android puts what a body burns at rest
        l.add(new Campo("calorias_ativas", 1, k -> {
            double n = x.corrida(k) ? Inventados.KCAL_CORRIDA - 40 : 0;
            for (int h = 0; h < ate(k); h++) if (x.passos(k, h) > 0) n += 20;
            return n;
        }));
        l.add(new Campo("peso", .051, x::peso));
        return l;
    }

    /** Whole hours already gone by on that day. */
    private int ate(int k) {
        return k > 0 ? 24 : (int) ((System.currentTimeMillis() - x.as(0, 0, 0)) / Inventados.HORA);
    }

    private long dormiu(int k) {
        return x.levantou(k) - x.deitou(k) - (k == Inventados.SEM_FASES ? 0 : (k == Inventados.PARTIDA ? 40 : 10) * Inventados.MIN);
    }

    private static Double horas(long ms) {
        return ms / (double) Inventados.HORA;
    }

    /** Only the half hours that fit whole in the night. */
    private Double fcADormir(int k) {
        double soma = 0;
        int n = 0;
        for (long de = x.as(k + 1, 22, 0); de < x.as(k, 9, 0); de += 30 * Inventados.MIN) if (de >= x.deitou(k) && de + 30 * Inventados.MIN <= x.levantou(k)) for (int m = 0; m < 30; m += 2) {
            soma += x.bpm(de < x.as(k, 0, 0) ? k + 1 : k, de + m * Inventados.MIN);
            n++;
        }
        return soma / n;
    }

    // ---------- Help ----------

    private File ficheiro() {
        return new File(c.getFilesDir(), Dados.GARMIN);
    }

    private JSONArray avisos() throws Exception {
        return new JSONObject(Dados.paraEcra(c)).optJSONArray("avisos");
    }

    private String estado() {
        return String.valueOf(Saude.estado(c, Dados.objeto(ficheiro())));
    }

    private long atualizar(Rede rede) throws Exception {
        StringBuilder passos = new StringBuilder();
        long antes = System.currentTimeMillis();
        long[] ultimo = {antes};
        Consumer<String> diz = s -> {
            passos.append(passos.length() == 0 ? "" : ultimo(ultimo) + "; ").append(s).append(' ');
        };
        Dados.atualizar(c, rede, diz);
        t.ver("tempos", true, passos + "" + ultimo(ultimo) + " ms");
        return System.currentTimeMillis() - antes;
    }

    private static long ultimo(long[] quando) {
        long antes = quando[0];
        quando[0] = System.currentTimeMillis();
        return quando[0] - antes;
    }

    private void abrir() throws Exception {
        a = t.startActivitySync(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        for (int i = 0; i < 60 && !a.hasWindowFocus(); i++) Thread.sleep(500); // until then Android does not count it as open
    }
}
