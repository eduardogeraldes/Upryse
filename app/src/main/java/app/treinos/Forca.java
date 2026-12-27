package app.treinos;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** Matches the sets, from Lyfta or logged in the app, with the heart rate from the watch. Every timestamp is in milliseconds. */
final class Forca {
    static final long MAX_DIFERENCA = 3 * 3600_000L; // Lyfta may store either the start time or the end time
    static final long ATRASO_FC = 30_000; // the heart rate keeps rising after the set ends
    private static final long POR_REPETICAO = 3_000, SERIE_MIN = 15_000, SERIE_MAX = 75_000; // how long a set lasts when only its end is known
    private static final long ENTRE_TOQUES = 10_000; // closer together than this, they were ticked off in one go and not done one by one
    private static final long FOLGA_FIM = 60_000; // some people stop the watch before ticking off the last set
    private static final Long TREINO_DE_FORCA = 20L, SERIE_ATIVA = 1L;

    /** Hints to link the category Garmin guesses, which comes as a number, to the exercise name in Lyfta. */
    private static final Map<Integer, String[]> PISTAS = Map.ofEntries(
            pista(0, "chest press", "bench press"), pista(9, "fly"),
            pista(7, "curl"), pista(23, "row"),
            pista(21, "pulldown", "pull-up", "pull up", "chin"),
            pista(24, "shoulder press", "overhead press"),
            pista(14, "lateral raise"),
            pista(30, "triceps", "pushdown", "dip"), pista(26, "shrug"),
            pista(15, "leg curl"), pista(1, "calf"),
            pista(28, "squat", "leg press"), pista(8, "deadlift"),
            pista(17, "lunge"), pista(6, "crunch"),
            pista(10, "hip thrust", "glute bridge"), pista(22, "push-up", "push up"));

    private static Map.Entry<Integer, String[]> pista(int categoria, String... nomes) {
        return Map.entry(categoria, nomes);
    }

    static final class Marca {
        long inicio, fim;
        int reps;
        List<Integer> categorias = new ArrayList<>();
    }

    static final class Atividade {
        long inicio;
        long[][] fc = new long[0][]; // [timestamp, bpm]
        List<Marca> series = new ArrayList<>();

        long fim() {
            return fc.length == 0 ? inicio : fc[fc.length - 1][0];
        }
    }

    private Forca() {}

    // ---------- File from the watch ----------

    /** Reads the ZIP that Garmin returns. Returns null if it is not a strength workout. */
    static Atividade lerZip(byte[] zip) throws IOException {
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; )
                if (e.getName().toLowerCase(Locale.ROOT).endsWith(".fit")) return lerFit(Rede.ler(z));
        }
        return null;
    }

    static Atividade lerFit(byte[] fit) throws IOException {
        List<Fit.Mensagem> l = Fit.ler(fit, Fit.SESSAO, Fit.REGISTO, Fit.SERIE);
        Fit.Mensagem sessao = l.stream().filter(m -> m.tipo == Fit.SESSAO).findFirst().orElse(null);
        if (sessao == null || !Objects.equals(sessao.um(6), TREINO_DE_FORCA) || sessao.instante(2) == null) return null;
        Atividade a = new Atividade();
        a.inicio = sessao.instante(2);
        List<long[]> fc = new ArrayList<>();
        for (Fit.Mensagem m : l) {
            if (m.tipo == Fit.REGISTO) {
                Long bpm = m.um(3), quando = m.instante(Fit.INSTANTE);
                if (bpm != null && bpm > 0 && quando != null) fc.add(new long[] {quando, bpm});
            } else if (m.tipo == Fit.SERIE) {
                Long dura = m.um(0), reps = m.um(3), quando = m.instante(6); // the duration comes in milliseconds
                if (!Objects.equals(m.um(5), SERIE_ATIVA) || quando == null || dura == null || dura == 0) continue;
                Marca marca = new Marca();
                marca.inicio = quando;
                marca.fim = quando + dura;
                marca.reps = reps == null ? 0 : reps.intValue();
                for (long c : m.todos(7)) marca.categorias.add((int) c);
                a.series.add(marca);
            }
        }
        fc.sort((x, y) -> x[0] != y[0] ? Long.compare(x[0], y[0]) : Long.compare(x[1], y[1]));
        a.fc = fc.toArray(new long[0][]);
        a.series.sort((x, y) -> Long.compare(x.inicio, y.inicio));
        return a;
    }

    static JSONObject paraJson(Atividade a) {
        JSONArray fc = new JSONArray(), series = new JSONArray();
        for (long[] p : a.fc) fc.put(p[0]).put(p[1]);
        for (Marca m : a.series) series.put(J.obj("inicio", m.inicio, "fim", m.fim, "reps", m.reps, "categorias", new JSONArray(m.categorias)));
        return J.obj("inicio", a.inicio, "fc", fc, "series", series);
    }

    static Atividade deJson(JSONObject o) {
        Atividade a = new Atividade();
        a.inicio = o.optLong("inicio");
        JSONArray fc = o.optJSONArray("fc");
        if (fc != null) {
            a.fc = new long[fc.length() / 2][];
            for (int i = 0; i < a.fc.length; i++) a.fc[i] = new long[] {fc.optLong(2 * i), fc.optLong(2 * i + 1)};
        }
        for (JSONObject s : J.lista(o.opt("series"))) {
            Marca m = new Marca();
            m.inicio = s.optLong("inicio");
            m.fim = s.optLong("fim");
            m.reps = s.optInt("reps");
            JSONArray c = s.optJSONArray("categorias");
            for (int i = 0; c != null && i < c.length(); i++) m.categorias.add(c.optInt(i));
            a.series.add(m);
        }
        return a;
    }

    // ---------- Matching ----------

    /** How much time the workout and the activity have in common. Zero if it is not known when the workout ended. */
    static long emComum(Lyfta.Treino t, Atividade a) {
        return t.fim == null ? 0 : Math.max(0, Math.min(t.fim.toEpochMilli(), a.fim()) - Math.max(t.inicio.toEpochMilli(), a.inicio));
    }

    /** For each workout, the position of the activity closest in time (one to one), or -1. The ones that happened at the same time go first. */
    static int[] juntar(List<Lyfta.Treino> treinos, List<Atividade> garmin) {
        List<long[]> pares = new ArrayList<>();
        for (int i = 0; i < treinos.size(); i++) {
            for (int j = 0; j < garmin.size(); j++) {
                long comum = emComum(treinos.get(i), garmin.get(j)), d = comum > 0 ? -comum : Math.abs(treinos.get(i).inicio.toEpochMilli() - garmin.get(j).inicio);
                if (d <= MAX_DIFERENCA) pares.add(new long[] {d, i, j});
            }
        }
        pares.sort((x, y) -> x[0] != y[0] ? Long.compare(x[0], y[0]) : x[1] != y[1] ? Long.compare(x[1], y[1]) : Long.compare(x[2], y[2]));
        int[] saida = new int[treinos.size()];
        Arrays.fill(saida, -1);
        boolean[] usada = new boolean[garmin.size()];
        for (long[] p : pares) {
            if (saida[(int) p[1]] >= 0 || usada[(int) p[2]]) continue;
            saida[(int) p[1]] = (int) p[2];
            usada[(int) p[2]] = true;
        }
        return saida;
    }

    private static double custo(Lyfta.Serie serie, Marca marca, boolean usarReps) {
        if (usarReps) return Math.min(Math.abs(serie.reps - marca.reps) / 10.0, 1);
        String nome = serie.exercicio.toLowerCase(Locale.ROOT);
        boolean conhecida = false;
        for (int c : marca.categorias) {
            if (!PISTAS.containsKey(c)) continue;
            conhecida = true;
            for (String p : PISTAS.get(c)) if (nome.contains(p)) return -0.5;
        }
        return conhecida ? 0.3 : 0;
    }

    /**
     * (Lyfta set, watch set) pairs in order. With the same number of sets it uses the order. If any are missing or
     * left over, it picks which ones to leave out by the exercise the watch detected; the reps counted by the watch
     * are often wrong, so they are used only when no exercises were detected.
     */
    static List<int[]> alinhar(List<Lyfta.Serie> series, List<Marca> marcas) {
        int n = series.size(), m = marcas.size();
        List<int[]> pares = new ArrayList<>();
        if (n == m) {
            for (int i = 0; i < n; i++) pares.add(new int[] {i, i});
            return pares;
        }
        boolean usarReps = true;
        for (Marca marca : marcas) for (int c : marca.categorias) if (PISTAS.containsKey(c)) usarReps = false;
        double[][] t = new double[n + 1][m + 1];
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= m; j++) {
                if (i == 0 || j == 0) {
                    t[i][j] = (i == 0 && n <= m) || (j == 0 && m <= n) || i == j ? 0 : Double.POSITIVE_INFINITY;
                } else { // skips only on the longer side
                    t[i][j] = Math.min(t[i - 1][j - 1] + custo(series.get(i - 1), marcas.get(j - 1), usarReps), n > m ? t[i - 1][j] : t[i][j - 1]);
                }
            }
        }
        for (int i = n, j = m; i > 0 && j > 0; ) {
            if (t[i][j] == t[i - 1][j - 1] + custo(series.get(i - 1), marcas.get(j - 1), usarReps)) pares.add(0, new int[] {--i, --j});
            else if (n > m) i--;
            else j--;
        }
        return pares;
    }

    private static Long pico(long[][] fc, long de, long ate) {
        Long maior = null;
        for (long[] p : fc) if (p[0] >= de && p[0] <= ate && (maior == null || p[1] > maior)) maior = p[1];
        return maior;
    }

    private static Double media(long[][] fc, long de, long ate) {
        double soma = 0;
        int n = 0;
        for (long[] p : fc) {
            if (p[0] >= de && p[0] <= ate) {
                soma += p[1];
                n++;
            }
        }
        return n == 0 ? null : J.arredondar(soma / n, 0);
    }

    private static Long fcEm(long[][] fc, long instante) {
        long menor = 5001;
        Long valor = null;
        for (long[] p : fc) {
            long d = Math.abs(p[0] - instante);
            if (d < menor || (d == menor && valor != null && p[1] < valor)) {
                menor = d;
                valor = p[1];
            }
        }
        return valor;
    }

    private static double segundos(long ms) {
        return Math.rint(ms / 1000.0);
    }

    /**
     * Sets logged in the app carry the moment "Feita" (Done) was tapped: that is the end, and the start is worked out from the reps.
     * It is null for those that do not fall within what the watch recorded.
     */
    private static Marca[] toques(List<Lyfta.Serie> series, List<Integer> porToque, Atividade a) {
        Marca[] saida = new Marca[series.size()];
        long anterior = a.inicio;
        for (int i : porToque) {
            Lyfta.Serie s = series.get(i);
            long fim = Math.min(s.quando, a.fim());
            if (s.quando - fim > FOLGA_FIM || fim - anterior < ENTRE_TOQUES) continue;
            Marca m = new Marca();
            m.fim = fim;
            m.inicio = Math.max(anterior, fim - Math.max(SERIE_MIN, Math.min(SERIE_MAX, s.reps * POR_REPETICAO)));
            m.reps = s.reps;
            saida[i] = m;
            anterior = fim;
        }
        return saida;
    }

    /** The order in which the watch counted them. Lyfta's is already right; in the app it is the order of the taps, to get it right when exercises alternate. */
    private static List<Integer> ordem(List<Lyfta.Serie> series, List<Integer> lista, List<Integer> porToque, List<Marca> marcas) {
        for (Lyfta.Serie s : series) if (s.quando <= 0) return lista;
        // Going back to tick a set again leaves its tap out of place; the watch tells which of the two orders is the right one.
        return series.size() == marcas.size() && desvio(series, lista, marcas) <= desvio(series, porToque, marcas) ? lista : porToque;
    }

    /** The median time between the end of each set on the watch and the tap in the app. */
    private static long desvio(List<Lyfta.Serie> series, List<Integer> ordem, List<Marca> marcas) {
        long[] d = new long[ordem.size()];
        for (int k = 0; k < d.length; k++) d[k] = Math.abs(series.get(ordem.get(k)).quando - marcas.get(k).fim);
        Arrays.sort(d);
        return d.length == 0 ? 0 : d[d.length / 2];
    }

    static JSONObject analisar(Lyfta.Treino treino, Atividade a, ZoneId zona) {
        List<Lyfta.Serie> series = treino.series;
        List<Marca> marcas = a.series;
        int n = series.size(), m = marcas.size();
        List<Integer> lista = new ArrayList<>();
        for (int i = 0; i < n; i++) lista.add(i);
        List<Integer> porToque = new ArrayList<>(lista);
        porToque.sort((x, y) -> Long.compare(series.get(x).quando, series.get(y).quando));
        Marca[] de = toques(series, porToque, a); // when each set was
        int comToque = 0;
        for (Marca x : de) if (x != null) comToque++;
        // Just a start and an end gives a single "set" as long as the workout. With fewer than half of the sets marked
        // there is no telling which is which, so none of them gets a heart rate.
        boolean comMarcas = m > 0 && m * 2 >= n;
        // If the watch did not count the same sets, the taps tell better when each one was.
        String modo = n == m && comMarcas ? "igual" : n > 0 && comToque == n ? "app" : comMarcas ? "aproximado" : comToque > 0 && comToque * 2 >= n ? "app" : "treino";
        if (modo.equals("app")) {
            marcas = new ArrayList<>();
            for (int i : porToque) if (de[i] != null) marcas.add(de[i]);
        } else {
            de = new Marca[n];
            if (comMarcas) {
                List<Integer> ordem = ordem(series, lista, porToque, marcas);
                List<Lyfta.Serie> feitas = new ArrayList<>();
                for (int i : ordem) feitas.add(series.get(i));
                for (int[] par : alinhar(feitas, marcas)) de[ordem.get(par[0])] = marcas.get(par[1]);
            }
        }
        JSONArray linhas = new JSONArray();
        for (int i = 0; i < n; i++) {
            Marca marca = de[i];
            if (marca == null) {
                if (modo.equals("app") || modo.equals("treino")) linhas.put(linha(series.get(i)));
                continue;
            }
            int k = marcas.indexOf(marca) + 1;
            Marca seguinte = k < marcas.size() ? marcas.get(k) : null;
            Long descanso = seguinte == null ? null : seguinte.inicio - marca.fim;
            long limite = marca.fim + ATRASO_FC;
            if (seguinte != null) limite = Math.min(limite, seguinte.inicio);
            Long pico = pico(a.fc, marca.inicio, limite), depois = fcEm(a.fc, marca.fim + 60_000);
            JSONObject l = linha(series.get(i));
            J.por(l, "inicio_s", segundos(marca.inicio - a.inicio));
            J.por(l, "fim_s", segundos(marca.fim - a.inicio));
            J.por(l, "fc_media", media(a.fc, marca.inicio, marca.fim));
            J.por(l, "fc_pico", pico);
            J.por(l, "descanso_s", descanso == null ? null : segundos(descanso));
            // The drop only makes sense if the next set had not started yet.
            J.por(l, "descida_60s", pico != null && depois != null && (descanso == null || descanso >= 60_000) ? pico - depois : null);
            linhas.put(l);
        }
        JSONArray fc = new JSONArray();
        for (int i = 0; i < a.fc.length; i += Math.max(1, a.fc.length / 900)) fc.put(new JSONArray(List.of((long) segundos(a.fc[i][0] - a.inicio), a.fc[i][1])));
        boolean ha = a.fc.length > 0;
        return J.obj("titulo", treino.titulo, "data", data(treino, zona), "n_lyfta", n, "n_garmin", m,
                "modo", modo, "series", linhas,
                "duracao_s", ha ? segundos(a.fc[a.fc.length - 1][0] - a.fc[0][0]) : null, "volume", J.arredondar(treino.volume, 0), "fc", fc,
                "fc_media", media(a.fc, Long.MIN_VALUE, Long.MAX_VALUE), "fc_max", pico(a.fc, Long.MIN_VALUE, Long.MAX_VALUE));
    }

    private static JSONObject linha(Lyfta.Serie s) {
        return J.obj("exercicio", s.exercicio, "peso", s.peso, "reps", s.reps, "rm1", s.rm1(), "rir", s.rir);
    }

    static String data(Lyfta.Treino t, ZoneId zona) {
        return t.inicio.atZone(t.zona == null ? zona : t.zona).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT));
    }

    /** What the screen shows for each workout. */
    static JSONArray resumo(List<Lyfta.Treino> treinos, ZoneId zona) {
        JSONArray saida = new JSONArray();
        for (Lyfta.Treino t : treinos) {
            JSONArray series = new JSONArray();
            for (Lyfta.Serie s : t.series) {
                Double rm1 = s.rm1();
                JSONArray linha = new JSONArray().put(s.exercicio).put((Object) s.peso).put(s.reps).put(rm1 == null ? JSONObject.NULL : rm1);
                series.put(s.rir == null ? linha : linha.put((Object) s.rir));
            }
            saida.put(J.obj("data", data(t, zona), "titulo", t.titulo, "volume", J.arredondar(t.volume, 0), "series", series, "meu", t.meu));
        }
        return saida;
    }
}
