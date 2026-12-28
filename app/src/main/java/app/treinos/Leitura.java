package app.treinos;

import android.annotation.TargetApi;
import android.content.Context;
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
import android.health.connect.TimeRangeFilter;
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord;
import android.health.connect.datatypes.AggregationType;
import android.health.connect.datatypes.DataOrigin;
import android.health.connect.datatypes.DistanceRecord;
import android.health.connect.datatypes.ElevationGainedRecord;
import android.health.connect.datatypes.ExerciseSegment;
import android.health.connect.datatypes.ExerciseSegmentType;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.FloorsClimbedRecord;
import android.health.connect.datatypes.HeartRateRecord;
import android.health.connect.datatypes.HeartRateVariabilityRmssdRecord;
import android.health.connect.datatypes.InstantRecord;
import android.health.connect.datatypes.IntervalRecord;
import android.health.connect.datatypes.OxygenSaturationRecord;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.RespiratoryRateRecord;
import android.health.connect.datatypes.RestingHeartRateRecord;
import android.health.connect.datatypes.SleepSessionRecord;
import android.health.connect.datatypes.StepsRecord;
import android.health.connect.datatypes.TotalCaloriesBurnedRecord;
import android.health.connect.datatypes.Vo2MaxRecord;
import android.health.connect.datatypes.WeightRecord;
import android.health.connect.datatypes.units.Energy;
import android.health.connect.datatypes.units.Length;
import android.health.connect.datatypes.units.Mass;
import android.os.OutcomeReceiver;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reads Health Connect and hands it to Pulseira. Only for Android 14 or later: the classes it uses do not exist before that. Never writes there. */
@TargetApi(34)
final class Leitura {
    private static final int DIAS_INICIAIS = 365, SEM_HISTORICO = 45, DIAS_A_REPETIR = 7;
    private static final int FORMATO = 1; // goes up when new fields are stored: reads everything again once
    private static final int CALORIAS_MAXIMAS = 15_000; // in a day, and that is already the hardest day of a Tour de France rider
    private static final int PAGINA = 1000, TREINOS = 250; // Android limits how many times an app may ask in a quarter of an hour
    private static final long DIA = 24 * 3600_000L, HORA = 3600_000L, MEIA_HORA = 1800_000L, ENTRE_BATIMENTOS = 5_000;
    private static final Executor JA = Runnable::run;

    /** The app was closed halfway and Android stopped answering. Nothing is wrong: it goes on when it is opened again. */
    static final class Fechada extends IOException {
        Fechada() {
            super("a app já não está aberta");
        }
    }

    private interface Pedido<T> {
        void fazer(OutcomeReceiver<T, HealthConnectException> resposta);
    }

    private interface Area {
        void ler() throws IOException;
    }

    private final Context c;
    private final HealthConnectManager saude;
    private final ZoneId zona = ZoneId.systemDefault();
    private final long agora = System.currentTimeMillis();
    private final Map<String, Set<String>> apps = new TreeMap<>(); // which app gave what
    private long semAcesso = Long.MIN_VALUE; // whatever ends before this is further back than Android lets the app read

    Leitura(Context c) {
        this.c = c;
        this.saude = c.getSystemService(HealthConnectManager.class);
    }

    // ---------- Everything ----------

    /** Adds the new data to what is already there, as Garmin.atualizar does. Returns what to tell the person, for Lingua.ler. */
    List<JSONArray> atualizar(JSONObject dados, LocalDate hoje, Consumer<String> progresso) throws IOException {
        List<String> permitidas = Saude.permitidas(c);
        if (permitidas.isEmpty()) return List.of(Lingua.guardada("O Android já não deixa ler os dados da tua pulseira. Volta a permitir nas Definições."));
        if (Saude.pode(c, Saude.HISTORICO)) permitidas.add(Saude.HISTORICO);
        for (String n : new String[] {"dias", "atividades"}) if (dados.optJSONObject(n) == null) J.por(dados, n, new JSONObject());
        JSONObject dias = dados.optJSONObject("dias");
        String ate = J.texto(dados, "ate");
        // Whatever was allowed only now has not been read further back.
        boolean seguida = ate != null && dados.optInt("formato") == FORMATO && tem(dados.optJSONArray("lidas"), permitidas);
        // Something may always fail on this phone. That is no reason to read everything again each time the app is opened.
        boolean curta = !seguida && Math.abs(agora - dados.optLong("falhou")) < HORA && tem(dados.optJSONArray("tentadas"), permitidas);
        LocalDate inicio = hoje.minusDays(permitidas.contains(Saude.HISTORICO) ? DIAS_INICIAIS : SEM_HISTORICO);
        if (seguida && LocalDate.parse(ate).minusDays(DIAS_A_REPETIR).isAfter(inicio)) inicio = LocalDate.parse(ate).minusDays(DIAS_A_REPETIR);
        if (curta) inicio = hoje.minusDays(DIAS_A_REPETIR);
        LocalDate de = inicio, vespera = inicio.minusDays(1);
        // A night starts the day before, so the reading does too. That day only comes in part: afterwards it goes back to what it was.
        JSONObject era = dias.optJSONObject(vespera.toString()), guardada = era == null ? null : new JSONObject();
        for (Iterator<String> i = era == null ? Collections.emptyIterator() : era.keys(); i.hasNext(); ) {
            String campo = i.next();
            J.por(guardada, campo, era.opt(campo));
        }
        TreeMap<LocalDate, Pulseira.Noite> noites = new TreeMap<>();
        String[] nomes = {Lingua.n("o resumo diário"), Lingua.n("o sono"), Lingua.n("a frequência cardíaca"), Lingua.n("a HRV"), Lingua.n("as atividades"), Lingua.n("o VO2 máx.")};
        Area[] areas = {() -> totais(dias, de, hoje), () -> sono(dias, vespera, noites), () -> coracao(dias, vespera, hoje, noites), () -> hrv(dias, vespera, noites), () -> atividades(dados, de), () -> vo2(dias, de)};
        JSONArray falhas = new JSONArray();
        try {
            for (int i = 0; i < areas.length; i++) {
                progresso.accept(Lingua.t("A ler {0}…", Lingua.t(nomes[i])));
                try {
                    areas[i].ler();
                } catch (IOException | RuntimeException | LinkageError erro) {
                    if (erro instanceof Fechada || !Saude.podeLer(c)) throw new Fechada();
                    Registo.erro("Saúde Connect, {0}", erro, Lingua.t(nomes[i]) + (erro instanceof HealthConnectException e ? " (" + e.getErrorCode() + ")" : ""));
                    falhas.put(nomes[i]);
                }
            }
        } finally {
            if (guardada == null) dias.remove(vespera.toString());
            else J.por(dias, vespera.toString(), guardada);
        }
        // Without permission for older data, Android starts 30 days before the person allowed it, and that day comes cut in half.
        if (!seguida && !curta && !permitidas.contains(Saude.HISTORICO)) Pulseira.semMeioDia(dias, de, hoje);
        Pulseira.semInventadas(dias);
        Pulseira.repouso(dias);
        if (!apps.isEmpty()) J.por(dados, "apps", quemDeu());
        if (falhas.length() == 0 && curta) return List.of(); // the days further back are still missing
        if (falhas.length() == 0) {
            J.por(dados, "ate", hoje.toString());
            J.por(dados, "formato", FORMATO);
            J.por(dados, "lidas", new JSONArray(permitidas));
            return List.of();
        }
        if (!curta) {
            J.por(dados, "falhou", agora);
            J.por(dados, "tentadas", new JSONArray(permitidas));
        }
        return List.of(falhas.length() == areas.length ? Lingua.guardada("Não consegui ler os dados da Saúde Connect. Tenta mais tarde.") : Lingua.guardada("Não consegui ler {0} da Saúde Connect.", falhas));
    }

    private static boolean tem(JSONArray l, List<String> todas) {
        Set<String> s = new HashSet<>();
        for (int i = 0; l != null && i < l.length(); i++) s.add(l.optString(i));
        return s.containsAll(todas);
    }

    private void totais(JSONObject dias, LocalDate inicio, LocalDate hoje) throws IOException {
        Map<String, AggregationType<?>> tipos = new TreeMap<>();
        if (pode("STEPS")) tipos.put("passos", StepsRecord.STEPS_COUNT_TOTAL);
        if (pode("DISTANCE")) tipos.put("metros", DistanceRecord.DISTANCE_TOTAL);
        if (pode("FLOORS_CLIMBED")) tipos.put("andares", FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL);
        if (pode("TOTAL_CALORIES_BURNED")) tipos.put("calorias", TotalCaloriesBurnedRecord.ENERGY_TOTAL);
        if (pode("ACTIVE_CALORIES_BURNED")) tipos.put("calorias_ativas", ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL);
        if (pode("RESTING_HEART_RATE")) tipos.put("fcr_marca", RestingHeartRateRecord.BPM_AVG);
        if (pode("WEIGHT")) tipos.put("peso", WeightRecord.WEIGHT_AVG);
        if (tipos.isEmpty()) return;
        for (LocalDate a = inicio; !a.isAfter(hoje); a = a.plusDays(90)) {
            // Up to now and not to the end of the day: Android estimates the calories at rest for the whole time asked for.
            LocalDateTime de = a.atStartOfDay(), fim = a.plusDays(90).isAfter(hoje) ? LocalDateTime.now() : a.plusDays(90).atStartOfDay();
            if (!fim.isAfter(de)) continue;
            AggregateRecordsRequest<Object> pedido = soma(new LocalTimeRangeFilter.Builder().setStartTime(de).setEndTime(fim).build(), null, tipos.values());
            quemDeu(pedido, "totais");
            for (AggregateRecordsGroupedByPeriodResponse<Object> g : esperar((OutcomeReceiver<List<AggregateRecordsGroupedByPeriodResponse<Object>>, HealthConnectException> r) -> saude.aggregateGroupByPeriod(pedido, Period.ofDays(1), JA, r))) {
                JSONObject valores = new JSONObject();
                tipos.forEach((campo, tipo) -> {
                    Double v = g.getZoneOffset(deTudo(tipo)) == null ? null : numero(g.get(deTudo(tipo))); // no time zone, no data
                    if (v != null) J.por(valores, campo, J.arredondar(v, campo.equals("peso") ? 1 : 0));
                });
                // Android makes up the calories at rest, even for days without a band, and the first Android 14 sometimes makes them a thousand times too many.
                Double calorias = J.num(valores, 0, "calorias");
                if (calorias != null && (Pulseira.semPulseira(valores) || calorias > CALORIAS_MAXIMAS)) valores.remove("calorias");
                if (valores.length() == 0) continue;
                JSONObject d = Pulseira.dia(dias, g.getStartTime().toLocalDate());
                for (Iterator<String> i = valores.keys(); i.hasNext(); ) {
                    String campo = i.next();
                    J.por(d, campo, valores.opt(campo));
                }
            }
        }
    }

    private void sono(JSONObject dias, LocalDate inicio, TreeMap<LocalDate, Pulseira.Noite> noites) throws IOException {
        if (!pode("SLEEP")) return;
        noites.putAll(Pulseira.noites(sessoes(zero(inicio.minusDays(1)), agora)));
        for (Pulseira.Noite n : noites.values()) for (Pulseira.Sono s : n.partes) deu(s.app, "sono");
        Pulseira.dormir(dias, noites);
        long recente = Math.max(zero(inicio), agora - 60 * DIA); // these two may come once a minute
        if (pode("RESPIRATORY_RATE")) Pulseira.aDormir(dias, "sono_resp", leituras(RespiratoryRateRecord.class, RespiratoryRateRecord::getRate, recente), 4, 60, 1, false, noites, zona);
        if (pode("OXYGEN_SATURATION")) Pulseira.aDormir(dias, "sono_spo2", leituras(OxygenSaturationRecord.class, r -> r.getPercentage().getValue(), recente), 50, 100, 0, false, noites, zona);
    }

    /** Added up here and not by Health Connect: the first one of Android 14 puts everything a record holds in the half hour where the record starts, and a record may hold a whole day. */
    private void coracao(JSONObject dias, LocalDate inicio, LocalDate hoje, TreeMap<LocalDate, Pulseira.Noite> noites) throws IOException {
        if (!pode("HEART_RATE")) return;
        TreeMap<Long, double[]> blocos = new TreeMap<>(); // sum, lowest, highest and how many
        LocalDate primeiro = inicio.isBefore(hoje.minusDays(SEM_HISTORICO)) ? hoje.minusDays(SEM_HISTORICO) : inicio; // a whole year of readings would take too long
        long desde = zero(primeiro);
        // Day by day, forgetting each one: some bands have a reading per second. The day before may have a record that goes past midnight.
        for (LocalDate a = hoje; !a.isBefore(primeiro.minusDays(1)); a = a.minusDays(1)) {
            long meiaNoite = zero(a), fim = zero(a.plusDays(1));
            for (HeartRateRecord r : registos(HeartRateRecord.class, meiaNoite, Math.min(agora, fim), 40)) {
                if (comeca(r) < meiaNoite || comeca(r) >= fim) continue; // Android also gives the one that starts right at the end, and that one belongs to the next day
                deu(app(r), "fc");
                for (HeartRateRecord.HeartRateSample x : r.getSamples()) {
                    long t = x.getTime().toEpochMilli(), bpm = x.getBeatsPerMinute();
                    if (t < desde || bpm < 20 || bpm > 250) continue;
                    double[] b = blocos.computeIfAbsent(Math.floorDiv(t, MEIA_HORA) * MEIA_HORA, q -> new double[] {0, Double.MAX_VALUE, 0, 0});
                    b[0] += bpm;
                    b[1] = Math.min(b[1], bpm);
                    b[2] = Math.max(b[2], bpm);
                    b[3]++;
                }
            }
        }
        List<Pulseira.Meia> meias = new ArrayList<>();
        blocos.forEach((de, b) -> meias.add(new Pulseira.Meia(de, b[0] / b[3], b[1], b[2], (long) b[3])));
        Pulseira.coracao(dias, meias, noites, zona);
    }

    private void hrv(JSONObject dias, LocalDate inicio, TreeMap<LocalDate, Pulseira.Noite> noites) throws IOException {
        if (pode("HEART_RATE_VARIABILITY")) Pulseira.aDormir(dias, "hrv", leituras(HeartRateVariabilityRmssdRecord.class, HeartRateVariabilityRmssdRecord::getHeartRateVariabilityMillis, zero(inicio.minusDays(1))), 1, 300, 0, true, noites, zona);
    }

    private void vo2(JSONObject dias, LocalDate inicio) throws IOException {
        if (!pode("VO2_MAX")) return;
        porDia(dias, "vo2", leituras(Vo2MaxRecord.class, Vo2MaxRecord::getVo2MillilitersPerMinuteKilogram, zero(inicio)), 10, 100);
    }

    /** One value a day: the last one. */
    private void porDia(JSONObject dias, String campo, List<double[]> l, double minimo, double maximo) {
        l.sort((a, b) -> Double.compare(a[0], b[0]));
        for (double[] x : l) if (x[1] >= minimo && x[1] <= maximo) J.por(Pulseira.dia(dias, Instant.ofEpochMilli((long) x[0]).atZone(zona).toLocalDate()), campo, J.arredondar(x[1], 1));
    }

    private void atividades(JSONObject dados, LocalDate inicio) throws IOException {
        if (!pode("EXERCISE")) return;
        List<Pulseira.Treino> todos = new ArrayList<>();
        for (ExerciseSessionRecord r : registos(ExerciseSessionRecord.class, zero(inicio), agora, 5)) {
            Pulseira.Treino t = new Pulseira.Treino(app(r), r.getTitle() == null ? null : r.getTitle().toString(), r.getStartTime().toEpochMilli(), r.getEndTime().toEpochMilli(), fuso(r.getStartZoneOffset(), r.getStartTime()), r.getExerciseType());
            for (ExerciseSegment s : r.getSegments()) if (s.getSegmentType() == ExerciseSegmentType.EXERCISE_SEGMENT_TYPE_PAUSE) t.pausa += s.getEndTime().toEpochMilli() - s.getStartTime().toEpochMilli();
            deu(t.app, "treinos");
            todos.add(t);
        }
        List<Pulseira.Treino> l = Pulseira.semRepetidos(todos);
        if (l.size() > TREINOS) l = l.subList(l.size() - TREINOS, l.size());
        double maxima = Math.max(Pulseira.FC_MAXIMA, J.ou0(J.num(dados, 0, "fc_maxima")));
        for (Pulseira.Treino t : l) {
            pormenores(t);
            maxima = Math.max(maxima, Math.min(230, Pulseira.maisAlta(t.fc)));
        }
        JSONObject guardadas = dados.optJSONObject("atividades");
        File pasta = new File(c.getFilesDir(), Dados.FORCA);
        if (!pasta.isDirectory() && !pasta.mkdirs()) throw new IOException("sem espaço");
        List<String> antigas = new ArrayList<>();
        for (Iterator<String> i = guardadas.keys(); i.hasNext(); ) {
            String id = i.next();
            if (Long.parseLong(id) * 1000 >= zero(inicio)) antigas.add(id); // one corrected or deleted in the band's app does not stay here
        }
        for (String id : antigas) guardadas.remove(id);
        J.por(dados, "fc_maxima", J.arredondar(maxima, 0));
        J.por(dados, "limites", Pulseira.limites(maxima));
        for (Pulseira.Treino t : l) {
            J.por(guardadas, t.id(), Pulseira.atividade(t, dados.optJSONArray("limites")));
            if (!t.forca() || t.fc.length == 0) continue;
            Forca.Atividade a = new Forca.Atividade();
            a.inicio = t.de;
            a.fc = t.fc;
            Dados.escrever(new File(pasta, t.id() + ".json"), Forca.paraJson(a).toString());
            antigas.remove(t.id());
        }
        for (String id : antigas) {
            File f = new File(pasta, id + ".json");
            if (f.exists() && !f.delete()) android.util.Log.w("Treinos", "não apaguei " + f.getName());
        }
    }

    /** The heart rate, the distance and the calories of a workout are kept apart from it. */
    private void pormenores(Pulseira.Treino t) throws IOException {
        if (pode("HEART_RATE")) {
            List<long[]> fc = new ArrayList<>();
            for (double[] x : Pulseira.principal(batimentos(t.de, t.ate + 1))) if (fc.isEmpty() || x[0] - fc.get(fc.size() - 1)[0] >= ENTRE_BATIMENTOS) fc.add(new long[] {(long) x[0], Math.round(x[1])});
            t.fc = fc.toArray(new long[0][]);
        }
        List<AggregationType<?>> tipos = new ArrayList<>();
        if (t.anda() && pode("DISTANCE")) tipos.add(DistanceRecord.DISTANCE_TOTAL);
        if (t.anda() && pode("ELEVATION_GAINED")) tipos.add(ElevationGainedRecord.ELEVATION_GAINED_TOTAL);
        if (pode("TOTAL_CALORIES_BURNED")) tipos.add(TotalCaloriesBurnedRecord.ENERGY_TOTAL);
        if (pode("ACTIVE_CALORIES_BURNED")) tipos.add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL);
        if (tipos.isEmpty()) return;
        AggregateRecordsRequest<Object> pedido = soma(entre(t.de, t.ate), t.app, tipos);
        AggregateRecordsResponse<Object> r = esperar(q -> saude.aggregate(pedido, JA, q));
        if (tipos.contains(DistanceRecord.DISTANCE_TOTAL)) t.metros = numero(r.get(deTudo(DistanceRecord.DISTANCE_TOTAL)));
        if (tipos.contains(ElevationGainedRecord.ELEVATION_GAINED_TOTAL)) t.subida = numero(r.get(deTudo(ElevationGainedRecord.ELEVATION_GAINED_TOTAL)));
        for (AggregationType<?> tipo : List.of(TotalCaloriesBurnedRecord.ENERGY_TOTAL, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL))
            if (t.calorias == null && tipos.contains(tipo) && !r.getDataOrigins(deTudo(tipo)).isEmpty()) t.calorias = numero(r.get(deTudo(tipo)));
    }

    // ---------- One day ----------

    /** The day in detail, in the same format as Garmin.curvas. */
    JSONObject curvas(LocalDate dia) throws IOException {
        long de = zero(dia), ate = Math.min(agora, zero(dia.plusDays(1)));
        JSONArray fc = pode("HEART_RATE") ? Pulseira.curva(Pulseira.principal(batimentos(de, ate)), dia, 2, 20, 250, zona) : new JSONArray(), hrv = new JSONArray();
        Pulseira.Noite n = pode("HEART_RATE_VARIABILITY") ? noite(dia) : null;
        if (n != null) hrv = Pulseira.curva(leituras(HeartRateVariabilityRmssdRecord.class, HeartRateVariabilityRmssdRecord::getHeartRateVariabilityMillis, n.de(), n.ate()), dia, 5, 1, 300, zona);
        return J.obj("dia", dia.toString(), "lida", agora, "fc", fc, "hrv", hrv, "bateria", new JSONArray(), "eventos", new JSONArray());
    }

    /** Sleep stages and steps by the hour, in the same format as what comes with the Garmin account. */
    JSONObject fases(LocalDate dia) throws IOException {
        JSONArray andar = new JSONArray();
        long de = zero(dia), ate = Math.min(agora, zero(dia.plusDays(1)));
        if (pode("STEPS") && ate > de) for (AggregateRecordsGroupedByDurationResponse<Object> g : porTempo(de, ate, Duration.ofHours(1), List.of(StepsRecord.STEPS_COUNT_TOTAL))) {
            Double n = numero(g.get(deTudo(StepsRecord.STEPS_COUNT_TOTAL)));
            if (n != null && n > 0) andar.put(new JSONArray().put((Object) (g.getStartTime().atZone(zona).toLocalTime().toSecondOfDay() / 60.0)).put((Object) n));
        }
        return J.obj("dia", dia.toString(), "lida", agora, "stress", new JSONArray(), "fases", Pulseira.fases(noite(dia)), "passos", andar);
    }

    private Pulseira.Noite noite(LocalDate dia) throws IOException {
        return pode("SLEEP") ? Pulseira.noites(sessoes(zero(dia.minusDays(1)), Math.min(agora, zero(dia.plusDays(1))))).get(dia) : null;
    }

    // ---------- Requests ----------

    private boolean pode(String parte) {
        return Saude.pode(c, parte);
    }

    private long zero(LocalDate dia) {
        return dia.atStartOfDay(zona).toInstant().toEpochMilli();
    }

    private int fuso(ZoneOffset escrito, Instant quando) {
        return (escrito != null ? escrito : zona.getRules().getOffset(quando)).getTotalSeconds();
    }

    private static String app(Record r) {
        return r.getMetadata().getDataOrigin().getPackageName();
    }

    /** The first Health Connect of Android 14 does not say it day by day, only for everything together. */
    private void quemDeu(AggregateRecordsRequest<Object> pedido, String oque) throws IOException {
        AggregateRecordsResponse<Object> r = esperar(q -> saude.aggregate(pedido, JA, q));
        for (AggregationType<Object> tipo : pedido.getAggregationTypes()) for (DataOrigin o : r.getDataOrigins(tipo)) deu(o.getPackageName(), oque);
    }

    private void deu(String app, String oque) {
        if (!"android".equals(app)) apps.computeIfAbsent(app, a -> new HashSet<>()).add(oque); // the phone itself also counts steps
    }

    /** The app that gives the most comes first. */
    private JSONArray quemDeu() {
        List<String> l = new ArrayList<>(apps.keySet());
        l.sort((a, b) -> apps.get(b).size() - apps.get(a).size());
        return new JSONArray(l);
    }

    private List<Pulseira.Sono> sessoes(long de, long ate) throws IOException {
        List<Pulseira.Sono> l = new ArrayList<>();
        for (SleepSessionRecord r : registos(SleepSessionRecord.class, de, ate, 5)) {
            Pulseira.Sono s = new Pulseira.Sono(app(r), r.getStartTime().toEpochMilli(), r.getEndTime().toEpochMilli(), fuso(r.getEndZoneOffset(), r.getEndTime()));
            for (SleepSessionRecord.Stage f : r.getStages()) s.fases.add(new long[] {f.getStartTime().toEpochMilli(), f.getEndTime().toEpochMilli(), f.getType()});
            l.add(s);
        }
        return l;
    }

    /** Heart rate readings, by app. A single record may hold a whole day, and Android looks for it by the time it starts. */
    private Map<String, List<double[]>> batimentos(long de, long ate) throws IOException {
        Map<String, List<double[]>> porApp = new TreeMap<>();
        for (HeartRateRecord r : registos(HeartRateRecord.class, de - DIA, ate, 40)) for (HeartRateRecord.HeartRateSample x : r.getSamples()) {
            long t = x.getTime().toEpochMilli();
            if (t >= de && t < ate) porApp.computeIfAbsent(app(r), a -> new ArrayList<>()).add(new double[] {t, x.getBeatsPerMinute()});
        }
        for (List<double[]> l : porApp.values()) l.sort((a, b) -> Double.compare(a[0], b[0]));
        return porApp;
    }

    private <T extends InstantRecord> List<double[]> leituras(Class<T> tipo, ToDoubleFunction<T> valor, long de) throws IOException {
        return leituras(tipo, valor, de, agora);
    }

    private <T extends InstantRecord> List<double[]> leituras(Class<T> tipo, ToDoubleFunction<T> valor, long de, long ate) throws IOException {
        List<double[]> l = new ArrayList<>();
        for (T r : registos(tipo, de, ate, 60)) l.add(new double[] {r.getTime().toEpochMilli(), valor.applyAsDouble(r)});
        return l;
    }

    /** From the most recent to the oldest: with too many of them, the old ones are the ones left out. */
    private <T extends Record> List<T> registos(Class<T> tipo, long de, long ate, int paginas) throws IOException {
        List<T> l = new ArrayList<>();
        if (ate <= semAcesso) return l;
        long pagina = -1;
        for (int i = 0; i < paginas; i++) {
            ReadRecordsRequestUsingFilters.Builder<T> b = new ReadRecordsRequestUsingFilters.Builder<>(tipo).setTimeRangeFilter(entre(de, ate)).setPageSize(PAGINA);
            if (pagina < 0) b.setAscending(false);
            else b.setPageToken(pagina); // it already carries the order
            ReadRecordsRequestUsingFilters<T> pedido = b.build();
            ReadRecordsResponse<T> r = esperar(q -> saude.readRecords(pedido, JA, q));
            // When all the dates are before what it lets the app read, the first Health Connect of Android 14 ignores them and gives everything it has.
            if (!r.getRecords().isEmpty() && comeca(r.getRecords().get(0)) > ate) {
                semAcesso = ate;
                return new ArrayList<>();
            }
            l.addAll(r.getRecords());
            pagina = r.getNextPageToken();
            if (pagina < 0) break;
        }
        return l;
    }

    private static long comeca(Record r) {
        return (r instanceof InstantRecord i ? i.getTime() : ((IntervalRecord) r).getStartTime()).toEpochMilli();
    }

    private List<AggregateRecordsGroupedByDurationResponse<Object>> porTempo(long de, long ate, Duration cada, List<AggregationType<?>> tipos) throws IOException {
        AggregateRecordsRequest<Object> pedido = soma(entre(de, ate), null, tipos);
        return esperar(r -> saude.aggregateGroupByDuration(pedido, cada, JA, r));
    }

    private static TimeRangeFilter entre(long de, long ate) {
        return new TimeInstantRangeFilter.Builder().setStartTime(Instant.ofEpochMilli(de)).setEndTime(Instant.ofEpochMilli(ate)).build();
    }

    private static AggregateRecordsRequest<Object> soma(TimeRangeFilter quando, String app, Iterable<AggregationType<?>> tipos) {
        AggregateRecordsRequest.Builder<Object> b = new AggregateRecordsRequest.Builder<>(quando);
        for (AggregationType<?> t : tipos) b.addAggregationType(deTudo(t));
        if (app != null) b.addDataOriginsFilter(new DataOrigin.Builder().setPackageName(app).build());
        return b.build();
    }

    /** Asking for steps, metres and calories at once takes one request instead of three. */
    @SuppressWarnings("unchecked")
    private static AggregationType<Object> deTudo(AggregationType<?> tipo) {
        return (AggregationType<Object>) tipo;
    }

    private static Double numero(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof Length l) return l.getInMeters();
        if (v instanceof Energy e) return e.getInCalories() / 1000; // what people call calories are thousands of them
        if (v instanceof Mass m) return m.getInGrams() / 1000;
        return null;
    }

    /** Health Connect answers on another thread; here one thing is read at a time. */
    private <T> T esperar(Pedido<T> pedido) throws IOException {
        int saidas = Saude.saidas();
        CompletableFuture<T> resposta = new CompletableFuture<>();
        T r;
        try {
            pedido.fazer(new OutcomeReceiver<T, HealthConnectException>() {
                @Override
                public void onResult(T r) {
                    resposta.complete(r);
                }

                @Override
                public void onError(HealthConnectException erro) {
                    resposta.completeExceptionally(erro);
                }
            });
            r = resposta.get(90, TimeUnit.SECONDS);
        } catch (ExecutionException | InterruptedException | TimeoutException | RuntimeException erro) {
            if (Saude.saiu(c, saidas)) throw new Fechada();
            if (erro instanceof RuntimeException e) throw e;
            if (erro.getCause() instanceof RuntimeException e) throw e;
            throw erro.getCause() == null ? new IOException("o Health Connect não respondeu") : new IOException(erro.getCause());
        }
        if (Saude.saiu(c, saidas)) throw new Fechada(); // with the app closed, Android may answer as if there was nothing there
        return r;
    }
}
