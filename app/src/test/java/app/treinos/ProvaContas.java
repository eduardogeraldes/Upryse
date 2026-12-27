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
 * Todas as contas da app, feitas sobre respostas inventadas do Garmin e do Lyfta, contra as que estão guardadas em contas.json.
 * Se mudares uma conta de propósito, corre com «gravar» e vê o que mudou no ficheiro. Corre no computador.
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

    /** O que a app faria com estas respostas e estes treinos do relógio, tudo de uma vez. */
    static JSONObject fazer(JSONObject respostas, LocalDate hoje, List<Forca.Atividade> atividades) throws IOException, JSONException {
        Rede rede = rede(respostas);
        pedidos = 0;
        JSONObject dados = new JSONObject();
        List<String> avisos = new Garmin(rede, Garmin.entrar(rede, "k"), dados, hoje).atualizar(t -> {});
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
        // Sem séries, com uma a menos e com todas, para passar pelos três modos.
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
                .put("avisos", new JSONArray(avisos)).put("pedidos", primeira).put("curvas", curvas).put("extras", extras);
    }

    /** Escreve sempre da mesma maneira: campos por ordem alfabética, números iguais escritos iguais, uma linha por cada item das listas de cima. */
    static String escrito(Object v, int fundo) throws JSONException {
        if (v instanceof JSONObject o) {
            Map<String, String> m = new TreeMap<>();
            for (Iterator<?> i = o.keys(); i.hasNext(); ) {
                String k = (String) i.next();
                if (k.equals("lida")) continue; // a hora a que se leu, que é sempre outra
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
        // Primeiro um relógio com poucos dias; depois o mesmo com quatro meses, que já chegam para a prontidão e a forma física.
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
