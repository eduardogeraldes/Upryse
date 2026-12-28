package app.treinos;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The app's two languages: every sentence has its English, and what the Android side says comes out right in both. Runs on a computer. */
public class ProvaLingua {
    private static final Path APP = Path.of("src/main"), PAGINA = APP.resolve("assets/app.html"), INGLES = APP.resolve("assets/en.json");
    private static final String TEXTO = "\"((?:[^\"\\\\]|\\\\.)*)\"";
    static int certos, falhas;
    private static JSONObject en;

    static void ver(String nome, Object lido, Object certo) {
        if (String.valueOf(lido).equals(String.valueOf(certo))) certos++;
        else {
            falhas++;
            System.out.println("FALHA " + nome + ": " + lido + "\n    em vez de " + certo);
        }
    }

    // ---------- The list ----------

    /** The holes of a sentence, in order: {0}{1}. */
    private static String buracos(String frase) {
        TreeSet<String> l = new TreeSet<>();
        for (Matcher m = Pattern.compile("\\{\\d\\}").matcher(frase); m.find(); ) l.add(m.group());
        return String.join("", l);
    }

    private static String literal(String escrito) throws JSONException {
        return new JSONArray("[\"" + escrito + "\"]").getString(0);
    }

    /** Every sentence in the first value given to this function, which may be "a", or x ? "a" : "b". What is inside other brackets does not count. */
    private static void frasesDe(String codigo, String funcao, Consumer<String> com) throws JSONException {
        for (Matcher m = Pattern.compile(funcao).matcher(codigo); m.find(); ) {
            int fundo = 0, i = m.end();
            boolean dentro = false;
            StringBuilder primeiro = new StringBuilder();
            for (; i < codigo.length(); i++) {
                char x = codigo.charAt(i);
                if (dentro && x == '\\') {
                    if (fundo == 0) primeiro.append(x).append(codigo.charAt(i + 1));
                    i++;
                    continue;
                }
                if (x == '"') dentro = !dentro;
                else if (!dentro && (x == '(' || x == '[' || x == '{')) fundo++;
                else if (!dentro && (x == ')' || x == ']' || x == '}') && --fundo < 0) break;
                else if (!dentro && x == ',' && fundo == 0) break;
                if (fundo == 0) primeiro.append(x);
            }
            // What is compared, or only joined to the name of a sentence, is not a sentence to show.
            for (Matcher t = Pattern.compile("([!=]== |\\+ )?" + TEXTO).matcher(primeiro); t.find(); ) if (t.group(1) == null) com.accept(literal(t.group(2)));
        }
    }

    private static void lista() throws Exception {
        for (Iterator<?> i = en.keys(); i.hasNext(); ) {
            String pt = (String) i.next(), ingles = en.getString(pt);
            ver("os mesmos espaços em " + pt, buracos(ingles), buracos(pt));
            ver("nada por traduzir em " + pt, ingles.isEmpty() || ingles.matches("(?s).*[ãõçáéíóúâêôàÃÕÇÁÉÍÓÚÂÊÔÀ'].*"), false);
        }
        String pagina = ProvaContas.ler(PAGINA);
        Map<String, String> usadas = new TreeMap<>();
        StringBuilder tudo = new StringBuilder(pagina.replace("\\u00a0", "\u00a0"));
        frasesDe(pagina.substring(pagina.indexOf("<script>")), "\\btxt\\(", f -> usadas.put(f, "a página"));
        try (Stream<Path> l = Files.list(APP.resolve("java/app/treinos"))) {
            for (Path p : l.sorted().toList()) {
                String codigo = ProvaContas.ler(p);
                tudo.append(codigo);
                frasesDe(codigo, "\\bLingua\\.(t|n|guardada)\\(|\\bnew Recusado\\(|\\bRegisto\\.erro\\(", f -> usadas.put(f, p.getFileName().toString()));
            }
        }
        ver("há frases na página e no resto", usadas.values().stream().distinct().count() > 10 && usadas.size() > 700, true);
        usadas.forEach((frase, onde) -> ver("está em inglês, " + onde + ": " + frase, en.has(frase), true));
        for (Iterator<?> i = en.keys(); i.hasNext(); ) {
            String pt = (String) i.next(), base = pt.replace("|widget", "");
            ver("ainda se usa: " + pt, tudo.indexOf(base) >= 0 || tudo.indexOf(JSONObject.quote(base)) >= 0, true);
        }
    }

    // ---------- Sentences ----------

    private static void frases() throws JSONException {
        Lingua.usar(null);
        ver("português de origem", Lingua.atual() + " " + Lingua.t("Fechar"), "pt Fechar");
        ver("com valores", Lingua.t("{0} e {1}", "a", 2), "a e 2");
        ver("um valor pode ter de tudo", Lingua.t("{0} e {1}", "{1}$1\\", "$"), "{1}$1\\ e $");
        ver("o que distingue não se vê", Lingua.t("{0} min|horas", "7 h 32"), "7 h 32 min");
        JSONArray guardada = Lingua.guardada("Não consegui ler {0} do Garmin.", new JSONArray(List.of("o sono", "a HRV", "o peso"))), uma = Lingua.guardada("Não consegui ler {0} do Garmin.", new JSONArray(List.of("o sono")));
        guardada = new JSONArray(guardada.toString()); // it goes to a file and comes back
        ver("guardada", Lingua.ler(guardada), "Não consegui ler o sono, a HRV e o peso do Garmin.");
        ver("guardada, só uma", Lingua.ler(uma), "Não consegui ler o sono do Garmin.");
        ver("das versões antigas", Lingua.ler("Sem ligação ao Garmin."), "Sem ligação ao Garmin.");
        ver("estragada", Lingua.ler(new JSONArray()), "");

        Lingua.usar(en);
        ver("inglês", Lingua.atual() + " " + Lingua.t("Fechar"), "en Close");
        ver("com valores, em inglês", Lingua.t("{0} e {1}", "a", 2), "a and 2");
        ver("sem tradução fica em português", Lingua.t("Isto não está na lista, {0}|aqui", 3), "Isto não está na lista, 3");
        ver("guardada em português e lida em inglês", Lingua.ler(guardada), "Could not read sleep, HRV and weight from Garmin.");
        ver("das versões antigas, em inglês", Lingua.ler("Sem ligação ao Lyfta."), "Sem ligação ao Lyfta.");
        ver("com um número no meio", Lingua.ler(new JSONArray(Lingua.guardada("O {0} respondeu com um erro ({1}). Tenta mais tarde.", "Lyfta", 503).toString())), "Lyfta answered with an error (503). Try again later.");
    }

    // ---------- What is said in each language ----------

    /** A month of steady nights, and a last one that is not so good. */
    private static JSONObject mes(LocalDate hoje, boolean boa) throws JSONException {
        JSONObject dias = new JSONObject();
        for (int k = 40; k > 0; k--) dias.put(hoje.minusDays(k).toString(), new JSONObject().put("sono", 7.5).put("sono_nota", 80).put("hrv", 50 + k % 3).put("hrv_min", 44).put("fc_repouso", 50 + k % 2));
        dias.put(hoje.toString(), boa ? new JSONObject().put("sono", 8.0833).put("sono_nota", 88).put("hrv", 53).put("hrv_min", 44).put("fc_repouso", 49) : new JSONObject().put("sono", 5.1667).put("sono_nota", 55).put("hrv", 38).put("hrv_min", 44).put("fc_repouso", 58));
        return new JSONObject().put("dias", dias);
    }

    private static String sinais(JSONObject dados, LocalDate hoje) throws JSONException {
        StringBuilder s = new StringBuilder();
        for (JSONObject x : J.lista(Contas.sinais(dados.getJSONObject("dias"), hoje))) s.append(x.getString("nome")).append(x.getBoolean("bom") ? " ✓ " : " ! ").append(x.getString("texto")).append(" / ");
        return s.toString();
    }

    private static void contas() throws JSONException {
        LocalDate hoje = LocalDate.of(2026, 3, 10);
        JSONObject boa = mes(hoje, true), ma = mes(hoje, false);
        Lingua.usar(null);
        ver("sinais", sinais(ma, hoje), "HRV ! 38 ms; o teu normal começa em 44 ms / FC em repouso ! 58 bpm; a tua média é 50 bpm / Sono ! 5 h 10 min; nota 55 em 100 / ");
        ver("prontidão", Contas.frase(boa, hoje).replaceAll("\\d+", "#"), "Prontidão #: em grande forma");
        ver("prontidão em baixo", Contas.frase(ma, hoje).replaceAll("\\d+", "#"), "Prontidão #: dia de recuperar");
        String nota = Contas.frase(ma, hoje).replaceAll("\\D", "");
        Lingua.usar(en);
        // The name also says which signal it is, so it stays; the page translates it.
        ver("sinais em inglês", sinais(ma, hoje), "HRV ! 38 ms; your normal range starts at 44 ms / FC em repouso ! 58 bpm; your average is 50 bpm / Sono ! 5h 10m; score 55 out of 100 / ");
        ver("prontidão em inglês", Contas.frase(boa, hoje).replaceAll("\\d+", "#"), "Readiness #: in great shape");
        ver("prontidão em baixo, em inglês", Contas.frase(ma, hoje), "Readiness " + nota + ": recovery day");
        ver("horas", Contas.horas(8.0833) + ", " + Contas.horas(0.5), "8h 05m, 0h 30m");
        String[] niveis = {"In great shape", "Ready to train", "Take it easy", "Recovery day"};
        double[] notas = {85, 65, 40, 39};
        for (int i = 0; i < 4; i++) ver("nível " + notas[i], Contas.nivel(notas[i]), niveis[i]);
    }

    /** All of Garmin's areas fail in the same way, or only the ones whose address has this in it. */
    private static String falha(String parte) throws IOException {
        List<JSONArray> l = new Garmin((metodo, url, autorizacao) -> {
            if (parte.isEmpty() || url.contains(parte)) throw new Rede.ErroHttp(500);
            return "[]".getBytes(StandardCharsets.UTF_8);
        }, "acesso", new JSONObject(), LocalDate.of(2026, 3, 10)).atualizar(progresso::add);
        return l.isEmpty() ? "" : Lingua.ler(l.get(0));
    }

    private static final List<String> progresso = new ArrayList<>();

    private static void garmin() throws IOException {
        Lingua.usar(null);
        ver("tudo falhou", falha(""), "Não consegui ler os dados do Garmin. Tenta mais tarde.");
        ver("a HRV falhou", falha("hrv"), "Não consegui ler a HRV do Garmin.");
        ver("progresso", progresso.get(1) + progresso.get(5), "A ler o sono…A ler o VO2 máx.…");
        Lingua.usar(en);
        progresso.clear();
        ver("tudo falhou, em inglês", falha(""), "Could not read your Garmin data. Try again later.");
        ver("a HRV falhou, em inglês", falha("hrv"), "Could not read HRV from Garmin.");
        ver("progresso em inglês", String.join(" ", progresso.subList(0, 7)), "Reading the daily summary… Reading sleep… Reading HRV… Reading activities… Reading weight… Reading VO2 max… Reading heart rate zones…");
        ver("páginas de entrada", Extras.pagina(true).contains("/mobile/sso/en_US/sign-in?") && Extras.reserva().contains("/portal/sso/en-US/sign-in?"), true);
    }

    private static void treinos() throws Exception {
        Lingua.usar(en);
        File p = ProvaMeus.pasta(), q = ProvaMeus.pasta();
        JSONObject semNome = ProvaMeus.exemplo().put("titulo", " "), mau = ProvaMeus.treino("c", 1_772_000_000_000L, 1_772_000_000_000L, ProvaMeus.serie("Row", 1501, 10, 2, JSONObject.NULL));
        ver("peso errado", Meus.guardar(p, mau.toString()), "The weight in “Row” is not right.");
        ver("ilegível", Meus.guardar(p, "{") + Meus.guardar(p, null), "Could not read this workout.".repeat(2));
        ver("guardar em inglês", Meus.guardar(p, semNome.put("lingua", "en").toString()), "");
        ver("fica com o nome e a língua", Meus.ler(p).get(0).getString("titulo") + " " + Meus.ler(p).get(0).getString("lingua"), "Workout en");
        String copia = Meus.copia(p, "Upryse");
        ver("repor", Meus.repor(q, entrada(copia)), "Added 1 workout.");
        ver("a língua vai na cópia", Meus.ler(q).get(0).getString("lingua"), "en");
        ver("repor outra vez", Meus.repor(q, entrada(copia)), "These workouts were already here.");
        ver("cópia vazia", Meus.repor(q, entrada("{\"treinos\":[]}")), "This copy has no workouts.");
        ver("cópia com um que não se lê", Meus.repor(q, entrada("{\"treinos\":[1]}")), "Could not read 1 workout.");
        ver("não é uma cópia", Meus.repor(q, entrada("olá")), "This file is not a copy of your workouts.");
        for (Object l : new Object[] {"pt", "fr", 1, JSONObject.NULL}) {
            Meus.guardar(p, ProvaMeus.exemplo().put("lingua", l).toString());
            ver("só se guarda a língua quando é inglês: " + l, Meus.ler(p).get(0).has("lingua"), false);
        }
        ProvaMeus.apagarPastas();
    }

    private static ByteArrayInputStream entrada(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    private static void relatorio() throws IOException {
        Lingua.usar(en);
        Registo.esquecer();
        ver("endereço", Registo.endereco("https://x.garmin.com/a/dailySleepData/fulano?date=1"), "x.garmin.com/a/dailySleepData/(account)");
        Rede r = Registo.anotar((metodo, url, autorizacao) -> {
            if (url.endsWith("a")) throw new Rede.ErroHttp(404);
            return new byte[url.endsWith("b") ? 0 : 2048];
        });
        for (String u : new String[] {"https://x.pt/a", "https://x.pt/b", "https://x.pt/2026-03-10/12"}) try {
            r.pedir("GET", u, "");
        } catch (IOException erro) {
            ver("o erro passa", erro instanceof Rede.ErroHttp, true);
        }
        Registo.daPagina("Uncaught Error: 'Row'", 3);
        Registo.erro("conta, passo {0}", new IllegalStateException("segredo"), 2);
        ver("o que fica anotado", Registo.texto().replaceAll("(?m)^\\S+ ", "").replaceAll(":\\d+\\b", ":#"), "x.pt/a → error 404\nx.pt/b → empty\nx.pt/(day)/(number) → ok, 2 KB\n! page, line 3: Uncaught Error: '…'\n! account, step 2: IllegalStateException in ProvaLingua.java:#\n");
        Registo.esquecer();
    }

    public static void main(String[] args) throws Exception {
        en = new JSONObject(ProvaContas.ler(INGLES));
        try {
            lista();
            frases();
            contas();
            garmin();
            treinos();
            relatorio();
        } finally {
            Lingua.usar(null);
        }
        System.out.println(certos + " certos, " + falhas + " falhas");
    }
}
