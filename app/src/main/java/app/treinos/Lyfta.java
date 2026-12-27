package app.treinos;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Workouts logged in Lyfta: exercises, weights and reps. */
final class Lyfta {
    static final String API = "https://my.lyfta.app/api/v1/workouts";

    static final class Serie {
        final String exercicio, superserie;
        final double peso;
        final int reps;
        Double rir; // how many more reps they could have done; null if they did not say
        long quando; // the moment it ended, only for workouts logged in the app

        Serie(String exercicio, double peso, int reps, String superserie) {
            this.exercicio = exercicio;
            this.peso = peso;
            this.reps = reps;
            this.superserie = superserie;
        }

        /** Estimated one-rep max (Epley); above 12 reps it is not reliable. */
        Double rm1() {
            return peso != 0 && reps <= 12 ? J.arredondar(peso * (1 + reps / 30.0), 1) : null;
        }
    }

    static final class Treino {
        String titulo;
        Instant inicio, fim; // Lyfta gives only one time, so there is no end
        ZoneId zona; // where it was done; null means where the phone is now
        double volume;
        List<Serie> series = new ArrayList<>();
        JSONObject meu; // the original, if it was logged in the app
    }

    private Lyfta() {}

    private static double numero(Object v) {
        try {
            return v == null ? 0 : Double.parseDouble(v.toString().trim().replace(',', '.'));
        } catch (NumberFormatException erro) {
            return 0;
        }
    }

    /** Lyfta sends it as a number, as text or empty; outside 0 to 10 it means nothing. */
    static Double rir(Object v) {
        try {
            double n = v == null ? -1 : Double.parseDouble(v.toString().trim().replace(',', '.'));
            return n >= 0 && n <= 10 ? n : null;
        } catch (NumberFormatException erro) {
            return null;
        }
    }

    static Instant instante(String data) {
        data = data.trim().replace(' ', 'T');
        // With no time zone, Lyfta uses UTC.
        return data.matches(".*(Z|[+-]\\d\\d:?\\d\\d)$") ? OffsetDateTime.parse(data).toInstant() : LocalDateTime.parse(data).toInstant(ZoneOffset.UTC);
    }

    static List<Treino> ler(Rede rede, String chave) throws IOException {
        List<Treino> treinos = new ArrayList<>();
        for (int pagina = 1; ; pagina++) {
            Object r = Rede.json(Rede.insistir(rede, "GET", API + "?limit=100&page=" + pagina, "Bearer " + chave));
            if (!(r instanceof JSONObject o) || o.optJSONArray("workouts") == null) throw new IOException("resposta inesperada do Lyfta");
            List<JSONObject> lote = J.lista(o, "workouts");
            for (JSONObject w : lote) {
                Treino t = new Treino();
                for (JSONObject e : J.lista(w.opt("exercises"))) {
                    String nome = J.texto(e, "excercise_name"); // the error is Lyfta's
                    Object grupo = J.campo(e, "exercise_superset_id");
                    for (JSONObject s : J.lista(e.opt("sets"))) {
                        int reps = (int) numero(J.campo(s, "reps"));
                        if (reps == 0) continue;
                        Serie serie = new Serie(nome == null ? "?" : nome.trim(), numero(J.campo(s, "weight")), reps, grupo == null ? "" : grupo.toString());
                        serie.rir = rir(J.campo(s, "rir"));
                        t.series.add(serie);
                    }
                }
                String data = J.texto(w, "workout_perform_date"), titulo = J.texto(w, "title");
                if (t.series.isEmpty() || data == null || data.trim().isEmpty()) continue;
                t.titulo = titulo == null || titulo.trim().isEmpty() ? "Treino" : titulo.trim();
                t.inicio = instante(data);
                t.series = ordemDeExecucao(t.series);
                t.volume = numero(J.campo(w, "total_volume")); // it counts both dumbbells; weight x reps would give less
                if (t.volume == 0) for (Serie s : t.series) t.volume += s.peso * s.reps;
                treinos.add(t);
            }
            if (lote.isEmpty() || pagina >= o.optInt("total_pages", 1)) break;
        }
        treinos.sort((a, b) -> a.inicio.compareTo(b.inicio));
        return treinos;
    }

    /** Lyfta groups by exercise; in a superset the exercises alternate. */
    static List<Serie> ordemDeExecucao(List<Serie> series) {
        List<Serie> saida = new ArrayList<>();
        for (int i = 0; i < series.size(); ) {
            String grupo = series.get(i).superserie;
            if (grupo.isEmpty() || grupo.equals("0")) {
                saida.add(series.get(i++));
                continue;
            }
            Map<String, List<Serie>> porExercicio = new LinkedHashMap<>();
            for (; i < series.size() && series.get(i).superserie.equals(grupo); i++)
                porExercicio.computeIfAbsent(series.get(i).exercicio, k -> new ArrayList<>()).add(series.get(i));
            boolean mais = true;
            for (int volta = 0; mais; volta++) {
                mais = false;
                for (List<Serie> s : porExercicio.values()) {
                    if (volta < s.size()) {
                        saida.add(s.get(volta));
                        mais = true;
                    }
                }
            }
        }
        return saida;
    }
}
