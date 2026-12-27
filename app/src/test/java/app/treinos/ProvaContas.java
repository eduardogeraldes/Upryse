package app.treinos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Every calculation in the app, done on made-up Garmin and Lyfta responses, against the ones stored in contas.json.
 * If you change a calculation on purpose, run it with "gravar" and look at what changed in the file. Runs on a computer.
 */
public class ProvaContas {
    static final Path RESPOSTAS = Path.of("src/androidTest/assets"), CERTAS = Path.of("src/test/resources/contas.json");
    static int certos, falhas, pedidos;

    static String ler(Path ficheiro) throws IOException {
        return new String(Files.readAllBytes(ficheiro), StandardCharsets.UTF_8);
    }

    static Rede rede(JSONObject respostas) {
        return (metodo, url, autorizacao) -> {
            pedidos++;
            if (url.endsWith("/token")) {
                if (!metodo.equals("POST") || !autorizacao.equals("ApiKey k")) throw new Rede.ErroHttp(401);
                return " acesso\n".getBytes(StandardCharsets.UTF_8);
            }
            if (!autorizacao.equals(url.contains("lyfta") ? "Bearer L" : "Bearer acesso")) throw new Rede.ErroHttp(401);
            Object r = respostas.opt(url);
            if (r == null) throw new IOException("pedido inesperado: " + url);
            if (r instanceof Integer codigo) {
                if (codigo == 204) return new byte[0];
                throw new Rede.ErroHttp(codigo);
            }
            return r.toString().getBytes(StandardCharsets.UTF_8);
        };
    }

    /** What the app would do with these responses and these workouts from the watch, all at once. */
    static JSONObject fazer(JSONObject respostas, LocalDate hoje, List<Forca.Atividade> atividades) throws IOException, JSONException {
        Rede rede = rede(respostas);
        pedidos = 0;
        JSONObject dados = new JSONObject();
        JSONArray avisos = new JSONArray();
        for (JSONArray a : new Garmin(rede, Garmin.entrar(rede, "k"), dados, hoje).atualizar(t -> {})) avisos.put(Lingua.ler(a));
        int primeira = pedidos;
        dados = new JSONObject(dados.toString());
        new Garmin(rede, "acesso", dados, hoje).atualizar(t -> {});
        Garmin extra = new Garmin(rede, "acesso", dados, hoje);
        extra.idade();
        JSONArray curvas = new JSONArray();
        for (int k = 0; k < 3; k++) curvas.put(extra.curvas(hoje.minusDays(k)));
        Extras conta = new Extras(rede, "acesso");
        String nome = conta.nome();
        JSONArray doDia = new JSONArray();
        for (int k = 0; k < 9; k++) doDia.put(conta.dia(hoje.minusDays(k), nome));
        JSONObject extras = new JSONObject().put("dias", doDia).put("previsoes", conta.previsoes(hoje, nome));
        ZoneId zona = ZoneId.of("UTC");
        List<Lyfta.Treino> lyfta = Lyfta.ler(rede, "L");
        // Without sets, with one missing and with all of them, to go through the three modes.
        JSONArray sessoes = new JSONArray();
        for (int tirar : new int[] {0, 1, 1000}) {
            int[] par = Forca.juntar(lyfta, atividades);
            for (int i = 0; i < par.length; i++) {
                if (par[i] < 0) continue;
                Forca.Atividade a = Forca.deJson(Forca.paraJson(atividades.get(par[i])));
                for (int k = 0; k < tirar && !a.series.isEmpty(); k++) a.series.remove(a.series.size() / 2);
                sessoes.put(Forca.analisar(lyfta.get(i), a, zona));
            }
        }
        return new JSONObject().put("garmin", Contas.resumo(dados, hoje)).put("sessoes", sessoes).put("lyfta", Forca.resumo(lyfta, zona))
                .put("avisos", avisos).put("pedidos", primeira).put("curvas", curvas).put("extras", extras);
    }

    /** Always writes the same way: fields in alphabetical order, equal numbers written alike, one line for each item of the lists above. */
    static String escrito(Object v, int fundo) throws JSONException {
        if (v instanceof JSONObject o) {
            Map<String, String> m = new TreeMap<>();
            for (Iterator<?> i = o.keys(); i.hasNext(); ) {
                String k = (String) i.next();
                if (k.equals("lida")) continue; // the time it was read, which is always different
                m.put(k, escrito(o.get(k), fundo + 1));
            }
            StringBuilder b = new StringBuilder("{");
            for (Map.Entry<String, String> e : m.entrySet()) b.append(b.length() > 1 ? "," : "").append(fundo < 3 ? "\n" : "").append(JSONObject.quote(e.getKey())).append(":").append(e.getValue());
            return b + "}";
        }
        if (v instanceof JSONArray l) {
            StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < l.length(); i++) b.append(i > 0 ? "," : "").append(fundo < 4 ? "\n" : "").append(escrito(l.get(i), fundo + 1));
            return b + "]";
        }
        if (v instanceof Number n) return n.doubleValue() == n.longValue() ? String.valueOf(n.longValue()) : String.valueOf(n.doubleValue());
        return v instanceof String s ? JSONObject.quote(s) : String.valueOf(v);
    }

    public static void main(String[] args) throws Exception {
        JSONObject respostas = new JSONObject(ler(RESPOSTAS.resolve("respostas.json")));
        Forca.Atividade treino = Forca.lerZip(Files.readAllBytes(RESPOSTAS.resolve("treino.zip")));
        LocalDate hoje = LocalDate.parse(respostas.getString("_hoje"));
        // First a watch with only a few days; then the same one with four months, which is enough for readiness and fitness.
        JSONObject contas = new JSONObject().put("poucos dias", fazer(respostas, hoje, List.of(treino)));
        JSONObject meses = new JSONObject(ler(CERTAS.resolveSibling("meses.json")));
        for (Iterator<?> i = meses.keys(); i.hasNext(); ) {
            String k = (String) i.next();
            respostas.put(k, meses.get(k));
        }
        String feito = escrito(contas.put("quatro meses", fazer(respostas, hoje, List.of()).get("garmin")), 0) + "\n";
        if (args.length > 0) {
            Files.createDirectories(CERTAS.getParent());
            Files.write(CERTAS, feito.getBytes(StandardCharsets.UTF_8));
            System.out.println("contas gravadas: " + feito.length() / 1024 + " KB");
            return;
        }
        String[] a = feito.split("\n"), b = ler(CERTAS).split("\n");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            String x = i < a.length ? a[i] : "(nada)", y = i < b.length ? b[i] : "(nada)";
            if (x.equals(y)) certos++;
            else if (++falhas <= 5) System.out.println("FALHA na linha " + (i + 1) + ": " + x + "\n    em vez de " + y);
        }
        System.out.println(certos + " linhas certas, " + falhas + " diferentes");
    }
}
