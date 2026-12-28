package app.treinos;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.webkit.WebView;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * What the app asked the internet for and what it was told, to work out what failed when something does not show up.
 * It never stores keys, the account name, workout numbers, exercises, weights or what came in the responses.
 */
final class Registo {
    private static final String FICHEIRO = "registo.txt";
    private static final int LINHAS = 80;
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

    private static final class Linha {
        int vezes;
        String hora, tamanho;
    }

    private static final Map<String, Linha> linhas = new LinkedHashMap<>(); // the most recent one goes last

    private interface Pedido {
        byte[] fazer() throws IOException;
    }

    private Registo() {}

    /** The same requests, noted down here. */
    static Rede anotar(Rede r) {
        return new Rede() {
            @Override
            public byte[] pedir(String metodo, String url, String autorizacao) throws IOException {
                return nota(url, () -> r.pedir(metodo, url, autorizacao));
            }

            @Override
            public byte[] enviar(String url, String autorizacao, String formulario) throws IOException {
                return nota(url, () -> r.enviar(url, autorizacao, formulario));
            }
        };
    }

    private static byte[] nota(String url, Pedido p) throws IOException {
        String onde = endereco(url);
        try {
            byte[] b = p.fazer();
            juntar(onde + " → " + (b.length < 3 ? Lingua.t("vazio") : Lingua.t("certo")), b.length < 3 ? "" : ", " + Math.max(1, b.length / 1024) + " KB");
            return b;
        } catch (IOException | RuntimeException erro) {
            juntar(onde + " → " + (erro instanceof Rede.ErroHttp e ? Lingua.t("erro {0}", e.codigo) + (e.motivo == null ? "" : " " + e.motivo) : erro.getClass().getSimpleName()), "");
            throw erro;
        }
    }

    /** The address with nothing that identifies anyone: only the path is left, without the account name, workout numbers and dates. */
    static String endereco(String url) {
        return url.replaceFirst("^https://", "").replaceFirst("[?#].*", "")
                .replaceAll("/(dailySleepData|dailySummaryChart|racepredictions/daily)/[^/]+", "/$1/(" + Lingua.t("conta") + ")")
                .replaceAll("/\\d{4}-\\d\\d-\\d\\d(?=/|$)", "/(" + Lingua.t("dia") + ")").replaceAll("/\\d+(?=/|$)", "/(" + Lingua.t("número") + ")");
    }

    static void nota(String texto) {
        juntar(texto, "");
    }

    /** An error of the app itself. The type and the place are kept; the message is not, because it may carry data. */
    static void erro(String onde, Throwable erro, Object... valores) {
        String frase = Lingua.t(onde, valores), tipo = erro.getClass().getSimpleName(), sitio = null;
        android.util.Log.w("Treinos", frase, erro);
        for (StackTraceElement e : erro.getStackTrace()) if (e.getClassName().startsWith("app.treinos.")) {
            sitio = e.getFileName() + ":" + e.getLineNumber();
            break;
        }
        juntar(sitio == null ? "! " + frase + ": " + tipo : Lingua.t("! {0}: {1} em {2}", frase, tipo, sitio), "");
    }

    /** An error of the page, without whatever is in quotes. */
    static void daPagina(String mensagem, int linha) {
        String limpa = mensagem.replaceAll("(?s)([\"'`])(?:(?!\\1).)*\\1?", "$1…$1"); // it may be the name of an exercise
        juntar(Lingua.t("! página, linha {0}: {1}", linha, limpa.substring(0, Math.min(160, limpa.length()))), "");
    }

    private static synchronized void juntar(String chave, String tamanho) {
        Linha l = linhas.remove(chave);
        if (l == null) l = new Linha();
        l.vezes++;
        l.hora = LocalTime.now().format(HORA);
        l.tamanho = tamanho;
        linhas.put(chave, l);
        for (Iterator<String> i = linhas.keySet().iterator(); linhas.size() > LINHAS; i.remove()) i.next();
    }

    static synchronized String texto() {
        StringBuilder s = new StringBuilder();
        linhas.forEach((chave, l) -> s.append(l.hora).append(' ').append(chave).append(l.tamanho).append(l.vezes > 1 ? " ×" + l.vezes : "").append('\n'));
        return s.toString();
    }

    static synchronized void esquecer() {
        linhas.clear();
    }

    /** Android can close the app at any moment; this way the report still says what happened last time. */
    static void guardar(Context c) {
        try {
            Dados.escrever(new File(c.getFilesDir(), FICHEIRO), texto());
        } catch (IOException erro) {
            android.util.Log.w("Treinos", "registo por guardar", erro);
        }
    }

    /** The text copied from the settings, which can be sent to whoever is helping. */
    static String relatorio(Context c) {
        PackageInfo motor = WebView.getCurrentWebViewPackage();
        File pasta = c.getFilesDir();
        JSONObject estado = Dados.objeto(new File(pasta, Dados.ESTADO)), garmin = Dados.objeto(new File(pasta, Dados.GARMIN)), conta = Conta.estado(c);
        StringBuilder s = new StringBuilder();
        linha(s, Lingua.t("Relatório: {0} {1}", c.getString(R.string.nome), Dados.versao(c)));
        linha(s, Lingua.t("Telemóvel: {0} {1}, Android {2}, motor de páginas {3}", Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, motor == null ? "?" : motor.versionName));
        linha(s, Lingua.t("Garmin: chave {0}, conta {1}", simOuNao(Chaves.existe(c, Chaves.GARMIN)), conta.optBoolean("ligada") ? Lingua.t("ligada") : conta.optBoolean("recusada") ? Lingua.t("recusada") : Lingua.t("não"))
                + (conta.isNull("pausa") ? "" : ", " + Lingua.t("em pausa até às {0}", conta.optString("pausa"))));
        linha(s, Lingua.t("Lyfta: chave {0}", simOuNao(Chaves.existe(c, Chaves.LYFTA))));
        JSONObject saude = Saude.estado(c, garmin);
        if (saude.optBoolean("ligada")) {
            linha(s, Lingua.t("Saúde Connect: dados de {0}", saude.optJSONArray("apps").length() == 0 ? "?" : String.join(", ", nomes(saude.optJSONArray("apps")))));
            linha(s, Lingua.t("Pode ler: {0}", String.join(", ", Saude.permitidas(c)).toLowerCase(Locale.ROOT)) + (Saude.pode(c, Saude.HISTORICO) ? ", +" + Lingua.t("histórico") : "") + (Saude.pode(c, Saude.FUNDO) ? ", +" + Lingua.t("com a app fechada") : ""));
        }
        linha(s, Lingua.t("Aviso de manhã: {0}", Dados.opcoes(c).getBoolean("aviso", false) && !Trabalho.podeAvisar(c) ? Lingua.t("bloqueado pelo Android") : ligado(Dados.opcoes(c).getBoolean("aviso", false))));
        linha(s, Lingua.t("Dados de {0}, última tentativa {1}", hora(estado.optLong("quando")), hora(estado.optLong("tentou"))));
        JSONArray avisos = Dados.avisos(estado);
        for (int i = 0; i < avisos.length(); i++) linha(s, Lingua.t("Aviso: {0}", avisos.optString(i)));
        linha(s, Lingua.t("Dias com cada coisa: {0}", contar(garmin.optJSONObject("dias"))));
        linha(s, Lingua.t("Atividades: {0}, treinos do Lyfta: {1}, juntos: {2}", garmin.optJSONObject("atividades") == null ? 0 : garmin.optJSONObject("atividades").length(),
                quantos(new File(pasta, Dados.LYFTA)), quantos(new File(pasta, Dados.SESSOES))));
        boolean registo = Dados.opcoes(c).getBoolean("registo", false);
        int meus = quantos(new File(pasta, Meus.TREINOS));
        if (registo || meus != 0) linha(s, Lingua.t("Registo na app: {0}, treinos: {1}, juntos: {2}", ligado(registo), meus, quantos(new File(pasta, Meus.SESSOES))));
        String agora = texto();
        s.append('\n').append(agora.isEmpty() ? Lingua.t("Da última vez que a app esteve aberta:") + "\n" + Dados.ler(new File(pasta, FICHEIRO), Lingua.t("nada")) : agora);
        return s.toString().trim() + "\n";
    }

    private static void linha(StringBuilder s, String texto) {
        s.append(texto).append('\n');
    }

    private static List<String> nomes(JSONArray l) {
        List<String> saida = new ArrayList<>();
        for (int i = 0; i < l.length(); i++) saida.add(l.optString(i));
        return saida;
    }

    private static String simOuNao(boolean sim) {
        return sim ? Lingua.t("sim") : Lingua.t("não");
    }

    private static String ligado(boolean sim) {
        return sim ? Lingua.t("ligado") : Lingua.t("desligado");
    }

    private static String hora(long t) {
        return t <= 0 ? Lingua.t("nunca") : Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(Lingua.t("dd/MM HH:mm"), Locale.ROOT));
    }

    private static int quantos(File f) {
        try {
            return new JSONArray(Dados.ler(f, "[]")).length();
        } catch (org.json.JSONException erro) {
            return -1;
        }
    }

    /** On how many days there is each value: says what is missing, without saying what the values are. */
    private static String contar(JSONObject dias) {
        Map<String, Integer> n = new TreeMap<>();
        if (dias != null) for (Iterator<String> i = dias.keys(); i.hasNext(); ) {
            JSONObject d = dias.optJSONObject(i.next());
            if (d != null) for (Iterator<String> k = d.keys(); k.hasNext(); ) {
                String nome = k.next();
                if (!d.isNull(nome)) n.merge(nome, 1, Integer::sum);
            }
        }
        return n.isEmpty() ? Lingua.t("nenhum") : n.toString().replaceAll("[{}]", "").replace('=', ' ');
    }
}
