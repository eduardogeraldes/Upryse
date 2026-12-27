package app.treinos;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLException;
import org.json.JSONException;
import org.json.JSONTokener;

/** Internet requests. It is an interface so that the tests can use sample responses. */
interface Rede {
    byte[] pedir(String metodo, String url, String autorizacao) throws IOException;

    /** Sends a form. Used only to sign in to the Garmin account and to renew that token. */
    default byte[] enviar(String url, String autorizacao, String formulario) throws IOException {
        throw new IOException("sem envio");
    }

    /** The server answered, but with an error. */
    class ErroHttp extends IOException {
        final int codigo;
        final String motivo; // the word the server gives for the error, if it does; it never carries personal data

        ErroHttp(int codigo) {
            this(codigo, null);
        }

        ErroHttp(int codigo, String motivo) {
            super("HTTP " + codigo + (motivo == null ? "" : " " + motivo));
            this.codigo = codigo;
            this.motivo = motivo;
        }

        boolean chaveRecusada() {
            return codigo == 401 || codigo == 403;
        }
    }

    Rede REAL = new Rede() {
        @Override
        public byte[] pedir(String metodo, String url, String autorizacao) throws IOException {
            return ligar(metodo, url, autorizacao, metodo.equals("POST") ? new byte[0] : null);
        }

        @Override
        public byte[] enviar(String url, String autorizacao, String formulario) throws IOException {
            return ligar("POST", url, autorizacao, formulario.getBytes(StandardCharsets.UTF_8));
        }
    };

    private static byte[] ligar(String metodo, String url, String autorizacao, byte[] corpo) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(metodo);
            c.setConnectTimeout(20_000);
            c.setReadTimeout(40_000);
            c.setRequestProperty("Authorization", autorizacao);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("User-Agent", "treinos-android");
            if (corpo != null) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(corpo.length);
                try (OutputStream s = c.getOutputStream()) {
                    s.write(corpo);
                }
            }
            int codigo = c.getResponseCode();
            if (codigo < 200 || codigo > 299) throw new ErroHttp(codigo, corpo == null || corpo.length == 0 ? null : motivo(c));
            try (InputStream e = c.getInputStream()) {
                return ler(e);
            }
        } finally {
            c.disconnect();
        }
    }

    /** Only the word for the error, for example invalid_grant. */
    private static String motivo(HttpURLConnection c) {
        try (InputStream e = c.getErrorStream()) {
            if (e == null) return null;
            Matcher m = Pattern.compile("\"error\"\\s*:\\s*\"([\\w.-]{1,40})\"").matcher(new String(ler(e), StandardCharsets.UTF_8));
            return m.find() ? m.group(1) : null;
        } catch (IOException erro) {
            return null;
        }
    }

    static byte[] ler(InputStream e) throws IOException {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = e.read(b)) > 0; ) s.write(b, 0, n);
        return s.toByteArray();
    }

    /** No internet, or a network that gets in the way of secure connections, such as public Wi-Fi that still wants a sign-in of its own. */
    static boolean semLigacao(Exception erro) {
        return erro instanceof UnknownHostException || erro instanceof SocketException || erro instanceof SocketTimeoutException || erro instanceof SSLException;
    }

    /** Makes a request; if the server says to slow down, waits and tries again. */
    static byte[] insistir(Rede rede, String metodo, String url, String autorizacao) throws IOException {
        for (int espera : new int[] {5, 20, 60, 0}) {
            try {
                return rede.pedir(metodo, url, autorizacao);
            } catch (ErroHttp erro) {
                if (erro.codigo != 429 || espera == 0) throw erro;
                try {
                    Thread.sleep(espera * 1000L);
                } catch (InterruptedException parar) {
                    Thread.currentThread().interrupt();
                    throw erro;
                }
            }
        }
        throw new IllegalStateException();
    }

    /** JSON response, or null if it comes empty. */
    static Object json(byte[] corpo) throws IOException {
        String texto = new String(corpo, StandardCharsets.UTF_8).trim();
        if (texto.isEmpty()) return null;
        try {
            return new JSONTokener(texto).nextValue();
        } catch (JSONException erro) {
            throw new IOException("resposta inesperada", erro);
        }
    }
}
