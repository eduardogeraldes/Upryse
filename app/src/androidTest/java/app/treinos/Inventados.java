package app.treinos;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Forty days with an invented band. The fake band writes them and the tests work out from them, on their own, what the app has to show.
 * k is how many days ago; every timestamp is in milliseconds. It counts on being the afternoon: the tests set the phone's clock.
 */
final class Inventados {
    static final int DIAS = 40;
    static final long MIN = 60_000, HORA = 60 * MIN;
    static final int DIA_INTEIRO = 2, PARTIDA = 5, SEM_FASES = 7, SESTA = 3, COM_PAUSA = 4, REPETIDA = 1; // days with something out of the ordinary

    final LocalDate hoje;
    final ZoneId zona;

    Inventados(LocalDate hoje, ZoneId zona) {
        this.hoje = hoje;
        this.zona = zona;
    }

    long as(int k, int hora, int minuto) {
        return hoje.minusDays(k).atTime(hora, minuto).atZone(zona).toInstant().toEpochMilli();
    }

    // ---------- Night ----------

    long deitou(int k) {
        return as(k + 1, 23, 10 * (k % 4));
    }

    long levantou(int k) {
        return as(k, 7, 10 * (k % 3));
    }

    /** {start, end, type} up to waking up. */
    List<long[]> fases(int k) {
        int[][] receita = {{4, 60}, {5, 60}, {4, 60}, {6, 30}, {1, 10}, {4, 90}, {5, 30}, {6, 60}};
        List<long[]> l = new ArrayList<>();
        long t = deitou(k);
        for (int[] r : receita) l.add(new long[] {t, t += r[1] * MIN, r[0]});
        l.add(new long[] {t, levantou(k), 4});
        return l;
    }

    /** The night that was split in two: the gap between the sessions. */
    long[] intervalo() {
        long t = fases(PARTIDA).get(4)[0]; // where the others are awake for ten minutes, here the band closed one session and opened another
        return new long[] {t, t + 40 * MIN};
    }

    // ---------- Heart ----------

    /** Every two minutes. The calmest half hour is from 4:00 to 4:30. */
    int bpm(int k, long t) {
        long m = (t - as(k, 0, 0)) / MIN;
        int onda = (int) (m / 2 % 5) - 2; // -2 to 2, zero on average over ten minutes
        if (m >= 240 && m < 270) return calma(k);
        return (m < 420 || m >= 1380 ? 56 + k % 5 : 80 + k % 9) + onda;
    }

    int calma(int k) {
        return 46 + k % 6;
    }

    // ---------- Workouts ----------

    boolean corrida(int k) {
        return k % 7 == 1 || k % 7 == 4;
    }

    boolean forca(int k) {
        return k % 7 == 2 || k % 7 == 6;
    }

    long[] treino(int k) {
        return corrida(k) ? new long[] {as(k, 18, 0), as(k, 18, 30)} : forca(k) ? new long[] {as(k, 19, 0), as(k, 20, 0)} : null;
    }

    static final int SEGUNDOS = 6; // one reading every so many seconds during a workout

    /** Running it is steady; in the gym it goes up and down every three minutes. */
    int bpmTreino(int k, long t) {
        long s = (t - treino(k)[0]) / 1000;
        return corrida(k) ? 150 : s % 180 < 90 ? 130 : 110;
    }

    // ---------- Totals ----------

    /** Steps in each hour of walking; none in the hour of a run, which has its own. */
    long passos(int k, int hora) {
        return hora < 8 || hora > 20 || treino(k) != null && hora == (corrida(k) ? 18 : 19) ? 0 : 400 + 10 * hora + k;
    }

    static final long PASSOS_CORRIDA = 4800;
    static final double METROS_CORRIDA = 5020, SUBIDA = 42, KCAL_CORRIDA = 320;

    long passosDoDia(int k, int ate) {
        long n = corrida(k) && ate > 18 ? PASSOS_CORRIDA : 0;
        for (int h = 0; h < ate; h++) n += passos(k, h);
        return n;
    }

    /** Null on days without weighing. */
    Double peso(int k) {
        return k % 3 != 0 ? null : (Double) (78 + k / 10.0);
    }

    boolean comHrv(int k) {
        return k % 2 == 0;
    }

    double hrv(int k, int i) {
        return 40 + k % 7 + (i % 3 - 1) * 5; // average 40 + k % 7 every three readings
    }
}
