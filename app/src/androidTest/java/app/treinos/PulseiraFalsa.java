package app.treinos;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.RecordIdFilter;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord;
import android.health.connect.datatypes.DistanceRecord;
import android.health.connect.datatypes.ElevationGainedRecord;
import android.health.connect.datatypes.ExerciseSegment;
import android.health.connect.datatypes.ExerciseSegmentType;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.ExerciseSessionType;
import android.health.connect.datatypes.FloorsClimbedRecord;
import android.health.connect.datatypes.HeartRateRecord;
import android.health.connect.datatypes.HeartRateVariabilityRmssdRecord;
import android.health.connect.datatypes.Metadata;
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
import android.health.connect.datatypes.units.Percentage;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.util.Log;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Plays the part of a band's app: runs as the test app, and not as the app being tested, and writes to Health Connect. Says in the phone's log, under "Pulseira", how it went.
 * am start -n app.treinos.test/app.treinos.PulseiraFalsa --es caso (pede|escreve|apaga|corrige|repouso)
 */
public class PulseiraFalsa extends Activity {
    /** Android gives health permissions only to apps that have a screen saying what they are for. */
    public static class Porque extends Activity {}

    private HealthConnectManager saude;
    private Inventados x;
    private final List<Record> lote = new ArrayList<>();
    private int total, pedidos;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        String caso = String.valueOf(getIntent().getStringExtra("caso"));
        if (caso.equals("pede")) {
            pede();
            return;
        }
        new Thread(() -> correr(caso), "pulseira").start();
    }

    /** Asks the way a band's app does. Newer versions of Health Connect only add up the apps that were allowed on its own screen. */
    private void pede() {
        try {
            List<String> l = new ArrayList<>();
            for (String p : getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions) if (p.startsWith("android.permission.health.WRITE_")) l.add(p);
            requestPermissions(l.toArray(new String[0]), 1);
        } catch (PackageManager.NameNotFoundException erro) {
            throw new IllegalStateException(erro);
        }
    }

    @Override
    public void onRequestPermissionsResult(int pedido, String[] nomes, int[] respostas) {
        super.onRequestPermissionsResult(pedido, nomes, respostas);
        finishAndRemoveTask();
    }

    private void correr(String caso) {
        long antes = System.currentTimeMillis();
        try {
            saude = getSystemService(HealthConnectManager.class);
            x = new Inventados(LocalDate.now(), ZoneId.systemDefault());
            if (caso.equals("escreve")) escreve();
            else if (caso.equals("apaga")) apaga();
            else if (caso.equals("corrige")) corrige();
            else if (caso.equals("repouso")) repouso();
            else throw new IllegalArgumentException(caso);
            Log.i("Pulseira", "OK    " + caso + ": " + total + " registos em " + pedidos + " pedidos, " + (System.currentTimeMillis() - antes) + " ms");
        } catch (Throwable erro) {
            Log.e("Pulseira", "FALHA " + caso + " ao fim de " + total + " registos", erro);
        }
        finishAndRemoveTask();
    }

    // ---------- What it writes ----------

    private void escreve() throws Exception {
        apaga();
        total = 0;
        long agora = System.currentTimeMillis();
        for (int k = Inventados.DIAS - 1; k >= 0; k--) {
            noite(k);
            coracao(k, agora);
            totais(k, agora);
            if (x.treino(k) != null && x.treino(k)[1] < agora) treino(k);
            if (x.peso(k) != null) por(new WeightRecord.Builder(marca("peso" + k), em(x.as(k, 8, 0)), Mass.fromGrams(x.peso(k) * 1000)).build());
        }
        for (int k : new int[] {4, 1}) por(new Vo2MaxRecord.Builder(marca("vo2" + k), em(x.as(k, 18, 31)), 0, k == 4 ? 44.31 : 44.82).build());
        por(new SleepSessionRecord.Builder(marca("sesta"), em(x.as(Inventados.SESTA, 15, 0)), em(x.as(Inventados.SESTA, 16, 0))).build());
        entregar();
    }

    private void noite(int k) throws Exception {
        List<long[]> fases = x.fases(k);
        if (k == Inventados.PARTIDA) {
            long[] i = x.intervalo();
            long fim = x.levantou(k);
            sessao("noite" + k + "a", x.deitou(k), i[0], fases.subList(0, 4));
            sessao("noite" + k + "b", i[1], fim, List.of(new long[] {i[1], fim, 4}));
        } else sessao("noite" + k, x.deitou(k), x.levantou(k), k == Inventados.SEM_FASES ? List.of() : fases);
        if (x.comHrv(k)) for (int i = 0; i < 12; i++) por(new HeartRateVariabilityRmssdRecord.Builder(marca("hrv" + k + "-" + i), em(x.deitou(k) + (i + 1) * 30 * Inventados.MIN), x.hrv(k, i)).build());
        if (k < 6) for (int i = 0; i < 4; i++) {
            long t = x.deitou(k) + (i + 1) * Inventados.HORA;
            por(new OxygenSaturationRecord.Builder(marca("spo2" + k + "-" + i), em(t), Percentage.fromValue(95 + i % 2 * 2)).build());
            por(new RespiratoryRateRecord.Builder(marca("resp" + k + "-" + i), em(t), 14 + i % 2).build());
        }
    }

    private void sessao(String nome, long de, long ate, List<long[]> fases) throws Exception {
        List<SleepSessionRecord.Stage> l = new ArrayList<>();
        for (long[] f : fases) l.add(new SleepSessionRecord.Stage(em(f[0]), em(f[1]), (int) f[2]));
        por(new SleepSessionRecord.Builder(marca(nome), em(de), em(ate)).setStages(l).build());
    }

    /** One record per hour, except on the day when the whole day comes in a single one: brands do it both ways. */
    private void coracao(int k, long agora) throws Exception {
        List<HeartRateRecord.HeartRateSample> l = new ArrayList<>();
        long[] w = x.treino(k);
        for (int m = 0; m < 1440; m += 2) {
            long t = x.as(k, 0, 0) + m * Inventados.MIN;
            if (w != null && t == w[0] && k == Inventados.DIA_INTEIRO) treinar(k, l);
            if (t < agora && (w == null || t < w[0] || t >= w[1])) l.add(new HeartRateRecord.HeartRateSample(x.bpm(k, t), em(t)));
            if (k != Inventados.DIA_INTEIRO && m % 60 == 58) {
                fc("fc" + k + "-" + m / 60, l);
                l = new ArrayList<>();
            }
        }
        fc("fc" + k, l);
        if (w == null || w[1] >= agora || k == Inventados.DIA_INTEIRO) return;
        l = new ArrayList<>();
        treinar(k, l);
        fc("fct" + k, l);
    }

    private void treinar(int k, List<HeartRateRecord.HeartRateSample> l) {
        for (long t = x.treino(k)[0]; t < x.treino(k)[1]; t += Inventados.SEGUNDOS * 1000) l.add(new HeartRateRecord.HeartRateSample(x.bpmTreino(k, t), em(t)));
    }

    private void fc(String nome, List<HeartRateRecord.HeartRateSample> l) throws Exception {
        if (!l.isEmpty()) por(new HeartRateRecord.Builder(marca(nome), l.get(0).getTime(), l.get(l.size() - 1).getTime().plusMillis(1000), l).build());
    }

    private void totais(int k, long agora) throws Exception {
        long[] w = x.treino(k);
        for (int h = 0; h < 24; h++) {
            long de = x.as(k, h, 0), ate = de + Inventados.HORA;
            if (ate > agora) break;
            String n = k + "-" + h;
            if (!(x.corrida(k) && h == 18)) por(new TotalCaloriesBurnedRecord.Builder(marca("kcal" + n), em(de), em(ate), Energy.fromCalories(90_000)).build());
            long p = x.passos(k, h);
            if (p == 0) continue;
            por(new StepsRecord.Builder(marca("passos" + n), em(de), em(ate), p).build());
            por(new DistanceRecord.Builder(marca("metros" + n), em(de), em(ate), Length.fromMeters(p * .7)).build());
            por(new ActiveCaloriesBurnedRecord.Builder(marca("ativas" + n), em(de), em(ate), Energy.fromCalories(20_000)).build());
        }
        if (x.as(k, 12, 10) < agora) por(new FloorsClimbedRecord.Builder(marca("andares" + k), em(x.as(k, 12, 0)), em(x.as(k, 12, 10)), 5 + k % 3).build());
        if (!x.corrida(k) || w[1] >= agora) return;
        por(new StepsRecord.Builder(marca("passosc" + k), em(w[0]), em(w[1]), Inventados.PASSOS_CORRIDA).build());
        por(new DistanceRecord.Builder(marca("metrosc" + k), em(w[0]), em(w[1]), Length.fromMeters(Inventados.METROS_CORRIDA)).build());
        por(new ElevationGainedRecord.Builder(marca("subida" + k), em(w[0]), em(w[1]), Length.fromMeters(Inventados.SUBIDA)).build());
        por(new ActiveCaloriesBurnedRecord.Builder(marca("ativasc" + k), em(w[0]), em(w[1]), Energy.fromCalories(Inventados.KCAL_CORRIDA * 1000 - 40_000)).build());
        por(new TotalCaloriesBurnedRecord.Builder(marca("kcalc" + k), em(w[0]), em(w[1]), Energy.fromCalories(Inventados.KCAL_CORRIDA * 1000)).build());
    }

    private void treino(int k) throws Exception {
        long[] w = x.treino(k);
        ExerciseSessionRecord.Builder b = new ExerciseSessionRecord.Builder(marca("treino" + k), em(w[0]), em(w[1]), x.corrida(k) ? ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING : ExerciseSessionType.EXERCISE_SESSION_TYPE_STRENGTH_TRAINING);
        if (k == Inventados.COM_PAUSA) b.setSegments(List.of(new ExerciseSegment.Builder(em(w[0] + 10 * Inventados.MIN), em(w[0] + 15 * Inventados.MIN), ExerciseSegmentType.EXERCISE_SEGMENT_TYPE_PAUSE).build()));
        if (x.corrida(k) && k > 7) b.setTitle("Corrida inventada");
        por(b.build());
        if (k == Inventados.REPETIDA) por(new ExerciseSessionRecord.Builder(marca("outravez" + k), em(w[0] + 30_000), em(w[1]), ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING).build());
    }

    // ---------- What changes later ----------

    /** Yesterday's night was longer after all, the last run and the last gym session were deleted in the band's app and a yoga session appeared late. */
    private void corrige() throws Exception {
        long de = x.deitou(1), ate = x.levantou(1) + Inventados.HORA;
        List<long[]> fases = x.fases(1);
        fases.get(fases.size() - 1)[1] = ate;
        sessao("noite1", de, ate, fases);
        por(new ExerciseSessionRecord.Builder(marca("ioga"), em(x.as(1, 10, 0)), em(x.as(1, 10, 40)), ExerciseSessionType.EXERCISE_SESSION_TYPE_YOGA).build());
        entregar();
        for (String n : new String[] {"treino1", "outravez1", "treino2"}) {
            CompletableFuture<Void> r = new CompletableFuture<>();
            saude.deleteRecords(List.of(RecordIdFilter.fromClientRecordId(ExerciseSessionRecord.class, n)), Runnable::run, para(r));
            r.get(60, TimeUnit.SECONDS);
        }
    }

    /** From now on the brand also writes its own resting heart rate. */
    private void repouso() throws Exception {
        for (int k = 0; k < 30; k++) por(new RestingHeartRateRecord.Builder(marca("repouso" + k), em(x.as(k, 7, 45)), 60 + k % 4).build());
        entregar();
    }

    private void apaga() throws Exception {
        for (Class<? extends Record> t : List.<Class<? extends Record>>of(SleepSessionRecord.class, HeartRateRecord.class, RestingHeartRateRecord.class, HeartRateVariabilityRmssdRecord.class, StepsRecord.class, ExerciseSessionRecord.class, DistanceRecord.class,
                ElevationGainedRecord.class, FloorsClimbedRecord.class, TotalCaloriesBurnedRecord.class, ActiveCaloriesBurnedRecord.class, WeightRecord.class, Vo2MaxRecord.class, OxygenSaturationRecord.class, RespiratoryRateRecord.class)) {
            CompletableFuture<Void> r = new CompletableFuture<>();
            saude.deleteRecords(t, new TimeInstantRangeFilter.Builder().setStartTime(Instant.EPOCH).setEndTime(em(System.currentTimeMillis() + 48 * Inventados.HORA)).build(), Runnable::run, para(r));
            r.get(120, TimeUnit.SECONDS);
            pedidos++;
        }
    }

    // ---------- Handing it over ----------

    private static Instant em(long t) {
        return Instant.ofEpochMilli(t);
    }

    /** With an identifier of its own, writing the same thing again corrects it instead of repeating it. */
    private static Metadata marca(String nome) {
        return new Metadata.Builder().setClientRecordId(nome).setClientRecordVersion(System.currentTimeMillis()).build();
    }

    private void por(Record r) throws Exception {
        lote.add(r);
        if (lote.size() >= 400) entregar();
    }

    private void entregar() throws Exception {
        if (lote.isEmpty()) return;
        CompletableFuture<InsertRecordsResponse> r = new CompletableFuture<>();
        saude.insertRecords(new ArrayList<>(lote), Runnable::run, para(r));
        total += r.get(180, TimeUnit.SECONDS).getRecords().size();
        pedidos++;
        lote.clear();
    }

    private static <T> OutcomeReceiver<T, HealthConnectException> para(CompletableFuture<T> f) {
        return new OutcomeReceiver<T, HealthConnectException>() {
            @Override
            public void onResult(T r) {
                f.complete(r);
            }

            @Override
            public void onError(HealthConnectException erro) {
                f.completeExceptionally(new IllegalStateException("Health Connect " + erro.getErrorCode() + ": " + erro.getMessage(), erro));
            }
        };
    }
}
