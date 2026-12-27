package app.treinos;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** The calculations on the Garmin data: load, fitness, fatigue and comparison with your normal. */
final class Contas {
    private Contas() {}

    /** Edwards load: minutes in each zone multiplied by the zone's number (1 to 5). */
    static Double esforco(JSONObject a, JSONArray limites) {
        JSONArray zonas = a.optJSONArray("zonas_s");
        if (zonas != null) {
            double soma = 0;
            for (int z = 0; z < zonas.length(); z++) soma += zonas.optDouble(z) / 60 * (z + 1);
            return J.arredondar(soma, 0);
        }
        Double fc = J.num(a, 0, "fc_media");
        if (fc == null || fc == 0 || limites == null) return null;
        int zona = 0;
        for (int i = 0; i < limites.length(); i++) if (fc >= limites.optDouble(i)) zona++;
        return J.arredondar(a.optDouble("duracao_s") / 60 * zona, 0);
    }

    /** Fitness (42-day average) and fatigue (7-day average), as exponential averages. */
    static JSONArray carga(List<JSONObject> atividades, JSONArray limites, LocalDate hoje) {
        TreeMap<String, Double> porDia = new TreeMap<>();
        for (JSONObject a : atividades) {
            String inicio = a.optString("inicio");
            if (inicio.length() >= 10) porDia.merge(inicio.substring(0, 10), J.ou0(esforco(a, limites)), Double::sum);
        }
        JSONArray saida = new JSONArray();
        if (porDia.isEmpty()) return saida;
        double fisica = 0, fadiga = 0;
        for (LocalDate dia = LocalDate.parse(porDia.firstKey()); !dia.isAfter(hoje); dia = dia.plusDays(1)) {
            double v = porDia.getOrDefault(dia.toString(), 0.0);
            fisica += (v - fisica) * (1 - Math.exp(-1 / 42.0));
            fadiga += (v - fadiga) * (1 - Math.exp(-1 / 7.0));
            saida.put(J.obj("dia", dia.toString(), "carga", v, "fisica", J.arredondar(fisica, 1),
                    "fadiga", J.arredondar(fadiga, 1), "frescura", J.arredondar(fisica - fadiga, 1)));
        }
        return saida;
    }

    /** Today's value or, if there is none yet, yesterday's. */
    static Double ultimo(JSONObject dias, LocalDate hoje, String campo) {
        for (int n = 0; n < 2; n++) {
            Double v = J.num(dias.optJSONObject(hoje.minusDays(n).toString()), 4, campo);
            if (v != null) return v;
        }
        return null;
    }

    private static Double normal(JSONObject dias, LocalDate hoje, String campo) {
        double soma = 0;
        int n = 0;
        for (int k = 2; k < 30; k++) {
            Double v = J.num(dias.optJSONObject(hoje.minusDays(k).toString()), 4, campo);
            if (v != null) {
                soma += v;
                n++;
            }
        }
        return n >= 7 ? soma / n : null; // less than a week is not a "normal" yet
    }

    static String horas(double h) {
        long minutos = Math.round(h * 60);
        return Lingua.t("{0} h {1}", minutos / 60, (minutos % 60 < 10 ? "0" : "") + minutos % 60);
    }

    private static long inteiro(double v) {
        return (long) J.arredondar(v, 0);
    }

    /** Compares last night with your normal. Uses only data from today or yesterday. The name also tells the page which one it is, so it is translated only when shown. */
    static JSONArray sinais(JSONObject dias, LocalDate hoje) {
        JSONArray saida = new JSONArray();
        Double hrv = ultimo(dias, hoje, "hrv"), minimo = ultimo(dias, hoje, "hrv_min"), media = normal(dias, hoje, "hrv");
        if (hrv != null && (minimo != null || media != null)) {
            double limite = minimo != null ? minimo : media * 0.9;
            saida.put(J.obj("nome", "HRV", "bom", hrv >= limite, "texto", Lingua.t("{0} ms; o teu normal começa em {1} ms", inteiro(hrv), inteiro(limite))));
        }
        Double fc = ultimo(dias, hoje, "fc_repouso");
        media = normal(dias, hoje, "fc_repouso");
        if (fc != null && media != null)
            saida.put(J.obj("nome", "FC em repouso", "bom", fc <= media + 3, "texto", Lingua.t("{0} bpm; a tua média é {1} bpm", inteiro(fc), inteiro(media))));
        Double nota = ultimo(dias, hoje, "sono_nota"), horas = ultimo(dias, hoje, "sono");
        if (nota != null || horas != null) {
            List<String> partes = new ArrayList<>();
            if (horas != null) partes.add(Lingua.t("{0} min|horas", horas(horas)));
            if (nota != null) partes.add(Lingua.t("nota {0} em 100", inteiro(nota)));
            saida.put(J.obj("nome", "Sono", "bom", (nota == null || nota >= 70) && (horas == null || horas >= 6), "texto", String.join("; ", partes)));
        }
        return saida;
    }

    private static double[] serie(JSONObject dias, LocalDate primeiro, int n, String campo) {
        double[] v = new double[n];
        for (int i = 0; i < n; i++) {
            Double x = J.num(dias.optJSONObject(primeiro.plusDays(i).toString()), 4, campo);
            v[i] = x == null ? Double.NaN : x;
        }
        return v;
    }

    /** Mean and standard deviation of v[de..ate[, or null if there are fewer than "minimo" values. */
    private static double[] base(double[] v, int de, int ate, int minimo) {
        double soma = 0, quadrados = 0;
        int n = 0;
        for (int i = Math.max(0, de); i < ate; i++) if (!Double.isNaN(v[i])) {
            soma += v[i];
            n++;
        }
        if (n < minimo) return null;
        double media = soma / n;
        for (int i = Math.max(0, de); i < ate; i++) if (!Double.isNaN(v[i])) quadrados += (v[i] - media) * (v[i] - media);
        return new double[] {media, n < 2 ? 0 : Math.sqrt(quadrados / (n - 1))};
    }

    private static double nota(double v) {
        return J.arredondar(Math.max(0, Math.min(100, v)), 0);
    }

    /**
     * Readiness to train, from 0 to 100, for each day. A night like your usual ones gives about 70.
     * Sleep 30%, HRV 25%, recent load 20%, resting HR 15% and the previous three nights 10%; whatever is missing is shared among the rest.
     * HRV and HR are compared with your previous 60 days; the load is from the days before, so the score does not change during a workout.
     */
    static JSONArray prontidao(JSONObject dias, JSONArray carga, LocalDate hoje) {
        JSONArray saida = new JSONArray();
        LocalDate primeiro = hoje;
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) {
            String d = i.next();
            if (d.matches("\\d{4}-\\d{2}-\\d{2}") && d.compareTo(primeiro.toString()) < 0) primeiro = LocalDate.parse(d);
        }
        int n = (int) ChronoUnit.DAYS.between(primeiro, hoje) + 1;
        double[] horas = serie(dias, primeiro, n, "sono"), sono = serie(dias, primeiro, n, "sono_nota"), hrv = serie(dias, primeiro, n, "hrv"), fc = serie(dias, primeiro, n, "fc_repouso");
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(sono[i]) && !Double.isNaN(horas[i])) sono[i] = Math.min(100, horas[i] / 8 * 100);
            hrv[i] = hrv[i] > 0 ? Math.log(hrv[i]) : Double.NaN;
        }
        LocalDate inicioCarga = carga.length() == 0 ? null : LocalDate.parse(carga.optJSONObject(0).optString("dia"));
        for (int i = 0; i < n; i++) {
            LocalDate dia = primeiro.plusDays(i);
            JSONObject partes = new JSONObject(), o = J.obj("dia", dia.toString());
            if (!Double.isNaN(sono[i])) J.por(partes, "sono", nota(sono[i]));
            double[] b = base(hrv, i - 60, i, 7);
            if (b != null && !Double.isNaN(hrv[i])) J.por(partes, "hrv", nota(65 + 25 * ((hrv[i] + base(hrv, i - 6, i + 1, 1)[0]) / 2 - b[0]) / Math.max(b[1], 0.05)));
            b = base(fc, i - 60, i, 7);
            if (b != null && !Double.isNaN(fc[i])) J.por(partes, "fc", nota(65 - 25 * (fc[i] - b[0]) / Math.max(b[1], 1)));
            b = base(sono, i - 3, i, 2);
            if (b != null) J.por(partes, "historico", nota(b[0]));
            int k = inicioCarga == null ? 0 : (int) ChronoUnit.DAYS.between(inicioCarga, dia); // days of load up to yesterday
            if (k >= 14) {
                // The averages start at zero; the division corrects that while there are only a few weeks of data.
                JSONObject c = carga.optJSONObject(k - 1);
                double fisica = c.optDouble("fisica") / (1 - Math.exp(-k / 42.0)), fadiga = c.optDouble("fadiga") / (1 - Math.exp(-k / 7.0));
                if (fisica >= 3) {
                    J.por(partes, "carga", nota(100 - (fadiga / fisica - 0.75) * 80));
                    J.por(o, "fis", J.arredondar(fisica, 1));
                    J.por(o, "fad", J.arredondar(fadiga, 1));
                }
            }
            if (partes.has("sono") && (partes.has("hrv") || partes.has("fc"))) {
                double soma = 0, pesos = 0;
                String[] nomes = {"sono", "hrv", "carga", "fc", "historico"};
                int[] peso = {30, 25, 20, 15, 10};
                for (int p = 0; p < nomes.length; p++) if (partes.has(nomes[p])) {
                    soma += partes.optDouble(nomes[p]) * peso[p];
                    pesos += peso[p];
                }
                J.por(o, "nota", J.arredondar(soma / pesos, 0));
            }
            if (partes.length() == 0) continue;
            J.por(o, "partes", partes);
            saida.put(o);
        }
        return saida;
    }

    static String nivel(double nota) {
        return nota >= 85 ? Lingua.t("Em grande forma") : nota >= 65 ? Lingua.t("Pronto para treinar") : nota >= 40 ? Lingua.t("Vai com calma") : Lingua.t("Dia de recuperar");
    }

    /** "Readiness 78: ready to train", or null while there is no score for today. */
    static String frase(JSONObject dados, LocalDate hoje) {
        JSONArray p = resumo(dados, hoje).optJSONArray("prontidao");
        JSONObject u = p == null || p.length() == 0 ? null : p.optJSONObject(p.length() - 1);
        if (u == null || !u.has("nota") || !hoje.toString().equals(u.optString("dia"))) return null;
        String nivel = nivel(u.optDouble("nota"));
        return Lingua.t("Prontidão {0}: {1}", inteiro(u.optDouble("nota")), nivel.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + nivel.substring(1));
    }

    /** What the screen shows from Garmin. */
    static JSONObject resumo(JSONObject dados, LocalDate hoje) {
        JSONObject dias = dados.optJSONObject("dias"), guardadas = dados.optJSONObject("atividades");
        JSONArray limites = dados.optJSONArray("limites");
        if (dias == null) dias = new JSONObject();
        TreeMap<String, JSONObject> porDia = new TreeMap<>();
        for (Iterator<String> i = dias.keys(); i.hasNext(); ) {
            String d = i.next();
            if (dias.optJSONObject(d) != null) porDia.put(d, dias.optJSONObject(d));
        }
        JSONArray listaDias = new JSONArray(), listaAtividades = new JSONArray();
        porDia.forEach((d, v) -> {
            JSONObject o = J.obj("dia", d);
            for (Iterator<String> i = v.keys(); i.hasNext(); ) {
                String c = i.next();
                J.por(o, c, v.opt(c));
            }
            listaDias.put(o);
        });
        List<JSONObject> atividades = new ArrayList<>();
        if (guardadas != null) for (Iterator<String> i = guardadas.keys(); i.hasNext(); ) atividades.add(guardadas.optJSONObject(i.next()));
        atividades.sort((a, b) -> a.optString("inicio").compareTo(b.optString("inicio")));
        for (JSONObject a : atividades) {
            J.por(a, "carga", esforco(a, limites));
            listaAtividades.put(a);
        }
        JSONArray carga = carga(atividades, limites, hoje);
        return J.obj("dias", listaDias, "atividades", listaAtividades, "carga", carga,
                "sinais", sinais(dias, hoje), "prontidao", prontidao(dias, carga, hoje),
                "idade", dados.optJSONObject("idade"), "limites", limites, "hoje", hoje.toString());
    }
}
