package app.treinos;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * O que a ligação oficial não dá e só se lê entrando na conta Garmin: o stress, as fases do sono e os passos ao longo do dia, e a previsão de tempos.
 * Só faz pedidos de leitura. É o caminho da app da própria Garmin, que não o oferece a outras: pode mudar sem aviso.
 */
final class Extras {
    static final String API = "https://connectapi.garmin.com", ACESSOS = "https://diauth.garmin.com/di-oauth2-service/oauth/token";
    private static final String TROCA = API + "/di-oauth2-service/oauth/grant/service_ticket";
    /** A quem pertence o bilhete que a página para telemóvel entrega. */
    static final String SERVICO = "https://mobile.integration.garmin.com/gcm/android";
    /** A entrada do site da Garmin, de reserva: no fim segue para o endereço pedido, com o bilhete lá dentro. */
    static final String RESERVA = "https://sso.garmin.com/portal/sso/pt-PT/sign-in?clientId=GarminConnect&service=" + para("https://connect.garmin.com/app");
    private static final String[] CLIENTES = {"GARMIN_CONNECT_MOBILE_ANDROID_DI_2025Q2", "GARMIN_CONNECT_MOBILE_ANDROID_DI_2024Q4", "GARMIN_CONNECT_MOBILE_ANDROID_DI"};
    private static final Pattern BILHETE = Pattern.compile("(https://[^/?#]+[^?#]*)\\?(?:([^#]*)&)?ticket=(ST-[^&#]+)(?:&([^#]*))?(?:#.*)?");

    private final Rede rede;
    private final String autorizacao;
    private int pedidos, recusas;

    Extras(Rede rede, String acesso) {
        this.rede = rede;
        this.autorizacao = "Bearer " + acesso;
    }

    static String para(String texto) {
        try {
            return URLEncoder.encode(texto, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException erro) {
            throw new IllegalStateException(erro);
        }
    }

    static boolean daGarmin(String url) {
        return url != null && url.matches("https://([\\w-]+\\.)*garmin\\.com(:443)?([/?#].*)?");
    }

    /** {bilhete, endereço a que pertence} se este endereço da Garmin trouxer um; senão, null. */
    static String[] bilhete(String url) {
        if (!daGarmin(url)) return null;
        Matcher m = BILHETE.matcher(url);
        if (!m.matches()) return null;
        String resto = String.join("&", java.util.stream.Stream.of(m.group(2), m.group(4)).filter(x -> x != null && !x.isEmpty()).toArray(String[]::new));
        return new String[] {m.group(3), resto.isEmpty() ? m.group(1) : m.group(1) + "?" + resto};
    }

    /** A entrada que a Garmin fez para se abrir dentro de uma app: não tem cabeçalho nem fundo, e fala com a app por recados. */
    static String pagina(boolean clara) {
        return "https://sso.garmin.com/mobile/sso/pt_PT/sign-in?clientId=GCM_ANDROID_" + (clara ? "LIGHT" : "DARK") + "&service=" + para(SERVICO);
    }

    /** O que um recado dessa página quer dizer: {"bilhete", bilhete}, {"erro", texto}, {"aviso", texto}, {"acabou"}, {"sair"} ou, se não interessar, null. */
    static String[] recado(String texto) {
        Object r;
        try {
            r = new JSONTokener(texto == null ? "" : texto).nextValue();
        } catch (JSONException erro) {
            return null;
        }
        String tipo = J.texto(r, "eventType");
        if (tipo == null) return null;
        switch (tipo) {
            case "USER_AUTHENTICATED":
                String b = J.texto(r, "data.serviceTicket");
                return b != null && b.matches("ST-[^\\s&#]+") ? new String[] {"bilhete", b} : null;
            case "COMMUNICATION":
                String m = J.texto(r, "data.communication.message");
                return new String[] {"ERROR".equals(J.texto(r, "data.communication.type")) ? "erro" : "aviso", m == null ? "" : m.trim()};
            case "SESSION_EXPIRED":
                return new String[] {"acabou"};
            case "USER_EXIT":
                return new String[] {"sair"};
            default:
                return null;
        }
    }

    /** Troca o bilhete por um acesso. A Garmin vai mudando o nome com que a app se apresenta: tenta os que se conhecem. */
    static JSONObject entrar(Rede rede, String bilhete, String servico) throws IOException {
        List<String> motivos = new ArrayList<>();
        int codigo = 0;
        for (String cliente : CLIENTES) {
            try {
                return acesso(rede, cliente, "client_id=" + cliente + "&service_ticket=" + para(bilhete) + "&grant_type=" + para(TROCA) + "&service_url=" + para(servico), null);
            } catch (Rede.ErroHttp erro) {
                if (erro.codigo == 429 || erro.codigo >= 500) throw erro;
                if (codigo == 0) codigo = erro.codigo;
                motivos.add(erro.motivo == null ? String.valueOf(erro.codigo) : erro.motivo);
            }
        }
        throw new Rede.ErroHttp(codigo, String.join(", ", motivos));
    }

    /** Cada renovação dá também uma chave de renovar nova, e a antiga deixa de servir. */
    static JSONObject renovar(Rede rede, JSONObject antes) throws IOException {
        String cliente = antes.optString("cliente"), chave = J.texto(antes, "renovar");
        if (chave == null) throw new Rede.ErroHttp(401);
        return acesso(rede, cliente, "grant_type=refresh_token&client_id=" + para(cliente) + "&refresh_token=" + para(chave), antes);
    }

    private static JSONObject acesso(Rede rede, String cliente, String formulario, JSONObject antes) throws IOException {
        Object r = Rede.json(rede.enviar(ACESSOS, "Basic " + Base64.getEncoder().encodeToString((cliente + ":").getBytes(StandardCharsets.UTF_8)), formulario));
        String acesso = J.texto(r, "access_token"), chave = J.texto(r, "refresh_token");
        if (acesso == null) throw new IOException("resposta sem acesso");
        Object dentro = dentro(acesso);
        String dono = J.texto(dentro, "client_id");
        // Conta-se a duração a partir de agora: assim não importa se o relógio do telemóvel estiver errado.
        Double dura = J.num(r, 0, "expires_in"), de = J.num(dentro, 0, "iat"), ate = J.num(dentro, 0, "exp");
        if (dura == null && de != null && ate != null) dura = ate - de;
        return J.obj("acesso", acesso, "renovar", chave != null ? chave : J.texto(antes, "renovar"), "cliente", dono != null ? dono : cliente,
                "ate", System.currentTimeMillis() + (dura == null ? 3600L : dura.longValue()) * 1000, "nome", J.texto(antes, "nome"));
    }

    /** O acesso traz escrito para que app é e quanto dura. */
    private static Object dentro(String acesso) {
        String[] p = acesso.split("\\.");
        try {
            return p.length < 2 ? null : new JSONObject(new String(Base64.getUrlDecoder().decode(p[1]), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException | JSONException erro) {
            return null;
        }
    }

    private Object pedir(String caminho) throws IOException {
        pedidos++;
        try {
            return Rede.json(rede.pedir("GET", API + caminho, autorizacao));
        } catch (Rede.ErroHttp erro) {
            if (erro.codigo == 403) recusas++;
            else if (erro.codigo != 404) throw erro;
            return null; // este relógio ou esta conta não tem estes dados
        }
    }

    /** O nome interno da conta, que vai em alguns endereços. */
    String nome() throws IOException {
        Object r = Rede.json(rede.pedir("GET", API + "/userprofile-service/socialProfile", autorizacao));
        for (String n : new String[] {"displayName", "userName"}) if (J.texto(r, n) != null && !J.texto(r, n).trim().isEmpty()) return J.texto(r, n).trim();
        throw new IOException("perfil sem nome");
    }

    JSONObject dia(LocalDate dia, String nome) throws IOException {
        pedidos = recusas = 0;
        Object stress = pedir("/wellness-service/wellness/dailyStress/" + dia);
        Object sono = pedir("/wellness-service/wellness/dailySleepData/" + para(nome) + "?date=" + dia + "&nonSleepBufferMinutes=60");
        if (sono == null) sono = pedir("/sleep-service/sleep/dailySleepData?date=" + dia + "&nonSleepBufferMinutes=60"); // o endereço mais novo, com a mesma resposta
        Object passos = pedir("/wellness-service/wellness/dailySummaryChart/" + para(nome) + "?date=" + dia);
        if (recusas == pedidos) throw new Rede.ErroHttp(403); // não é falta de dados: a Garmin está a fechar a porta
        return dia(dia, stress, sono, passos, System.currentTimeMillis());
    }

    /** Stress e passos em pares [minuto do dia, valor]; fases do sono em [início, fim, nível], com 0 profundo, 1 leve, 2 REM e 3 acordado. */
    static JSONObject dia(LocalDate dia, Object stress, Object sono, Object passos, long agora) {
        Long local = Garmin.instanteLocal(J.campo(sono, "dailySleepDTO.sleepStartTimestampLocal")), geral = Garmin.instanteLocal(J.campo(sono, "dailySleepDTO.sleepStartTimestampGMT"));
        Long noite = local == null || geral == null ? null : (Long) (local - geral), desvio = Garmin.desvio(stress);
        if (desvio == null) desvio = noite;
        if (noite == null) noite = desvio;
        JSONArray fases = new JSONArray(), andar = new JSONArray();
        Double deitou = Garmin.minuto(J.campo(sono, "dailySleepDTO.sleepStartTimestampGMT"), dia, noite), levantou = Garmin.minuto(J.campo(sono, "dailySleepDTO.sleepEndTimestampGMT"), dia, noite);
        for (JSONObject x : J.lista(sono, "sleepLevels")) {
            Double a = Garmin.minuto(x.opt("startGMT"), dia, noite), b = Garmin.minuto(x.opt("endGMT"), dia, noite), nivel = J.num(x, 0, "activityLevel");
            if (a == null || b == null || nivel == null || nivel < 0 || nivel > 3) continue;
            if (deitou != null) a = Math.max(a, deitou); // o que vem antes de adormecer e depois de acordar não é sono
            if (levantou != null) b = Math.min(b, levantou);
            if (b > a) fases.put(new JSONArray().put((Object) a).put((Object) b).put((Object) nivel));
        }
        for (JSONObject x : J.lista(passos, "stepsArray")) {
            Double m = Garmin.minuto(x.opt("startGMT"), dia, desvio), n = J.num(x, 0, "steps");
            if (m != null && n != null && n > 0) andar.put(new JSONArray().put((Object) m).put((Object) n));
        }
        return J.obj("dia", dia.toString(), "lida", agora, "stress", Garmin.pares(stress, "stressValuesArray", dia, 0, desvio), "fases", fases, "passos", andar);
    }

    /** A previsão de cada dia do último ano. */
    JSONArray previsoes(LocalDate hoje, String nome) throws IOException {
        return previsoes(pedir("/metrics-service/metrics/racepredictions/daily/" + para(nome) + "?fromCalendarDate=" + hoje.minusDays(365) + "&toCalendarDate=" + hoje));
    }

    /** [dia, 5 km, 10 km, meia, maratona], em segundos, do mais antigo para o mais recente. */
    static JSONArray previsoes(Object r) {
        TreeMap<String, JSONArray> l = new TreeMap<>();
        for (JSONObject x : r instanceof JSONObject o && o.has("time5K") ? List.of(o) : J.lista(r, "racePredictions")) {
            String dia = J.texto(x, "calendarDate");
            if (dia == null || !dia.matches("\\d{4}-\\d\\d-\\d\\d.*")) continue;
            JSONArray q = new JSONArray().put(dia.substring(0, 10));
            boolean algum = false;
            for (String n : new String[] {"time5K", "time10K", "timeHalfMarathon", "timeMarathon"}) {
                Double t = J.num(x, 0, n);
                algum |= t != null && t > 0;
                q.put(t == null || t <= 0 ? JSONObject.NULL : (Object) t);
            }
            if (algum) l.put(dia.substring(0, 10), q);
        }
        return new JSONArray(l.values());
    }
}
