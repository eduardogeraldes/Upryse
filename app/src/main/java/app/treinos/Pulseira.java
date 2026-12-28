package app.treinos;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Turns what the other brands leave in Health Connect into the same days, activities and curves that come from Garmin, so that every screen works with both.
 * There is nothing from Android here, to be able to test it on a computer. Every timestamp is in milliseconds.
 */
final class Pulseira {
    private static final long MINUTO = 60_000, MEIA_HORA = 30 * MINUTO, HORA = 60 * MINUTO, DIA = 24 * HORA;
    private static final long ACORDADO_A_MEIO = 90 * MINUTO; // up for less than this, it is still the same night
    private static final long NOITE_MINIMA = 2 * HORA; // less than this is a nap
    private static final int MEIAS_POR_DIA = 12, LEITURAS = 3; // with less than this there is no telling what the resting heart rate was
    private static final long LONGE = 5 * MINUTO; // a reading says nothing about what happened further away than this
    private static final int SEM_AUTORIZACAO = 30; // how many days back Android lets an app read without asking for older data
    static final int FC_MAXIMA = 190; // nobody told us their maximum: this one until a higher one shows up
    private static final String[] DA_NOITE = {"sono", "profundo", "leve", "rem", "acordado", "deitou", "levantou", "sono_acordou"};

    private Pulseira() {}

    // ---------- Sleep ----------

    /** A sleep session. Each stage is {start, end, type}, with Health Connect's numbers: 1, 3 and 7 awake, 4 light, 5 deep, 6 REM, 0 and 2 asleep without saying how. */
    static final class Sono {
        final String app;
        final long de, ate;
        final int fuso; // seconds ahead of universal time
        final List<long[]> fases = new ArrayList<>();

        Sono(String app, long de, long ate, int fuso) {
            this.app = app;
            this.de = de;
            this.ate = ate;
            this.fuso = fuso;
        }

        long acordado() {
            long t = 0;
            for (long[] f : certas()) if (acordada(f)) t += f[1] - f[0];
            return t;
        }

        /** The stages in order, cut to the session and never two at once. */
        List<long[]> certas() {
            List<long[]> l = new ArrayList<>(fases), saida = new ArrayList<>();
            l.sort((a, b) -> Long.compare(a[0], b[0]));
            long fim = de;
            for (long[] f : l) {
                long a = Math.max(fim, f[0]), b = Math.min(ate, f[1]);
                if (b <= a || f[2] < 0 || f[2] > 7) continue;
                saida.add(new long[] {a, b, f[2]});
                fim = b;
            }
            return saida;
        }

        /** What is left of the session from that moment on. */
        Sono desde(long quando) {
            Sono s = new Sono(app, quando, ate, fuso);
            s.fases.addAll(fases);
            return s;
        }

        /** Of the same night written twice, the one with stages is worth more. */
        double valor() {
            boolean comFases = false;
            for (long[] f : fases) comFases |= f[2] >= 4 && f[2] <= 6;
            return (ate - de - acordado()) * (comFases ? 1.5 : 1);
        }
    }

    /** One or more sessions with little time in between. Belongs to the day it ends on. */
    static final class Noite {
        final List<Sono> partes = new ArrayList<>();

        long de() {
            return partes.get(0).de;
        }

        long ate() {
            return partes.get(partes.size() - 1).ate;
        }

        /** The time that two sessions have in common counts once. */
        void semSobras() {
            List<Sono> l = new ArrayList<>(partes);
            partes.clear();
            for (Sono s : l) {
                if (partes.isEmpty() || s.de >= ate()) partes.add(s);
                else if (s.ate > ate()) partes.add(s.desde(ate()));
            }
        }

        LocalDate dia() {
            Sono u = partes.get(partes.size() - 1);
            return Instant.ofEpochMilli(u.ate).atOffset(ZoneOffset.ofTotalSeconds(u.fuso)).toLocalDate();
        }

        long dormiu() {
            long t = 0;
            for (Sono s : partes) t += s.ate - s.de - s.acordado();
            return t;
        }

        /** Some apps say only that the person was asleep. */
        boolean comFases() {
            for (Sono s : partes) for (long[] f : s.fases) if (f[2] >= 4 && f[2] <= 6) return true;
            return false;
        }

        double minuto(long t) {
            return J.arredondar((t + partes.get(partes.size() - 1).fuso * 1000L - dia().toEpochDay() * DIA) / (double) MINUTO, 0);
        }

        private double valor() {
            return dormiu() * (comFases() ? 1.5 : 1);
        }
    }

    private static boolean acordada(long[] fase) {
        return fase[2] == 1 || fase[2] == 3 || fase[2] == 7;
    }

    /** The night of each day. Two apps may have written the same one: the one with stages wins, unless it is much shorter. */
    static TreeMap<LocalDate, Noite> noites(List<Sono> sessoes) {
        Map<String, List<Sono>> porApp = new TreeMap<>();
        for (Sono s : sessoes) if (s.ate > s.de) porApp.computeIfAbsent(s.app, a -> new ArrayList<>()).add(s);
        TreeMap<LocalDate, Noite> saida = new TreeMap<>();
        for (List<Sono> l : porApp.values()) {
            l.sort((a, b) -> a.de != b.de ? Long.compare(a.de, b.de) : Long.compare(b.ate, a.ate));
            Noite n = null;
            for (Sono s : l) {
                Sono u = n == null ? null : n.partes.get(n.partes.size() - 1);
                if (u != null && repetido(u.de, u.ate, s.de, s.ate)) {
                    if (s.valor() > u.valor()) n.partes.set(n.partes.size() - 1, s);
                    continue;
                }
                if (u == null || s.de - u.ate > ACORDADO_A_MEIO) {
                    escolher(saida, n);
                    n = new Noite();
                }
                n.partes.add(s);
            }
            escolher(saida, n);
        }
        return saida;
    }

    private static void escolher(Map<LocalDate, Noite> noites, Noite n) {
        if (n == null) return;
        n.semSobras();
        if (n.dormiu() < NOITE_MINIMA) return;
        Noite antes = noites.get(n.dia());
        if (antes == null || n.valor() > antes.valor()) noites.put(n.dia(), n);
    }

    /** The same thing written twice: more than half of the shorter one falls inside the other. */
    private static boolean repetido(long de1, long ate1, long de2, long ate2) {
        return 2 * (Math.min(ate1, ate2) - Math.max(de1, de2)) > Math.min(ate1 - de1, ate2 - de2);
    }

    static void dormir(JSONObject dias, Map<LocalDate, Noite> noites) {
        for (Noite n : noites.values()) {
            long[] t = new long[8];
            int vezes = 0;
            for (Sono s : n.partes) for (long[] f : s.certas()) t[(int) f[2]] += f[1] - f[0];
            JSONArray lista = fases(n);
            for (int i = 1; i < lista.length() - 1; i++) {
                JSONArray f = lista.optJSONArray(i);
                if (f.optDouble(2) == 3 && f.optDouble(1) - f.optDouble(0) >= 3) vezes++;
            }
            long acordado = n.ate() - n.de() - n.dormiu();
            boolean fases = n.comFases();
            JSONObject d = dia(dias, n.dia());
            for (String c : DA_NOITE) d.remove(c); // it may have come from another app until yesterday
            por(d, "sono", horas(n.dormiu()));
            por(d, "profundo", horas(t[5]));
            por(d, "leve", fases ? horas(t[4] + t[2] + t[0]) : null);
            por(d, "rem", horas(t[6]));
            por(d, "acordado", horas(acordado));
            por(d, "deitou", n.minuto(n.de()));
            por(d, "levantou", n.minuto(n.ate()));
            por(d, "sono_acordou", fases ? (Object) (double) vezes : null);
        }
    }

    /** [start, end, level] in minutes of the day: 0 deep, 1 light, 2 REM and 3 awake, as in the Garmin account. Empty if the app does not tell the stages apart. */
    static JSONArray fases(Noite n) {
        JSONArray saida = new JSONArray();
        if (n == null || !n.comFases()) return saida;
        List<double[]> l = new ArrayList<>();
        long fim = 0;
        for (Sono s : n.partes) {
            if (fim > 0) acrescentar(l, n.minuto(fim), n.minuto(s.de), 3);
            fim = s.ate;
            for (long[] f : s.certas()) acrescentar(l, n.minuto(f[0]), n.minuto(f[1]), acordada(f) ? 3 : f[2] == 5 ? 0 : f[2] == 6 ? 2 : 1);
        }
        for (double[] f : l) saida.put(new JSONArray().put((Object) f[0]).put((Object) f[1]).put((Object) f[2]));
        return saida;
    }

    private static void acrescentar(List<double[]> l, double a, double b, double nivel) {
        double[] u = l.isEmpty() ? null : l.get(l.size() - 1);
        if (b <= a) return;
        if (u != null && u[2] == nivel && a - u[1] < 1) u[1] = b;
        else l.add(new double[] {a, b, nivel});
    }

    /** The average of the readings of each night, as {time, value}. With "manha", a single value written on waking up also counts, which is how some apps do it. */
    static void aDormir(JSONObject dias, String campo, List<double[]> leituras, double minimo, double maximo, int casas, boolean manha, TreeMap<LocalDate, Noite> noites, ZoneId zona) {
        Map<LocalDate, double[]> dentro = new TreeMap<>(), cedo = new TreeMap<>();
        for (double[] x : leituras) {
            if (!(x[1] >= minimo && x[1] <= maximo)) continue;
            long t = (long) x[0];
            LocalDate dia = Instant.ofEpochMilli(t).atZone(zona).toLocalDate();
            LocalDate daNoite = na(noites.get(dia), t) ? dia : na(noites.get(dia.plusDays(1)), t) ? dia.plusDays(1) : null;
            if (daNoite == null && !(manha && Instant.ofEpochMilli(t).atZone(zona).getHour() < 12)) continue;
            double[] s = (daNoite != null ? dentro : cedo).computeIfAbsent(daNoite != null ? daNoite : dia, d -> new double[2]);
            s[0] += x[1];
            s[1]++;
        }
        cedo.forEach((d, s) -> por(dia(dias, d), campo, dentro.containsKey(d) ? null : (Object) J.arredondar(s[0] / s[1], casas)));
        dentro.forEach((d, s) -> por(dia(dias, d), campo, J.arredondar(s[0] / s[1], casas)));
    }

    private static boolean na(Noite n, long t) {
        return n != null && t >= n.de() - MEIA_HORA && t <= n.ate() + MEIA_HORA;
    }

    // ---------- Heart ----------

    /** Half an hour of heart rate, already added up by Health Connect. */
    static final class Meia {
        final long de, quantas;
        final double media, minimo, maximo;

        Meia(long de, double media, double minimo, double maximo, long quantas) {
            this.de = de;
            this.media = media;
            this.minimo = minimo;
            this.maximo = maximo;
            this.quantas = quantas;
        }
    }

    /** The lowest and highest of each day, the average asleep, and the resting heart rate worked out the way Garmin does: the calmest half hour. */
    static void coracao(JSONObject dias, List<Meia> meias, TreeMap<LocalDate, Noite> noites, ZoneId zona) {
        TreeMap<LocalDate, List<Meia>> porDia = new TreeMap<>();
        for (Meia m : meias) if (m.quantas > 0) porDia.computeIfAbsent(Instant.ofEpochMilli(m.de).atZone(zona).toLocalDate(), d -> new ArrayList<>()).add(m);
        porDia.forEach((d, l) -> {
            l.sort((a, b) -> Long.compare(a.de, b.de));
            double minimo = Double.MAX_VALUE, maximo = 0;
            for (Meia m : l) {
                minimo = Math.min(minimo, m.minimo);
                maximo = Math.max(maximo, m.maximo);
            }
            JSONObject o = dia(dias, d);
            por(o, "fc_min", J.arredondar(minimo, 0));
            por(o, "fc_max", J.arredondar(maximo, 0));
            por(o, "fcr_contas", maisCalma(l));
        });
        for (Noite n : noites.values()) {
            double soma = 0;
            long quantas = 0;
            for (LocalDate d = n.dia().minusDays(1); !d.isAfter(n.dia()); d = d.plusDays(1)) for (Meia m : porDia.getOrDefault(d, List.of())) if (m.de >= n.de() && m.de + MEIA_HORA <= n.ate()) {
                soma += m.media * m.quantas;
                quantas += m.quantas;
            }
            if (quantas > 0) por(dia(dias, n.dia()), "sono_fc", J.arredondar(soma / quantas, 0));
        }
    }

    /** With a reading only every now and then, half an hour is not enough: goes up to two hours. */
    private static Double maisCalma(List<Meia> l) {
        if (l.size() < MEIAS_POR_DIA) return null;
        Double menor = null;
        for (int i = 0; i < l.size(); i++) {
            double soma = 0;
            long quantas = 0;
            for (int k = i; k < l.size() && l.get(k).de - l.get(i).de < 4 * MEIA_HORA && quantas < LEITURAS; k++) {
                soma += l.get(k).media * l.get(k).quantas;
                quantas += l.get(k).quantas;
            }
            if (quantas >= LEITURAS && (menor == null || soma / quantas < menor)) menor = soma / quantas;
        }
        return menor == null ? null : (Double) J.arredondar(menor, 0);
    }

    /** Some brands write their own resting heart rate and others do not. Theirs is used if it is there on at least half of the days; never a bit of each, because they are not measured the same way. */
    static void repouso(JSONObject dias) {
        int deles = 0, nossos = 0;
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) {
            JSONObject d = dias.optJSONObject(i.next());
            if (d.has("fcr_marca")) deles++;
            if (d.has("fcr_contas")) nossos++;
        }
        String qual = deles > 0 && deles * 2 >= nossos ? "fcr_marca" : "fcr_contas";
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) {
            JSONObject d = dias.optJSONObject(i.next());
            J.por(d, "fc_repouso", J.num(d, 0, qual));
        }
    }

    // ---------- Curves ----------

    /** The readings of the app that covers more of the day: two at once would make the line jump between them. */
    static List<double[]> principal(Map<String, List<double[]>> porApp) {
        List<double[]> melhor = List.of();
        long mais = 0;
        for (List<double[]> l : porApp.values()) {
            long blocos = l.stream().mapToLong(x -> (long) x[0] / (10 * MINUTO)).distinct().count();
            if (blocos > mais) {
                mais = blocos;
                melhor = l;
            }
        }
        return melhor;
    }

    /** [minute of the day, value] with a point every so many minutes: some bands give one per second. */
    static JSONArray curva(List<double[]> leituras, LocalDate dia, int minutos, double minimo, double maximo, ZoneId zona) {
        TreeMap<Long, double[]> blocos = new TreeMap<>();
        for (double[] x : leituras) if (x[1] >= minimo && x[1] <= maximo) {
            long relogio = (long) x[0] + zona.getRules().getOffset(Instant.ofEpochMilli((long) x[0])).getTotalSeconds() * 1000L; // what the clock showed, also on the days it changes
            double[] s = blocos.computeIfAbsent(Math.floorDiv(relogio - dia.toEpochDay() * DIA, minutos * MINUTO) * minutos, b -> new double[2]);
            s[0] += x[1];
            s[1]++;
        }
        JSONArray saida = new JSONArray();
        blocos.forEach((m, s) -> saida.put(new JSONArray().put((Object) (double) m).put((Object) J.arredondar(s[0] / s[1], 0))));
        return saida;
    }

    // ---------- Activities ----------

    /** A workout recorded by the band. The type is the number Health Connect gives it. */
    static final class Treino {
        final String app, titulo;
        final long de, ate;
        final int fuso, tipo;
        long pausa;
        long[][] fc = new long[0][]; // [timestamp, bpm]
        Double metros, subida, calorias;

        Treino(String app, String titulo, long de, long ate, int fuso, int tipo) {
            this.app = app;
            this.titulo = titulo;
            this.de = de;
            this.ate = ate;
            this.fuso = fuso;
            this.tipo = tipo;
        }

        String id() {
            return String.valueOf(de / 1000); // their identifiers change when the app syncs again
        }

        boolean forca() {
            return "forca".equals(grupo(tipo));
        }

        /** In the others the distance would be the few metres walked in between. */
        boolean anda() {
            return COM_DISTANCIA.contains(tipo(tipo));
        }
    }

    /** Health Connect's types that have a name of their own in the app. The names are the ones Garmin uses. */
    private static final Map<Integer, String> TIPOS = Map.ofEntries(
            Map.entry(33, "running"), Map.entry(34, "treadmill_running"), Map.entry(53, "walking"), Map.entry(21, "hiking"),
            Map.entry(4, "cycling"), Map.entry(5, "indoor_cycling"), Map.entry(49, "lap_swimming"), Map.entry(48, "open_water_swimming"),
            Map.entry(45, "strength_training"), Map.entry(55, "strength_training"), Map.entry(8, "strength_training"), Map.entry(20, "hiit"), Map.entry(6, "hiit"),
            Map.entry(57, "yoga"), Map.entry(27, "pilates"), Map.entry(46, "stretching"), Map.entry(31, "rowing"), Map.entry(61, "indoor_rowing"),
            Map.entry(60, "elliptical"), Map.entry(44, "stair_climbing"), Map.entry(59, "stair_climbing"), Map.entry(41, "soccer"), Map.entry(3, "basketball"),
            Map.entry(51, "tennis"), Map.entry(50, "table_tennis"), Map.entry(1, "badminton"), Map.entry(52, "volleyball"), Map.entry(19, "handball"),
            Map.entry(10, "dance"), Map.entry(24, "martial_arts"), Map.entry(7, "boxing"), Map.entry(47, "surfing"), Map.entry(29, "rock_climbing"), Map.entry(38, "skiing"), Map.entry(39, "snowboarding"));

    private static final List<String> COM_DISTANCIA = List.of("running", "treadmill_running", "walking", "hiking", "cycling", "indoor_cycling", "lap_swimming", "open_water_swimming", "rowing", "indoor_rowing", "elliptical", "soccer", "skiing", "snowboarding");

    private static String tipo(int numero) {
        return TIPOS.getOrDefault(numero, "other");
    }

    private static String grupo(int numero) {
        String t = tipo(numero);
        return t.equals("strength_training") ? "forca" : t.contains("running") ? "corrida" : "outro";
    }

    /** The same workout may be there twice, for example from the band's app and from Strava: keeps the longer one. */
    static List<Treino> semRepetidos(Collection<Treino> todos) {
        List<Treino> l = new ArrayList<>(todos), saida = new ArrayList<>();
        l.removeIf(t -> t.ate <= t.de);
        l.sort((a, b) -> Long.compare(b.ate - b.de, a.ate - a.de));
        for (Treino t : l) if (saida.stream().noneMatch(x -> repetido(x.de, x.ate, t.de, t.ate))) saida.add(t);
        saida.sort((a, b) -> Long.compare(a.de, b.de));
        return saida;
    }

    /** The highest minute, and not the highest reading, which is often a mistake of the sensor. */
    static double maisAlta(long[][] fc) {
        double maior = 0, soma = 0;
        for (int a = 0, b = 0; b < fc.length; b++) {
            soma += fc[b][1];
            while (fc[b][0] - fc[a][0] > MINUTO) soma -= fc[a++][1];
            if (fc[b][0] - fc[a][0] >= MINUTO / 2) maior = Math.max(maior, soma / (b - a + 1));
        }
        return maior;
    }

    /** Where each zone starts, from 50 % to 90 % of the maximum. */
    static JSONArray limites(double maxima) {
        JSONArray l = new JSONArray();
        for (int z = 5; z <= 9; z++) l.put((Object) J.arredondar(maxima * z / 10, 0));
        return l;
    }

    static JSONObject atividade(Treino t, JSONArray limites) {
        double[] zonas = new double[5];
        double soma = 0, maior = 0, emZona = 0;
        for (int i = 0; i < t.fc.length; i++) {
            long quando = t.fc[i][0], bpm = t.fc[i][1];
            soma += bpm;
            maior = Math.max(maior, bpm);
            // Each reading counts up to halfway to the next one.
            long de = Math.max(i == 0 ? t.de : (t.fc[i - 1][0] + quando) / 2, quando - LONGE), ate = Math.min(i + 1 == t.fc.length ? t.ate : (quando + t.fc[i + 1][0]) / 2, quando + LONGE);
            int z = -1;
            for (int k = 0; k < limites.length(); k++) if (bpm >= limites.optDouble(k)) z = k;
            if (z < 0 || ate <= de) continue;
            zonas[z] += (ate - de) / 1000.0;
            emZona += ate - de;
        }
        JSONArray z = new JSONArray();
        for (double s : zonas) z.put(Math.round(s));
        double dura = (t.ate - t.de) / 1000.0, parado = Math.max(0, Math.min(t.pausa, t.ate - t.de)) / 1000.0;
        return J.obj("id", t.de / 1000, "nome", t.titulo == null || t.titulo.trim().isEmpty() ? null : t.titulo.trim(), "tipo", tipo(t.tipo), "grupo", grupo(t.tipo),
                "inicio", Instant.ofEpochMilli(t.de).atOffset(ZoneOffset.ofTotalSeconds(t.fuso)).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)),
                "km", J.arredondar(J.ou0(t.metros) / 1000, 2), "duracao_s", dura, "movimento_s", parado < dura ? dura - parado : dura,
                "fc_media", t.fc.length == 0 ? null : (Object) J.arredondar(soma / t.fc.length, 0), "fc_max", t.fc.length == 0 ? null : (Object) J.arredondar(maior, 0),
                "subida", t.subida == null || t.subida < 1 ? null : (Object) J.arredondar(t.subida, 0), "calorias", t.calorias == null || t.calorias < 1 ? null : (Object) J.arredondar(t.calorias, 0),
                "zonas_s", emZona > 0 ? z : null);
    }

    // ---------- Days ----------

    static JSONObject dia(JSONObject dias, LocalDate dia) {
        JSONObject d = dias.optJSONObject(dia.toString());
        if (d == null) J.por(dias, dia.toString(), d = new JSONObject());
        return d;
    }

    /** Whether nothing in this day came from wearing the band. The weight comes from scales or is typed in. */
    static boolean semPulseira(JSONObject dia) {
        for (Iterator<String> i = dia.keys(); i.hasNext(); ) {
            String campo = i.next();
            if (!campo.equals("calorias") && !campo.equals("peso")) return false;
        }
        return true;
    }

    /** Android makes up the calories at rest for any day. On a day without the band they mean nothing, and older versions of the app kept them. */
    static void semInventadas(JSONObject dias) {
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) {
            JSONObject d = dias.optJSONObject(i.next());
            if (d.has("calorias") && semPulseira(d)) d.remove("calorias");
        }
    }

    /** Takes out the first day read, if that is where Android stopped the reading: 30 days back or more, and after the day asked for. */
    static void semMeioDia(JSONObject dias, LocalDate pedido, LocalDate hoje) {
        String primeiro = null;
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) {
            String d = i.next();
            if (d.compareTo(pedido.toString()) >= 0 && (primeiro == null || d.compareTo(primeiro) < 0)) primeiro = d;
        }
        if (primeiro != null && primeiro.compareTo(pedido.toString()) > 0 && primeiro.compareTo(hoje.minusDays(SEM_AUTORIZACAO).toString()) <= 0) dias.remove(primeiro);
    }

    /** Stores the value; if there is none, leaves what was there. */
    static void por(JSONObject dia, String campo, Object valor) {
        if (valor != null) J.por(dia, campo, valor);
    }

    private static Double horas(long ms) {
        return ms <= 0 ? null : (Double) J.arredondar(ms / (double) HORA, 2);
    }
}
