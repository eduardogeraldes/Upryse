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
 * O que a app pediu à internet e o que lhe responderam, para se perceber o que falhou quando alguma coisa não aparece.
 * Nunca guarda chaves, o nome da conta, números de treinos nem o que vinha nas respostas.
 */
final class Registo {
    private static final String FICHEIRO = "registo.txt";
    private static final int LINHAS = 80;
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

    private static final class Linha {
        int vezes;
        String hora, tamanho;
    }

    private static final Map<String, Linha> linhas = new LinkedHashMap<>(); // a mais recente fica no fim

    private interface Pedido {
        byte[] fazer() throws IOException;
    }

    private Registo() {}

    /** Os mesmos pedidos, anotados aqui. */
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

    /** O endereço sem nada que identifique alguém: fica só o caminho, sem o nome da conta, os números dos treinos e as datas. */
    static String endereco(String url) {
        return url.replaceFirst("^https://", "").replaceFirst("[?#].*", "")
                .replaceAll("/(dailySleepData|dailySummaryChart|racepredictions/daily)/[^/]+", "/$1/(conta)")
                .replaceAll("/\\d{4}-\\d\\d-\\d\\d(?=/|$)", "/(dia)").replaceAll("/\\d+(?=/|$)", "/(número)");
    }

    static void nota(String texto) {
        juntar(texto, "");
    }

    /** Um erro da própria app. Fica o tipo e o sítio; a mensagem não, porque pode trazer dados. */
    static void erro(String onde, Throwable erro) {
        android.util.Log.w("Treinos", onde, erro);
        String sitio = "";
        for (StackTraceElement e : erro.getStackTrace()) if (e.getClassName().startsWith("app.treinos.")) {
            sitio = " em " + e.getFileName() + ":" + e.getLineNumber();
            break;
        }
        juntar("! " + onde + ": " + erro.getClass().getSimpleName() + sitio, "");
    }

    /** Um erro da página, sem o que estiver entre aspas. */
    static void daPagina(String mensagem, int linha) {
        String limpa = mensagem.replaceAll("\"[^\"]*\"?", "\"…\"");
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

    /** O Android pode fechar a app a qualquer momento; assim o relatório ainda diz o que se passou da última vez. */
    static void guardar(Context c) {
        try {
            Dados.escrever(new File(c.getFilesDir(), FICHEIRO), texto());
        } catch (IOException erro) {
            android.util.Log.w("Treinos", "registo por guardar", erro);
        }
    }

    /** O texto que se copia nas Definições e que se pode enviar a quem ajuda. */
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

    /** Em quantos dias há cada valor: diz o que falta, sem dizer quanto é. */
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
