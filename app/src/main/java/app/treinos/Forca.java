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

/** Junta as séries do Lyfta à frequência cardíaca do relógio. Todos os instantes estão em milissegundos. */
final class Forca {
    static final long MAX_DIFERENCA = 3 * 3600_000L; // o Lyfta tanto pode guardar a hora de início como a do fim
    static final long ATRASO_FC = 30_000; // a frequência continua a subir depois de a série acabar
    private static final Long TREINO_DE_FORCA = 20L, SERIE_ATIVA = 1L;

    /** Pistas para ligar a categoria que o Garmin adivinha, que vem em número, ao nome do exercício no Lyfta. */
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
        long[][] fc = new long[0][]; // [instante, bpm]
        List<Marca> series = new ArrayList<>();
    }

    private Forca() {}

    // ---------- Ficheiro do relógio ----------

    /** Lê o ZIP que o Garmin devolve. Devolve null se não for um treino de força. */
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
                Long dura = m.um(0), reps = m.um(3), quando = m.instante(6); // a duração vem em milissegundos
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

    // ---------- Emparelhamento ----------

    /** Para cada treino do Lyfta, a posição da atividade mais próxima no tempo (um para um), ou -1. */
    static int[] juntar(List<Lyfta.Treino> lyfta, List<Atividade> garmin) {
        List<long[]> pares = new ArrayList<>();
        for (int i = 0; i < lyfta.size(); i++) {
            for (int j = 0; j < garmin.size(); j++) {
                long d = Math.abs(lyfta.get(i).inicio.toEpochMilli() - garmin.get(j).inicio);
                if (d <= MAX_DIFERENCA) pares.add(new long[] {d, i, j});
            }
        }
        pares.sort((x, y) -> x[0] != y[0] ? Long.compare(x[0], y[0]) : x[1] != y[1] ? Long.compare(x[1], y[1]) : Long.compare(x[2], y[2]));
        int[] saida = new int[lyfta.size()];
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
     * Pares (série do Lyfta, série do relógio) por ordem. Com o mesmo número de séries usa a ordem. Se faltar ou sobrar
     * alguma, escolhe as que ficam de fora pelo exercício que o relógio detetou; as repetições contadas pelo relógio
     * falham muito, por isso só servem quando não há exercícios detetados.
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
                } else { // salta só no lado mais longo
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

    static JSONObject analisar(Lyfta.Treino treino, Atividade a, ZoneId zona) {
        List<Lyfta.Serie> series = treino.series;
        List<Marca> marcas = a.series;
        int n = series.size(), m = marcas.size();
        // Só início e fim dá uma única "série" do tamanho do treino. Com menos de metade das séries marcadas
        // não se sabe qual é qual, por isso não se atribui frequência a nenhuma.
        boolean comMarcas = m > 0 && m * 2 >= n;
        JSONArray linhas = new JSONArray();
        if (!comMarcas) for (Lyfta.Serie s : series) linhas.put(linha(s));
        for (int[] par : comMarcas ? alinhar(series, marcas) : new ArrayList<int[]>()) {
            Marca marca = marcas.get(par[1]), seguinte = par[1] + 1 < m ? marcas.get(par[1] + 1) : null;
            Long descanso = seguinte == null ? null : seguinte.inicio - marca.fim;
            long limite = marca.fim + ATRASO_FC;
            if (seguinte != null) limite = Math.min(limite, seguinte.inicio);
            Long pico = pico(a.fc, marca.inicio, limite), depois = fcEm(a.fc, marca.fim + 60_000);
            JSONObject l = linha(series.get(par[0]));
            J.por(l, "inicio_s", segundos(marca.inicio - a.inicio));
            J.por(l, "fim_s", segundos(marca.fim - a.inicio));
            J.por(l, "fc_media", media(a.fc, marca.inicio, marca.fim));
            J.por(l, "fc_pico", pico);
            J.por(l, "descanso_s", descanso == null ? null : segundos(descanso));
            // A descida só faz sentido se a série seguinte ainda não tinha começado.
            J.por(l, "descida_60s", pico != null && depois != null && (descanso == null || descanso >= 60_000) ? pico - depois : null);
            linhas.put(l);
        }
        JSONArray fc = new JSONArray();
        for (int i = 0; i < a.fc.length; i += Math.max(1, a.fc.length / 900)) fc.put(new JSONArray(List.of((long) segundos(a.fc[i][0] - a.inicio), a.fc[i][1])));
        boolean ha = a.fc.length > 0;
        return J.obj("titulo", treino.titulo, "data", data(treino, zona), "n_lyfta", n, "n_garmin", m,
                "modo", !comMarcas ? "treino" : n == m ? "igual" : "aproximado", "series", linhas,
                "duracao_s", ha ? segundos(a.fc[a.fc.length - 1][0] - a.fc[0][0]) : null, "volume", J.arredondar(treino.volume, 0), "fc", fc,
                "fc_media", media(a.fc, Long.MIN_VALUE, Long.MAX_VALUE), "fc_max", pico(a.fc, Long.MIN_VALUE, Long.MAX_VALUE));
    }

    private static JSONObject linha(Lyfta.Serie s) {
        return J.obj("exercicio", s.exercicio, "peso", s.peso, "reps", s.reps, "rm1", s.rm1());
    }

    static String data(Lyfta.Treino t, ZoneId zona) {
        return t.inicio.atZone(zona).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT));
    }

    /** O que o ecrã mostra do Lyfta. */
    static JSONArray resumo(List<Lyfta.Treino> treinos, ZoneId zona) {
        JSONArray saida = new JSONArray();
        for (Lyfta.Treino t : treinos) {
            JSONArray series = new JSONArray();
            for (Lyfta.Serie s : t.series) {
                Double rm1 = s.rm1();
                series.put(new JSONArray().put(s.exercicio).put((Object) s.peso).put(s.reps).put(rm1 == null ? JSONObject.NULL : rm1));
            }
            saida.put(J.obj("data", data(t, zona), "titulo", t.titulo, "volume", J.arredondar(t.volume, 0), "series", series));
        }
        return saida;
    }
}
