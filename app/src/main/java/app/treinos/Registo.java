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
import java.util.Iterator;
import java.util.LinkedHashMap;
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
            juntar(onde + (b.length < 3 ? " → vazio" : " → certo"), b.length < 3 ? "" : ", " + Math.max(1, b.length / 1024) + " KB");
            return b;
        } catch (IOException | RuntimeException erro) {
            juntar(onde + " → " + (erro instanceof Rede.ErroHttp e ? "erro " + e.codigo + (e.motivo == null ? "" : " " + e.motivo) : erro.getClass().getSimpleName()), "");
            throw erro;
        }
    }

    /** The address with nothing that identifies anyone: only the path is left, without the account name, workout numbers and dates. */
    static String endereco(String url) {
        return url.replaceFirst("^https://", "").replaceFirst("[?#].*", "")
                .replaceAll("/(dailySleepData|dailySummaryChart|racepredictions/daily)/[^/]+", "/$1/(conta)")
                .replaceAll("/\\d{4}-\\d\\d-\\d\\d(?=/|$)", "/(dia)").replaceAll("/\\d+(?=/|$)", "/(número)");
    }

    static void nota(String texto) {
        juntar(texto, "");
    }

    /** An error of the app itself. The type and the place are kept; the message is not, because it may carry data. */
    static void erro(String onde, Throwable erro) {
        android.util.Log.w("Treinos", onde, erro);
        String sitio = "";
        for (StackTraceElement e : erro.getStackTrace()) if (e.getClassName().startsWith("app.treinos.")) {
            sitio = " em " + e.getFileName() + ":" + e.getLineNumber();
            break;
        }
        juntar("! " + onde + ": " + erro.getClass().getSimpleName() + sitio, "");
    }

    /** An error of the page, without whatever is in quotes. */
    static void daPagina(String mensagem, int linha) {
        String limpa = mensagem.replaceAll("(?s)([\"'`])(?:(?!\\1).)*\\1?", "$1…$1"); // it may be the name of an exercise
        juntar("! página, linha " + linha + ": " + limpa.substring(0, Math.min(160, limpa.length())), "");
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
        s.append("Relatório: ").append(c.getString(R.string.nome)).append(' ').append(Dados.versao(c)).append('\n')
                .append("Telemóvel: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE)
                .append(", motor de páginas ").append(motor == null ? "?" : motor.versionName).append('\n')
                .append("Garmin: chave ").append(Chaves.existe(c, Chaves.GARMIN) ? "sim" : "não").append(", conta ")
                .append(conta.optBoolean("ligada") ? "ligada" : conta.optBoolean("recusada") ? "recusada" : "não").append(conta.isNull("pausa") ? "" : ", em pausa até às " + conta.optString("pausa")).append('\n')
                .append("Lyfta: chave ").append(Chaves.existe(c, Chaves.LYFTA) ? "sim" : "não").append('\n')
                .append("Aviso de manhã: ").append(Dados.opcoes(c).getBoolean("aviso", false) ? Trabalho.podeAvisar(c) ? "ligado" : "bloqueado pelo Android" : "desligado").append('\n')
                .append("Dados de ").append(hora(estado.optLong("quando"))).append(", última tentativa ").append(hora(estado.optLong("tentou"))).append('\n');
        JSONArray avisos = estado.optJSONArray("avisos");
        for (int i = 0; avisos != null && i < avisos.length(); i++) s.append("Aviso: ").append(avisos.optString(i)).append('\n');
        s.append("Dias com cada coisa: ").append(contar(garmin.optJSONObject("dias"))).append('\n')
                .append("Atividades: ").append(garmin.optJSONObject("atividades") == null ? 0 : garmin.optJSONObject("atividades").length())
                .append(", treinos do Lyfta: ").append(quantos(new File(pasta, Dados.LYFTA))).append(", juntos: ").append(quantos(new File(pasta, Dados.SESSOES))).append("\n\n");
        boolean registo = Dados.opcoes(c).getBoolean("registo", false);
        int meus = quantos(new File(pasta, Meus.TREINOS));
        if (registo || meus != 0) s.insert(s.length() - 1, "Registo na app: " + (registo ? "ligado" : "desligado") + ", treinos: " + meus + ", juntos: " + quantos(new File(pasta, Meus.SESSOES)) + "\n");
        String agora = texto();
        return s.append(agora.isEmpty() ? "Da última vez que a app esteve aberta:\n" + Dados.ler(new File(pasta, FICHEIRO), "nada") : agora).toString().trim() + "\n";
    }

    private static String hora(long t) {
        return t <= 0 ? "nunca" : Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.ROOT));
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
        return n.isEmpty() ? "nenhum" : n.toString().replaceAll("[{}]", "").replace('=', ' ');
    }
}
