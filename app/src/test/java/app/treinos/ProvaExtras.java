package app.treinos;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Signing in and renewing the Garmin account token, against a made-up server that checks everything it receives. Runs on a computer. */
public class ProvaExtras {
    static int certos, falhas;

    static void ver(String nome, Object lido, Object certo) {
        if (String.valueOf(lido).equals(String.valueOf(certo))) certos++;
        else {
            falhas++;
            System.out.println("FALHA " + nome + ": " + lido + " em vez de " + certo);
        }
    }

    static String jwt(String cliente, long iat, long exp) {
        Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
        return b.encodeToString("{\"alg\":\"RS256\"}".getBytes()) + "." + b.encodeToString(("{\"client_id\":\"" + cliente + "\",\"iat\":" + iat + ",\"exp\":" + exp + "}").getBytes()) + ".assinatura";
    }

    static Map<String, String> campos(String formulario) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String p : formulario.split("&")) {
            String[] q = p.split("=", 2);
            m.put(q[0], URLDecoder.decode(q[1], StandardCharsets.UTF_8));
        }
        return m;
    }

    /** A whole day, with each address answering what it is told: a number is an error, anything else is the response. */
    static String dia(Object stress, Object sono, Object sonoNovo, Object passos) {
        List<String> feitos = new ArrayList<>();
        Rede r = new Rede() {
            @Override
            public byte[] pedir(String metodo, String url, String autorizacao) throws IOException {
                Object x = url.contains("/dailyStress/2026-03-05") ? stress : url.contains("/wellness-service/wellness/dailySleepData/fulano.tal?date=2026-03-05&") ? sono
                        : url.contains("/sleep-service/sleep/dailySleepData?date=2026-03-05&nonSleepBufferMinutes=60") ? sonoNovo : url.contains("/dailySummaryChart/fulano.tal?date=2026-03-05") ? passos : 404;
                feitos.add(url.replaceFirst("^https://connectapi.garmin.com/([a-z]).*", "$1"));
                if (x instanceof Integer codigo) throw new ErroHttp(codigo);
                return x.toString().getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public byte[] enviar(String url, String autorizacao, String formulario) throws IOException {
                throw new IOException("não devia enviar nada");
            }
        };
        try {
            JSONObject d = new Extras(r, "acesso").dia(java.time.LocalDate.parse("2026-03-05"), "fulano.tal");
            return String.join("", feitos) + " " + d.getJSONArray("stress").length() + " " + d.getJSONArray("fases") + " " + d.getJSONArray("passos").length();
        } catch (IOException | org.json.JSONException erro) {
            return String.join("", feitos) + " " + erro.getMessage();
        }
    }

    /** Sleep has two addresses. The second is used only when the first does not answer, and it is a closed door only if both say so. */
    static void semLigacao() {
        for (Exception e : new Exception[] {new java.net.UnknownHostException(), new java.net.ConnectException(), new java.net.SocketTimeoutException(), new java.net.SocketException(), new javax.net.ssl.SSLHandshakeException(""), new javax.net.ssl.SSLPeerUnverifiedException("")}) {
            ver("sem ligação: " + e.getClass().getSimpleName(), Rede.semLigacao(e), true);
            int[] pedidos = {0};
            Object como;
            try {
                como = new Garmin((m, u, a) -> {
                    pedidos[0]++;
                    throw (IOException) e;
                }, "acesso", new JSONObject(), java.time.LocalDate.parse("2026-03-05")).atualizar(t -> {}).toString();
            } catch (IOException erro) {
                como = erro == e ? "para logo" : erro;
            }
            // A single slow or interrupted answer says nothing about the next ones.
            boolean insiste = e.getClass() == java.net.SocketTimeoutException.class || e.getClass() == java.net.SocketException.class;
            ver("o que se faz depois: " + e.getClass().getSimpleName() + ", " + pedidos[0] + " pedidos", insiste ? pedidos[0] > 1 && como.toString().startsWith("[[\"Não consegui ler os dados do Garmin") : pedidos[0] == 1 && como.equals("para logo"), true);
        }
        for (Exception e : new Exception[] {new IOException("resposta inesperada"), new Rede.ErroHttp(500), new IllegalStateException()}) ver("não é falta de ligação: " + e.getClass().getSimpleName(), Rede.semLigacao(e), false);
    }

    static void moradas() {
        String sono = "{\"dailySleepDTO\":{\"sleepStartTimestampGMT\":1772665200000,\"sleepStartTimestampLocal\":1772665200000,\"sleepEndTimestampGMT\":1772690400000},\"sleepLevels\":[{\"startGMT\":\"2026-03-04T23:00:00.0\",\"endGMT\":\"2026-03-05T01:00:00.0\",\"activityLevel\":1.0},{\"startGMT\":\"2026-03-05T01:00:00.0\",\"endGMT\":\"2026-03-05T06:00:00.0\",\"activityLevel\":0.0}]}";
        String fases = "[[-60,60,1],[60,360,0]]", andar = "[{\"startGMT\":\"2026-03-05T08:00:00.0\",\"steps\":120}]";
        ver("sono na primeira morada", dia(404, sono, 500, andar), "www 0 " + fases + " 1");
        ver("sono na segunda", dia(404, 404, sono, andar), "wwsw 0 " + fases + " 1");
        ver("sono recusado na primeira", dia(404, 403, sono, 403), "wwsw 0 " + fases + " 0");
        ver("sono em nenhuma", dia(404, 404, 404, andar), "wwsw 0 [] 1");
        ver("tudo recusado", dia(403, 403, 403, 403), "wwsw HTTP 403");
        ver("quase tudo recusado", dia(403, 403, 403, andar), "wwsw 0 [] 1");
        ver("um erro não passa por falta de dados", dia(404, 500, sono, andar), "ww HTTP 500");
    }

    /** Accepts only the right client and ticket; notes down each request. */
    static class Servidor implements Rede {
        final List<Map<String, String>> pedidos = new ArrayList<>();
        String cliente = "GARMIN_CONNECT_MOBILE_ANDROID_DI_2024Q4", resposta;
        int codigo;

        @Override
        public byte[] pedir(String metodo, String url, String autorizacao) throws IOException {
            throw new IOException("não devia pedir " + url);
        }

        @Override
        public byte[] enviar(String url, String autorizacao, String formulario) throws IOException {
            Map<String, String> m = campos(formulario);
            pedidos.add(m);
            ver("endereço", url, "https://diauth.garmin.com/di-oauth2-service/oauth/token");
            ver("identificação", new String(Base64.getDecoder().decode(autorizacao.replaceFirst("^Basic ", ""))), m.get("client_id") + ":");
            if (codigo != 0) throw new ErroHttp(codigo, "limite");
            if (!m.get("client_id").equals(cliente)) throw new ErroHttp(401, "invalid_client");
            return resposta.getBytes(StandardCharsets.UTF_8);
        }
    }

    static String erro(IOException e) {
        return e instanceof Rede.ErroHttp h ? h.codigo + " " + h.motivo : e.getClass().getSimpleName() + " " + e.getMessage();
    }

    interface Acao {
        JSONObject fazer() throws IOException;
    }

    static String falha(Acao a) {
        try {
            return "correu bem: " + a.fazer();
        } catch (IOException e) {
            return erro(e);
        }
    }

    public static void main(String[] args) throws Exception {
        String s = "https://mobile.integration.garmin.com/gcm/android";
        Object[][] enderecos = {
            {s + "?ticket=ST-12-abc-cas", "[ST-12-abc-cas, " + s + "]"},
            {s + "?ticket=ST-12-abc-cas#topo", "[ST-12-abc-cas, " + s + "]"},
            {s + "?a=b&ticket=ST-1&c=d", "[ST-1, " + s + "?a=b&c=d]"},
            {s + "?ticket=ST-1&c=d%20e", "[ST-1, " + s + "?c=d%20e]"},
            {"https://sso.garmin.com/sso/embed?ticket=ST-9_x", "[ST-9_x, https://sso.garmin.com/sso/embed]"},
            {Extras.pagina(true), "null"}, {Extras.pagina(false), "null"}, {Extras.reserva(), "null"}, {"https://connect.garmin.com/app?ticket=ST-7-z-cas", "[ST-7-z-cas, https://connect.garmin.com/app]"}, {s, "null"}, {s + "?ticket=", "null"}, {s + "?ticket=TGT-1", "null"}, {s + "?outroticket=ST-1", "null"}, {null, "null"}, {"", "null"}, {"about:blank", "null"},
            {"https://sso.garmin.com/?service=https%3A%2F%2Fx.garmin.com%3Fticket%3DST-1", "null"},
            {"https://sso.garmin.com/#?ticket=ST-1", "null"},
            {"http://sso.garmin.com/?ticket=ST-1", "null"}, {"https://evilgarmin.com/?ticket=ST-1", "null"}, {"https://garmin.com.evil.com/?ticket=ST-1", "null"},
            {"https://evil.com/garmin.com?ticket=ST-1", "null"}, {"https://sso.garmin.com@evil.com/?ticket=ST-1", "null"}, {"https://sso.garmin.com\\@evil.com/?ticket=ST-1", "null"},
            {"https://evil.com/?u=https://sso.garmin.com/&ticket=ST-1", "null"}, {"https://sso.garmin.com:8443/?ticket=ST-1", "null"}, {"javascript:alert(1)//https://sso.garmin.com/?ticket=ST-1", "null"},
        };
        for (Object[] e : enderecos) ver("bilhete em " + e[0], Arrays.toString(Extras.bilhete((String) e[0])), e[1]);
        for (String sim : new String[] {"https://garmin.com", "https://www.garmin.com/a", "https://sso.garmin.com?x", "https://a.b.garmin.com:443/", "https://sso.garmin.com#a"}) ver("da Garmin " + sim, Extras.daGarmin(sim), true);
        for (String nao : new String[] {"https://garmin.co", "https://garmin.com.br/", "https://xgarmin.com", "http://garmin.com", "https://garmin.com@x.com", "https://garmin.com:444/", "ftp://garmin.com", "https://GARMIN.com.evil/", "intent://sso.garmin.com/", ""}) ver("não é da Garmin " + nao, Extras.daGarmin(nao), false);

        ver("página clara", Extras.pagina(true), "https://sso.garmin.com/mobile/sso/pt_PT/sign-in?clientId=GCM_ANDROID_LIGHT&service=https%3A%2F%2Fmobile.integration.garmin.com%2Fgcm%2Fandroid");
        ver("página escura", Extras.pagina(false), "https://sso.garmin.com/mobile/sso/pt_PT/sign-in?clientId=GCM_ANDROID_DARK&service=https%3A%2F%2Fmobile.integration.garmin.com%2Fgcm%2Fandroid");
        ver("página de reserva", Extras.reserva(), "https://sso.garmin.com/portal/sso/pt-PT/sign-in?clientId=GarminConnect&service=https%3A%2F%2Fconnect.garmin.com%2Fapp");

        // The messages from the phone page.
        Object[][] recados = {
            {"{\"eventType\":\"USER_AUTHENTICATED\",\"flowName\":\"AUTHENTICATION\",\"logMessage\":\"\",\"data\":{\"serviceTicket\":\"ST-12-aB_c-cas\",\"serviceUrl\":\"" + s + "\"}}", "[bilhete, ST-12-aB_c-cas]"},
            {"{\"eventType\":\"USER_AUTHENTICATED\",\"data\":{\"serviceTicket\":null}}", "null"}, {"{\"eventType\":\"USER_AUTHENTICATED\",\"data\":{\"serviceTicket\":\"ST-1&x=2\"}}", "null"}, {"{\"eventType\":\"USER_AUTHENTICATED\",\"data\":{\"serviceTicket\":\"TGT-1\"}}", "null"}, {"{\"eventType\":\"USER_AUTHENTICATED\"}", "null"},
            {"{\"eventType\":\"COMMUNICATION\",\"data\":{\"communication\":{\"type\":\"ERROR\",\"message\":\" Palavra-passe errada. \"}}}", "[erro, Palavra-passe errada.]"}, {"{\"eventType\":\"COMMUNICATION\",\"data\":{\"communication\":{\"type\":\"WARNING\",\"message\":\"Conta bloqueada\"}}}", "[aviso, Conta bloqueada]"},
            {"{\"eventType\":\"COMMUNICATION\",\"data\":{\"communication\":{\"type\":\"ERROR\"}}}", "[erro, ]"}, {"{\"eventType\":\"COMMUNICATION\",\"data\":{}}", "[aviso, ]"},
            {"{\"eventType\":\"SESSION_EXPIRED\"}", "[acabou]"}, {"{\"eventType\":\"USER_EXIT\"}", "[sair]"}, {"{\"eventType\":\"PAGE_LOAD\",\"data\":{\"title\":\"Iniciar sessão\"}}", "null"},
            {"", "null"}, {null, "null"}, {"null", "null"}, {"lixo", "null"}, {"[1,2]", "null"}, {"{\"eventType\":3}", "null"}, {"{\"eventType\":", "null"},
        };
        for (Object[] r : recados) ver("recado " + r[0], Arrays.toString(Extras.recado((String) r[0])), r[1]);

        // Signing in: the first client name is refused, the second one works.
        Servidor v = new Servidor();
        long agora = System.currentTimeMillis();
        v.resposta = new JSONObject().put("access_token", jwt("GARMIN_CONNECT_MOBILE_ANDROID_DI_2024Q4", 1000, 1000 + 90000)).put("refresh_token", "R/1+a=").put("expires_in", 7200).put("refresh_token_expires_in", 5000000).toString();
        JSONObject a = Extras.entrar(v, "ST-1-á&b", s);
        ver("dois pedidos", v.pedidos.size(), 2);
        ver("primeiro cliente", v.pedidos.get(0).get("client_id"), "GARMIN_CONNECT_MOBILE_ANDROID_DI_2025Q2");
        ver("formulário", v.pedidos.get(1), "{client_id=GARMIN_CONNECT_MOBILE_ANDROID_DI_2024Q4, service_ticket=ST-1-á&b, grant_type=https://connectapi.garmin.com/di-oauth2-service/oauth/grant/service_ticket, service_url=" + s + "}");
        ver("acesso", a.getString("acesso").endsWith(".assinatura") + " " + a.getString("renovar") + " " + a.getString("cliente") + " " + a.has("nome"), "true R/1+a= GARMIN_CONNECT_MOBILE_ANDROID_DI_2024Q4 false");
        ver("dura o que o servidor diz", Math.abs(a.getLong("ate") - agora - 7_200_000) < 5000, true);

        // Without the duration in the response, the one written in the token counts, starting from now; with neither, one hour.
        v.resposta = new JSONObject().put("access_token", jwt("OUTRO", 5, 5 + 90000)).put("refresh_token", "R2").toString();
        a = Extras.entrar(v, "ST-2", s);
        ver("duração do próprio acesso", Math.abs(a.getLong("ate") - System.currentTimeMillis() - 90_000_000L) < 5000, true);
        ver("o cliente é o que vem no acesso", a.getString("cliente"), "OUTRO");
        v.resposta = "{\"access_token\":\"opaco\"}";
        a = Extras.entrar(v, "ST-3", s);
        ver("acesso que não se lê por dentro", Math.abs(a.getLong("ate") - System.currentTimeMillis() - 3_600_000L) < 5000 && !a.has("renovar") && a.getString("cliente").equals(v.cliente), true);
        JSONObject semChave = a;
        ver("sem chave de renovar", falha(() -> Extras.renovar(v, semChave)), "401 null");

        // Renewing: sends the key, stores the new one and keeps the account name.
        JSONObject antes = new JSONObject().put("acesso", "velho").put("renovar", "R/1+a=").put("cliente", v.cliente).put("nome", "eu próprio");
        v.pedidos.clear();
        v.resposta = "{\"access_token\":\"novo\",\"refresh_token\":\"R3\",\"expires_in\":60}";
        a = Extras.renovar(v, antes);
        ver("formulário de renovar", v.pedidos, "[{grant_type=refresh_token, client_id=" + v.cliente + ", refresh_token=R/1+a=}]");
        ver("renovado", a.getString("acesso") + " " + a.getString("renovar") + " " + a.getString("nome") + " " + a.getString("cliente"), "novo R3 eu próprio " + v.cliente);
        v.resposta = "{\"access_token\":\"novo\"}";
        ver("se não vier chave nova fica a antiga", Extras.renovar(v, antes).getString("renovar"), "R/1+a=");

        // What goes wrong.
        v.resposta = "{}";
        ver("resposta sem acesso", falha(() -> Extras.entrar(v, "ST-4", s)), "IOException resposta sem acesso");
        v.resposta = "<html>";
        ver("resposta que não é JSON", falha(() -> Extras.entrar(v, "ST-4", s)).startsWith("IOException"), true);
        v.cliente = "nenhum";
        v.pedidos.clear();
        ver("todos recusados", falha(() -> Extras.entrar(v, "ST-5", s)), "401 invalid_client, invalid_client, invalid_client");
        ver("tentou os três", v.pedidos.size(), 3);
        for (int codigo : new int[] {429, 500, 503}) {
            v.codigo = codigo;
            v.pedidos.clear();
            ver("com " + codigo + " não insiste", falha(() -> Extras.entrar(v, "ST-6", s)) + " " + v.pedidos.size(), codigo + " limite 1");
        }
        semLigacao();
        moradas();
        System.out.println(certos + " certos, " + falhas + " falhas");
    }
}
