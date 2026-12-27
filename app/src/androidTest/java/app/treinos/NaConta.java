package app.treinos;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** The Garmin account connection inside Android, against a made-up server: signing in, renewing, reading, failing and signing out. */
final class NaConta {
    static final String BOM = "ST-1-bom-cas", SEGUNDO = "GARMIN_CONNECT_MOBILE_ANDROID_DI_2024Q4";
    private final NoTelemovel t;
    private final Context c;
    private final JSONObject respostas;
    private final Servidor s;
    private final LocalDate hoje = LocalDate.now();

    NaConta(NoTelemovel t, Context c, Rede base, JSONObject respostas) {
        this.t = t;
        this.c = c;
        this.respostas = respostas;
        this.s = new Servidor(base, respostas);
    }

    /** Gives a new token at each sign-in or renewal and accepts only the latest one. Every other request goes to the usual responses. */
    static final class Servidor implements Rede {
        final Rede base;
        final JSONObject respostas;
        final List<String> lidos = Collections.synchronizedList(new ArrayList<>()), enviados = Collections.synchronizedList(new ArrayList<>());
        volatile String acesso = "nenhum", renovar = "nenhum";
        volatile int numero, codigoEnviar, codigoLer, codigoPerfil;
        volatile IOException avaria;
        volatile Runnable aMeio; // runs once, with the request already under way

        Servidor(Rede base, JSONObject respostas) {
            this.base = base;
            this.respostas = respostas;
        }

        private void parar() {
            Runnable r = aMeio;
            aMeio = null;
            if (r != null) r.run();
        }

        @Override
        public byte[] enviar(String url, String autorizacao, String f) throws IOException {
            enviados.add(f);
            parar();
            if (avaria != null) throw avaria;
            if (!url.equals(Extras.ACESSOS)) throw new ErroHttp(404);
            if (codigoEnviar != 0) throw new ErroHttp(codigoEnviar);
            if (!f.contains("client_id=" + SEGUNDO + "&") && !f.contains("client_id=" + SEGUNDO)) throw new ErroHttp(401, "invalid_client");
            if (!f.contains("service_ticket=" + BOM + "&") && !f.endsWith("refresh_token=" + renovar)) throw new ErroHttp(400, "invalid_grant");
            synchronized (this) {
                acesso = "acesso-secreto-" + ++numero;
                renovar = "renovar-secreto-" + numero;
                return ("{\"access_token\":\"" + acesso + "\",\"refresh_token\":\"" + renovar + "\",\"expires_in\":7200}").getBytes(StandardCharsets.UTF_8);
            }
        }

        @Override
        public byte[] pedir(String metodo, String url, String autorizacao) throws IOException {
            if (!url.startsWith(Extras.API)) return base.pedir(metodo, url, autorizacao);
            lidos.add(url);
            parar();
            if (avaria != null) throw avaria;
            if (!metodo.equals("GET")) throw new ErroHttp(405); // the app only reads
            if (!autorizacao.equals("Bearer " + acesso)) throw new ErroHttp(401);
            if (url.endsWith("/socialProfile") && codigoPerfil != 0) throw new ErroHttp(codigoPerfil);
            if (codigoLer != 0) throw new ErroHttp(codigoLer);
            Object r = respostas.opt(url);
            if (r == null) throw new ErroHttp(404);
            if (r instanceof Integer codigo) {
                if (codigo == 204) return new byte[0];
                throw new ErroHttp(codigo);
            }
            return r.toString().getBytes(StandardCharsets.UTF_8);
        }
    }

    private JSONObject estado() {
        return Conta.estado(c);
    }

    private String entrar(String bilhete) {
        return Conta.entrar(c, s, bilhete, Extras.SERVICO);
    }

    private void mudar(String campo, Object valor) throws Exception {
        JSONObject a = new JSONObject(Chaves.ler(c, Chaves.CONTA));
        a.put(campo, valor);
        Chaves.guardar(c, Chaves.CONTA, a.toString());
    }

    private String lido(LocalDate d) {
        return Conta.extras(c, d);
    }

    /** Compares with what the computer worked out, ignoring the difference between 3 and 3.0. */
    private static boolean iguais(Object a, Object b) {
        if (a instanceof JSONArray x && b instanceof JSONArray y) {
            if (x.length() != y.length()) return false;
            for (int i = 0; i < x.length(); i++) if (!iguais(x.opt(i), y.opt(i))) return false;
            return true;
        }
        if (a instanceof Number x && b instanceof Number y) return x.doubleValue() == y.doubleValue();
        return String.valueOf(a).equals(String.valueOf(b));
    }

    private boolean diaCerto(int k) throws Exception {
        JSONObject certo = respostas.getJSONObject("_extras").getJSONArray("dias").getJSONObject(k), x = new JSONObject(lido(hoje.minusDays(k)));
        for (Iterator<String> i = certo.keys(); i.hasNext(); ) {
            String n = i.next();
            if (!iguais(certo.get(n), x.opt(n))) return false;
        }
        return true;
    }

    private static void apagarPasta(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) x.delete();
    }

    void contas() throws Exception {
        File pasta = new File(c.getFilesDir(), Conta.EXTRAS), previsoes = new File(c.getFilesDir(), Conta.PREVISOES);
        Conta.sair(c);
        t.ver("sem conta não pede nada", estado().toString().equals("{\"ligada\":false,\"recusada\":false}") && lido(hoje).isEmpty(), estado());
        Dados.atualizar(c, s, x -> {});
        t.ver("atualizar sem conta não toca na conta", s.lidos.isEmpty() && s.enviados.isEmpty() && new JSONObject(Dados.paraEcra(c)).getJSONArray("avisos").length() == 0, s.lidos.size() + " pedidos");

        // Signing in, and what can go wrong while signing in.
        String r = entrar("ST-2-mau");
        t.ver("bilhete recusado explica-se", !Conta.ligada(c) && r.startsWith("O Garmin não deixou ligar a conta. Passo 1, erro 401 (invalid_client, invalid_grant, invalid_client)"), r);
        s.codigoEnviar = 429;
        r = entrar(BOM);
        t.ver("limite de entradas", !Conta.ligada(c) && r.contains("umas horas") && r.contains("Passo 1, erro 429"), r);
        s.codigoEnviar = 503;
        r = entrar(BOM);
        t.ver("Garmin em baixo", !Conta.ligada(c) && r.contains("Passo 1, erro 503"), r);
        s.codigoEnviar = 0;
        s.avaria = new java.net.UnknownHostException();
        r = entrar(BOM);
        t.ver("entrar sem rede", !Conta.ligada(c) && r.equals("Sem ligação ao Garmin. Tenta outra vez."), r);
        s.avaria = null;
        s.codigoPerfil = 403;
        r = entrar(BOM);
        t.ver("perfil recusado", !Conta.ligada(c) && r.contains("Passo 2, erro 403"), r);
        s.codigoPerfil = 0;
        s.enviados.clear();
        s.aMeio = () -> Conta.esquecer(c);
        r = entrar(BOM);
        t.ver("cancelar a meio não deixa a conta ligada", !Conta.ligada(c) && "A ligação foi cancelada.".equals(r), r);
        s.enviados.clear();
        r = entrar(BOM);
        t.ver("entra, ao segundo nome de app", r == null && Conta.ligada(c) && s.enviados.size() == 2 && estado().toString().equals("{\"ligada\":true,\"recusada\":false}"), r == null ? estado() : r);
        String disco = Dados.ler(new File(c.getDataDir(), "shared_prefs/chaves.xml"), "");
        t.ver("acesso cifrado no disco", disco.contains("\"conta\"") && !disco.contains("secreto") && !Dados.ler(new File(c.getDataDir(), "shared_prefs/opcoes.xml"), "").contains("secreto"), disco.length() + " caracteres");
        t.ver("o ecrã não recebe o acesso", !Dados.paraEcra(c).contains("secreto"), true);

        // The week and the predictions.
        s.lidos.clear();
        Dados.atualizar(c, s, x -> {});
        int primeira = s.lidos.size(), certos = 0;
        String errados = "";
        for (int k = 0; k < 7; k++) if (diaCerto(k)) certos++; else errados += " " + k;
        JSONObject ecra = new JSONObject(Dados.paraEcra(c));
        t.ver("lê a semana, igual às contas do computador", certos == 7 && primeira == 23, certos + " de 7 dias" + errados + ", " + primeira + " pedidos");
        t.ver("previsão de tempos", iguais(respostas.getJSONObject("_extras").get("previsoes"), ecra.getJSONObject("previsoes").get("dias")) && ecra.getJSONObject("conta").getBoolean("ligada"), ecra.getJSONObject("previsoes").getJSONArray("dias").length() + " dias");
        s.lidos.clear();
        Dados.atualizar(c, s, x -> {});
        t.ver("logo a seguir não volta a pedir", s.lidos.isEmpty(), s.lidos.size());
        t.ver("dia antigo aberto no ecrã", Conta.pedir(c, s, hoje.minusDays(8)) == null && diaCerto(8), s.lidos.size() + " pedidos");
        t.ver("aberto outra vez não pede", Conta.pedir(c, s, hoje.minusDays(8)) == null && s.lidos.size() == 4, s.lidos.size());
        r = Conta.pedir(c, s, hoje.minusDays(40));
        t.ver("dia sem nada não é erro", r == null && new JSONObject(lido(hoje.minusDays(40))).getJSONArray("stress").length() == 0, r == null ? "vazio" : r);

        // Renewing.
        mudar("ate", System.currentTimeMillis() - 1000);
        String antes = s.renovar;
        s.enviados.clear();
        apagarPasta(pasta);
        r = Conta.pedir(c, s, hoje.minusDays(1));
        t.ver("acesso acabado renova-se", r == null && diaCerto(1) && s.enviados.size() == 1 && s.enviados.get(0).contains(antes) && !s.renovar.equals(antes), s.enviados.size() + " renovações");
        s.enviados.clear();
        mudar("ate", System.currentTimeMillis() + 5 * 60_000);
        r = Conta.pedir(c, s, hoje.minusDays(2));
        t.ver("perto do fim renova-se, com a chave nova", r == null && diaCerto(2) && s.enviados.size() == 1 && Conta.ligada(c), r == null ? s.enviados.size() : r);
        s.enviados.clear();
        s.codigoEnviar = 500;
        mudar("ate", System.currentTimeMillis() + 5 * 60_000);
        r = Conta.pedir(c, s, hoje.minusDays(3));
        t.ver("se não conseguir renovar a tempo, usa o que ainda serve", r == null && diaCerto(3) && Conta.ligada(c), r == null ? "lido" : r);
        s.codigoEnviar = 0;
        s.enviados.clear();
        mudar("ate", System.currentTimeMillis() + 7_000_000);
        mudar("acesso", "outro");
        r = Conta.pedir(c, s, hoje.minusDays(4));
        t.ver("acesso recusado antes do tempo renova-se uma vez", r == null && diaCerto(4) && s.enviados.size() == 1, r == null ? s.enviados.size() : r);
        s.enviados.clear();
        apagarPasta(pasta);
        mudar("ate", 0);
        List<Thread> fios = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            LocalDate d = hoje.minusDays(k);
            fios.add(new Thread(() -> Conta.pedir(c, s, d)));
        }
        for (Thread f : fios) f.start();
        for (Thread f : fios) f.join(60_000);
        t.ver("quatro pedidos ao mesmo tempo renovam uma só vez", s.enviados.size() == 1 && diaCerto(0) && diaCerto(1) && diaCerto(2) && diaCerto(3), s.enviados.size());

        // Errors while reading: what is already here stays, and the rest of the app does not notice.
        s.codigoLer = 500;
        r = Conta.pedir(c, s, hoje.minusDays(6));
        t.ver("erro do Garmin a ler", "O Garmin respondeu com um erro (500). Tenta mais tarde.".equals(r) && lido(hoje.minusDays(6)).isEmpty() && !estado().has("pausa"), r);
        s.codigoLer = 0;
        s.avaria = new java.net.SocketTimeoutException();
        r = Conta.pedir(c, s, hoje.minusDays(6));
        t.ver("sem rede a ler", "Sem ligação ao Garmin.".equals(r) && lido(hoje.minusDays(6)).isEmpty(), r);
        s.avaria = null;
        for (int codigo : new int[] {429, 403}) {
            s.codigoLer = codigo;
            r = Conta.pedir(c, s, hoje.minusDays(6));
            s.codigoLer = 0;
            s.lidos.clear();
            String outra = Conta.pedir(c, s, hoje.minusDays(6));
            Conta.atualizar(c, s, x -> {});
            t.ver("com " + codigo + " faz uma pausa e não insiste", r != null && r.matches("O Garmin está a limitar os pedidos desta parte\\. Volto a tentar às \\d\\d:\\d\\d\\.") && r.equals(outra) && s.lidos.isEmpty() && estado().getString("pausa").matches("\\d\\d:\\d\\d") && Conta.ligada(c), r);
            Dados.opcoes(c).edit().putLong("conta_pausa", System.currentTimeMillis() - 1).commit();
            r = Conta.pedir(c, s, hoje.minusDays(6));
            t.ver("no fim da pausa volta a ler", r == null && diaCerto(6) && !estado().has("pausa"), r == null ? "lido" : r);
            new File(pasta, hoje.minusDays(6) + ".json").delete();
        }
        Dados.opcoes(c).edit().putLong("conta_pausa", System.currentTimeMillis() + 90 * 86_400_000L).commit();
        t.ver("um relógio errado não prende a pausa", !estado().has("pausa"), estado());
        previsoes.delete();
        apagarPasta(pasta);
        s.codigoLer = 500;
        Dados.atualizar(c, s, x -> {});
        ecra = new JSONObject(Dados.paraEcra(c));
        t.ver("a conta a falhar não estraga a atualização", ecra.getJSONArray("avisos").length() == 0 && ecra.getJSONObject("garmin").getJSONArray("dias").length() > 0 && Conta.ligada(c), ecra.getJSONArray("avisos"));
        s.codigoLer = 0;
        s.aMeio = () -> Conta.sair(c);
        Conta.pedir(c, s, hoje);
        t.ver("sair a meio de um pedido não deixa nada para trás", lido(hoje).isEmpty() && !Conta.ligada(c) && estado().toString().equals("{\"ligada\":false,\"recusada\":false}"), estado());

        // Garmin stops renewing: the app says so, and what was already read stays.
        entrar(BOM);
        Conta.atualizar(c, s, x -> {});
        mudar("ate", 0);
        mudar("renovar", "velha");
        new File(pasta, hoje.minusDays(3) + ".json").delete();
        r = Conta.pedir(c, s, hoje.minusDays(3));
        ecra = new JSONObject(Dados.paraEcra(c));
        t.ver("ligação que deixou de valer", "O Garmin pediu para entrares outra vez na conta.".equals(r) && estado().toString().equals("{\"ligada\":false,\"recusada\":true}") && diaCerto(1) && ecra.getJSONObject("previsoes").getJSONArray("dias").length() > 0, r + " " + estado());
        r = entrar(BOM);
        t.ver("entrar outra vez resolve", r == null && !estado().getBoolean("recusada") && Conta.pedir(c, s, hoje.minusDays(3)) == null && diaCerto(3), estado());
        Conta.sair(c);
        t.ver("desligar apaga tudo o que veio da conta", !Conta.ligada(c) && lido(hoje).isEmpty() && !previsoes.exists() && pasta.list().length == 0 && new JSONObject(Dados.paraEcra(c)).getJSONObject("garmin").getJSONArray("dias").length() > 0, estado());

        // The report for asking for help: it says what happened, with nothing about the person using the app.
        entrar(BOM);
        Registo.esquecer();
        Rede anotada = Registo.anotar(s);
        Dados.atualizar(c, anotada, x -> {});
        s.codigoLer = 500;
        Conta.pedir(c, anotada, hoje.minusDays(40));
        s.codigoLer = 0;
        mudar("ate", 0);
        apagarPasta(pasta);
        Conta.pedir(c, anotada, hoje);
        r = Registo.relatorio(c);
        t.ver("relatório diz o que se passou", r.startsWith("Relatório: " + c.getString(R.string.nome) + " " + Dados.versao(c)) && r.contains("Garmin: chave sim, conta ligada") && r.contains("dailyStress/(dia) → certo") && r.contains("dailyStress/(dia) → erro 500") && r.contains("dailySleepData/(conta) → certo") && r.contains("diauth.garmin.com") && r.contains("fc_repouso"), r.length() + " caracteres");
        String fuga = "";
        for (String x : new String[] {"secret", BOM, "a b", "a%20b", "outro", "ApiKey", "Bearer", "displayName"}) if (r.contains(x)) fuga += x + "; ";
        if (r.matches("(?s).*\\d{4}-\\d\\d-\\d\\d.*")) fuga += "datas; ";
        t.ver("relatório sem chaves, nomes nem datas", fuga.isEmpty(), fuga.isEmpty() ? r.split("\n").length + " linhas" : fuga);
        android.util.Log.i("Relatorio", r);
        boolean havia = !lido(hoje).isEmpty();
        Dados.apagarTudo(c);
        t.ver("apagar tudo também apaga a conta", havia && !Conta.ligada(c) && lido(hoje).isEmpty() && !previsoes.exists() && !Dados.ler(new File(c.getDataDir(), "shared_prefs/chaves.xml"), "").contains("conta"), estado());
    }

    // ---------------------------------------------------------------- the sign-in window

    private interface Condicao {
        boolean vale() throws Exception;
    }

    private static boolean esperar(int segundos, Condicao x) throws Exception {
        for (long fim = System.currentTimeMillis() + segundos * 1000L; System.currentTimeMillis() < fim; Thread.sleep(300)) if (x.vale()) return true;
        return x.vale();
    }

    private static WebView pagina(Activity a) {
        View v = ((ViewGroup) a.findViewById(R.id.area)).getChildAt(0);
        return v instanceof WebView w ? w : null;
    }

    private String painel(Activity a) throws Exception {
        String[] r = new String[1];
        t.runOnMainSync(() -> r[0] = a.findViewById(R.id.painel).getVisibility() != View.VISIBLE ? "" : ((TextView) a.findViewById(R.id.texto)).getText() + (a.findViewById(R.id.outra).getVisibility() == View.VISIBLE ? " [Tentar outra vez]" : " […]"));
        return r[0];
    }

    /** A made-up page in place of Garmin's, which after a moment does whatever it is told. */
    private void fingirCom(Activity a, String codigo) {
        t.runOnMainSync(() -> pagina(a).loadDataWithBaseURL("https://sso.garmin.com/mobile/sso/pt_PT/sign-in", "<h1 id=ola>Entrar</h1><script>document.cookie='sessao=1;path=/';localStorage.x=1;setTimeout(()=>{" + codigo + "},300)</script>", "text/html", "utf-8", null));
    }

    private void fingir(Activity a, String destino) {
        fingirCom(a, "location.href='" + destino + "'");
    }

    /** The message the real page leaves for the app; right after the ticket, it moves on to another address. */
    private void fingirRecado(Activity a, String tipo, JSONObject dados) {
        fingirCom(a, "GMNEventHandler.handleEvent(JSON.stringify(" + J.obj("eventType", tipo, "flowName", "AUTHENTICATION", "logMessage", "", "data", dados) + "));" + (tipo.equals("USER_AUTHENTICATED") ? "location.href='/portal/sso/embed'" : ""));
    }

    private static JSONObject bilhete(boolean bom) {
        return J.obj("serviceTicket", bom ? BOM : "ST-9-mau", "serviceUrl", Extras.SERVICO);
    }

    private static JSONObject conversa(String tipo, String texto) {
        return J.obj("communication", J.obj("type", tipo, "message", texto, "confirmationText", "OK"));
    }

    /** What the dialog says, with the buttons it has; empty if there is none. */
    private String caixa(Entrar e) {
        String[] r = {""};
        t.runOnMainSync(() -> {
            if (e.aviso == null || !e.aviso.isShowing()) return;
            r[0] = ((TextView) e.aviso.findViewById(android.R.id.message)).getText().toString();
            for (int b : new int[] {android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEUTRAL}) if (e.aviso.getButton(b).getVisibility() == View.VISIBLE) r[0] += " [" + e.aviso.getButton(b).getText() + "]";
        });
        return r[0];
    }

    private String rotulo(Activity a, int id) {
        String[] r = new String[1];
        t.runOnMainSync(() -> r[0] = a.findViewById(id).isShown() ? ((TextView) a.findViewById(id)).getText().toString() : "(escondido)");
        return r[0];
    }

    private String endereco(Activity a) {
        String[] r = new String[1];
        t.runOnMainSync(() -> r[0] = String.valueOf(pagina(a).getUrl()));
        return r[0];
    }

    // ---------------------------------------------------------------- the real app, with these responses

    private final List<Activity> abertas = Collections.synchronizedList(new ArrayList<>());
    private volatile Activity aFrente;
    private volatile int criadas;

    private final Application.ActivityLifecycleCallbacks olho = new Application.ActivityLifecycleCallbacks() {
        @Override public void onActivityCreated(Activity a, Bundle b) { criadas++; abertas.add(a); }
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityResumed(Activity a) { aFrente = a; }
        @Override public void onActivityPaused(Activity a) { if (aFrente == a) aFrente = null; }
        @Override public void onActivityStopped(Activity a) {}
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        @Override public void onActivityDestroyed(Activity a) { abertas.remove(a); }
    };

    /** The window of this kind that is alive now: Android may have recreated the one that was opened. */
    private <T extends Activity> T viva(Class<T> tipo) {
        synchronized (abertas) {
            for (int i = abertas.size() - 1; i >= 0; i--) if (tipo.isInstance(abertas.get(i))) return tipo.cast(abertas.get(i));
        }
        return null;
    }

    private String js(String codigo) throws Exception {
        MainActivity a = viva(MainActivity.class);
        if (a == null || ((ViewGroup) a.findViewById(android.R.id.content)).getChildCount() == 0) return "(fechada)";
        return t.js((WebView) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0), codigo);
    }

    private Entrar abrirEntrada() throws Exception {
        esperar(90, () -> js("typeof redesenhar === 'function' && !!document.querySelector('nav button')").equals("true")); // changing the theme recreates the screen
        js("ir('Hoje'); abrir('definicoes'); document.querySelector('#conta .principal').click(); 1");
        esperar(60, () -> aFrente instanceof Entrar);
        Entrar e = viva(Entrar.class);
        if (e == null) throw new IllegalStateException("a janela de entrada não abriu: " + js("document.body.innerText.slice(0, 300)"));
        return e;
    }

    private void foto(String nome) throws Exception {
        t.waitForIdleSync();
        Thread.sleep(1500);
        Bitmap b = t.getUiAutomation().takeScreenshot();
        if (b == null) return;
        try (FileOutputStream f = new FileOutputStream(new File(c.getExternalFilesDir(null), nome + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }

    /** With the keyboard open, the footer moves out of the way and all the space goes to the page; when it closes, the footer comes back. */
    private void teclado(Activity e, String foto) throws Exception {
        // The field is inside the page: the page says where it is, and the test taps there with a finger.
        String[] xy = {""};
        esperar(20, () -> (xy[0] = t.js(pagina(e), "(function(){var c=document.querySelector('input[type=password]');if(!c)return '';c.scrollIntoView({block:'center'});var b=c.getBoundingClientRect();"
                + "return Math.round((b.left+b.width/2)*devicePixelRatio)+' '+Math.round((b.top+b.height/2)*devicePixelRatio)})()")).matches("\\d+ \\d+"));
        int[] canto = new int[2];
        t.runOnMainSync(() -> pagina(e).getLocationOnScreen(canto));
        String[] q = xy[0].split(" ");
        t.comando("input tap " + (canto[0] + Integer.parseInt(q[0])) + " " + (canto[1] + Integer.parseInt(q[1])));
        boolean saiu = esperar(20, () -> rotulo(e, R.id.mudar).equals("(escondido)"));
        Thread.sleep(1500);
        foto(foto);
        t.comando("input keyevent 4"); // with the keyboard open, "back" only closes it
        boolean voltou = esperar(20, () -> !rotulo(e, R.id.mudar).equals("(escondido)"));
        t.ver("o teclado aberto não tapa a página", saiu && voltou && aFrente == e, xy[0] + ", " + saiu + ", " + voltou);
    }

    /** What is on the phone's clipboard. */
    private String colado() {
        String[] r = {""};
        t.runOnMainSync(() -> {
            android.content.ClipData d = c.getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
            if (d != null && d.getItemCount() > 0) r[0] = String.valueOf(d.getItemAt(0).getText());
        });
        return r[0];
    }

    private boolean fechou(Activity a) throws Exception {
        return esperar(60, () -> !abertas.contains(a));
    }

    private static String endereco(boolean bom) {
        return "https://connect.garmin.com/app?ticket=" + (bom ? BOM : "ST-9-mau");
    }

    /** The service the app said the last ticket belongs to. */
    private String servico() throws Exception {
        String ultimo = s.enviados.get(s.enviados.size() - 1);
        return java.net.URLDecoder.decode(ultimo.replaceFirst(".*service_url=([^&]*).*", "$1"), "UTF-8");
    }

    /** With real, opens Garmin's actual page; the phone needs a network. */
    void janela(boolean real) throws Exception {
        Rede verdadeira = Dados.rede;
        Dados.rede = s;
        Application app = (Application) c.getApplicationContext();
        app.registerActivityLifecycleCallbacks(olho);
        t.verJanelas();
        t.comando("cmd statusbar collapse");
        t.comando("settings put secure show_ime_with_hard_keyboard 1"); // the emulator thinks it has a keyboard attached
        try {
            Conta.sair(c);
            Dados.atualizar(c, s, x -> {});
            t.startActivitySync(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            t.ver("a app abre", esperar(180, () -> js("document.body.innerText").contains("Esta semana")), true);
            if (real) verdadeira();
            else {
                entrada();
                recuperacao();
            }
        } finally {
            Dados.rede = verdadeira;
            app.unregisterActivityLifecycleCallbacks(olho);
        }
    }

    /** The sign-in window with the app in English. With real, Garmin's two actual pages; the phone needs a network. */
    void emIngles(boolean real) throws Exception {
        Rede verdadeira = Dados.rede;
        Dados.rede = s;
        Application app = (Application) c.getApplicationContext();
        app.registerActivityLifecycleCallbacks(olho);
        Lingua.mudar(c, Lingua.EN);
        try {
            Conta.sair(c);
            Entrar e = (Entrar) t.startActivitySync(new Intent(c, Entrar.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            String[] fechar = new String[1];
            t.runOnMainSync(() -> fechar[0] = e.getTitle() + " / " + e.findViewById(R.id.fechar).getContentDescription() + " / " + ((TextView) e.findViewById(R.id.outra)).getText());
            t.ver("os textos da janela", fechar[0].equals("Sign in to Garmin / Close / Try again") && rotulo(e, R.id.titulo).equals("Sign in to Garmin") && rotulo(e, R.id.nota).equals("This page is Garmin’s. The app does not see your password.") && rotulo(e, R.id.mudar).equals("Not working? Use Garmin’s other page"), fechar[0] + " / " + rotulo(e, R.id.nota) + " / " + rotulo(e, R.id.mudar));
            if (real) {
                for (String parte : new String[] {"/mobile/sso/en-US/", "/portal/sso/en-US/"}) { // the app asks for en_US in the first one, and the page itself changes it
                    emendarEmulador(e);
                    boolean abriu = esperar(180, () -> pagina(e) != null && t.js(pagina(e), "document.querySelectorAll('input[type=password]').length").equals("1"));
                    Thread.sleep(3000);
                    String texto = t.js(pagina(e), "document.body.innerText").replaceAll("\\s*\n\\s*", " | ");
                    t.ver("a página da Garmin abre em inglês, " + parte, abriu && painel(e).isEmpty() && endereco(e).contains(parte) && texto.matches("(?is).*sign in.*") && !texto.matches("(?is).*(palavra-passe|sessão).*"),
                            (abriu ? "abriu" : "NÃO ABRIU") + " em " + Registo.endereco(endereco(e)) + " " + painel(e) + " " + texto);
                    foto("real-en" + parte.split("/")[1]);
                    t.runOnMainSync(() -> e.findViewById(R.id.mudar).performClick());
                }
            } else {
                esperar(120, () -> painel(e).contains("[Tentar outra vez]")); // the test phone cannot reach Garmin
                t.ver("página que não abre", painel(e).startsWith("Could not open Garmin’s page. Check your internet connection and try again."), painel(e));
                fingirRecado(e, "SESSION_EXPIRED", new JSONObject());
                esperar(30, () -> !caixa(e).isEmpty());
                t.ver("se a página expirar", caixa(e).equals("It took too long and Garmin asks you to start again. [OK]"), caixa(e));
                esperar(120, () -> painel(e).contains("[Tentar outra vez]"));
                fingirRecado(e, "COMMUNICATION", conversa("ERROR", ""));
                esperar(30, () -> caixa(e).startsWith("Garmin did not"));
                t.ver("palavra-passe errada", caixa(e).equals("Garmin did not accept it. Check your email and password. [OK] [Use the other page]"), caixa(e));
                t.runOnMainSync(() -> e.aviso.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick());
                t.ver("a outra página", esperar(30, () -> endereco(e).equals(Extras.reserva())) && endereco(e).contains("/en-US/") && rotulo(e, R.id.mudar).equals("Back to the first page"), endereco(e) + " " + rotulo(e, R.id.mudar));
                esperar(120, () -> painel(e).contains("[Tentar outra vez]"));
                String[] frases = {"Garmin did not let the app connect to your account. Step 1, error 401 (invalid_client, invalid_grant, invalid_client).", "Garmin is limiting sign-ins. Try again in a few hours. Step 1, error 429.", "Garmin is having problems. Try again later. Step 1, error 503."};
                int[] codigos = {0, 429, 503};
                for (int i = 0; i < 3; i++) {
                    s.codigoEnviar = codigos[i];
                    String certa = frases[i] + " [Tentar outra vez]";
                    fingirRecado(e, "USER_AUTHENTICATED", bilhete(false));
                    esperar(60, () -> painel(e).equals(certa));
                    t.ver("bilhete recusado, " + codigos[i], painel(e).equals(certa), painel(e));
                    foto("entrar-en-" + codigos[i]);
                }
                s.codigoEnviar = 0;
                s.avaria = new java.net.UnknownHostException();
                fingirRecado(e, "USER_AUTHENTICATED", bilhete(true));
                esperar(60, () -> painel(e).startsWith("No connection"));
                t.ver("sem rede", painel(e).equals("No connection to Garmin. Try again. [Tentar outra vez]"), painel(e));
                s.avaria = null;
            }
            t.runOnMainSync(e::finish);
        } finally {
            Dados.rede = verdadeira;
            app.unregisterActivityLifecycleCallbacks(olho);
        }
    }

    private void entrada() throws Exception {
        js("abreM('stress'); 1");
        t.ver("sem conta há um convite", js("document.getElementById('pagina').innerText").contains("Ver o stress hora a hora"), true);
        Entrar e = abrirEntrada();
        t.ver("o botão abre a janela da Garmin", e != null, e == null ? "não abriu" : ((TextView) e.findViewById(R.id.sitio)).getText());
        // The test phone cannot reach Garmin: the same as having no internet.
        boolean falhou = esperar(120, () -> painel(e).contains("[Tentar outra vez]"));
        t.ver("página que não abre explica-se", falhou && painel(e).startsWith("Não consegui abrir a página da Garmin."), painel(e));
        foto("entrar-sem-rede");
        fingirRecado(e, "USER_AUTHENTICATED", bilhete(false));
        esperar(60, () -> painel(e).contains("Passo 1"));
        t.ver("bilhete recusado", painel(e).contains("Passo 1, erro 401") && painel(e).contains("[Tentar outra vez]") && !Conta.ligada(c), painel(e));
        foto("entrar-recusado");
        WebView velha = pagina(e);
        String bolacha = CookieManager.getInstance().getCookie("https://sso.garmin.com/");
        t.runOnMainSync(() -> e.findViewById(R.id.outra).performClick());
        t.ver("tentar outra vez começa do zero", pagina(e) != velha && String.valueOf(bolacha).contains("sessao=1") && esperar(20, () -> CookieManager.getInstance().getCookie("https://sso.garmin.com/") == null), bolacha + " -> " + CookieManager.getInstance().getCookie("https://sso.garmin.com/"));
        esperar(120, () -> painel(e).contains("[Tentar outra vez]"));

        // Other sites do not open in here, and get nothing.
        for (String fora : new String[] {"https://example.com/?ticket=" + BOM, "http://sso.garmin.com/?ticket=" + BOM, "intent://sso.garmin.com/#Intent;scheme=https;end", "https://garmin.com.example.com/"}) {
            int enviados = s.enviados.size();
            fingir(e, fora);
            Thread.sleep(3000);
            t.ver("não sai da Garmin: " + fora.replaceFirst("\\?.*", ""), t.js(pagina(e), "location.host + ' ' + document.getElementById('ola').textContent").equals("sso.garmin.com Entrar") && s.enviados.size() == enviados && aFrente == e && !Conta.ligada(c), t.js(pagina(e), "location.host"));
        }
        t.ver("a página só pode deixar recados", t.js(pagina(e), "[typeof Android, typeof GMNEventHandler, typeof GMNEventHandler.handleEvent, typeof GMNEventHandler.getClass, typeof GMNEventHandler.toString()].join()").matches("undefined,object,function,undefined,.*"), t.js(pagina(e), "typeof GMNEventHandler.getClass"));

        // Messages from the page: errors are shown, the rest does nothing.
        int antesDeles = s.enviados.size();
        fingirRecado(e, "COMMUNICATION", conversa("ERROR", "Início de sessão inválido. (As palavras-passe são <b>sensíveis</b> a maiúsculas.)"));
        esperar(30, () -> !caixa(e).isEmpty());
        t.ver("palavra-passe errada diz-se", caixa(e).equals("Início de sessão inválido. (As palavras-passe são sensíveis a maiúsculas.) [OK] [Usar outra página]"), caixa(e));
        foto("entrar-erro");
        fingirRecado(e, "COMMUNICATION", conversa("INFO", "Enviámos um código novo."));
        esperar(30, () -> caixa(e).startsWith("Enviámos"));
        t.ver("um aviso não oferece outra página", caixa(e).equals("Enviámos um código novo. [OK]"), caixa(e));
        t.runOnMainSync(() -> e.aviso.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick());
        String painelAntes = painel(e); // the "could not open" one from the earlier attempt is still there
        fingirCom(e, "['', 'lixo', 'null', '[1]', '{}', '{\"eventType\":5}', '{\"eventType\":\"PAGE_LOAD\"}', '{\"eventType\":\"USER_AUTHENTICATED\"}', '{\"eventType\":\"USER_AUTHENTICATED\",\"data\":{\"serviceTicket\":\"TGT-1\"}}', '{\"eventType\":\"COMMUNICATION\",\"data\":{}}'].forEach(x => GMNEventHandler.handleEvent(x)); GMNEventHandler.handleEvent(null)");
        Thread.sleep(3000);
        t.ver("recados sem sentido não fazem nada", caixa(e).isEmpty() && painel(e).equals(painelAntes) && s.enviados.size() == antesDeles && aFrente == e, caixa(e) + painel(e));
        WebView comTempo = pagina(e);
        fingirRecado(e, "SESSION_EXPIRED", new JSONObject());
        esperar(30, () -> !caixa(e).isEmpty());
        t.ver("se a página expirar, começa outra vez", pagina(e) != comTempo && caixa(e).startsWith("Passou demasiado tempo") && caixa(e).endsWith("começares outra vez. [OK]"), caixa(e));

        // The keyboard. The "could not open" panel moves out of the way, as it does when there is a network.
        esperar(120, () -> painel(e).contains("[Tentar outra vez]"));
        t.runOnMainSync(() -> {
            e.aviso.dismiss();
            e.findViewById(R.id.painel).setVisibility(View.GONE);
            pagina(e).loadDataWithBaseURL("https://sso.garmin.com/mobile/sso/pt_PT/sign-in", "<meta name=viewport content='width=device-width'><h1 id=ola>Entrar</h1><input type=password style='font-size:30px;width:90%'>", "text/html", "utf-8", null);
        });
        teclado(e, "entrar-teclado");

        // Garmin's other page.
        t.ver("há uma página de reserva", rotulo(e, R.id.mudar).equals("Não funciona? Usa a outra página da Garmin"), rotulo(e, R.id.mudar));
        fingirRecado(e, "COMMUNICATION", conversa("ERROR", ""));
        esperar(30, () -> caixa(e).startsWith("A Garmin não aceitou"));
        t.runOnMainSync(() -> e.aviso.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick());
        t.ver("o aviso de erro leva à outra página", esperar(30, () -> endereco(e).equals(Extras.reserva())) && rotulo(e, R.id.mudar).equals("Voltar à primeira página"), endereco(e));
        esperar(120, () -> painel(e).contains("[Tentar outra vez]"));
        fingir(e, endereco(false));
        esperar(60, () -> painel(e).contains("Passo 1"));
        t.ver("o bilhete da outra página vem no endereço", painel(e).contains("Passo 1, erro 401") && servico().equals("https://connect.garmin.com/app"), servico());
        t.runOnMainSync(() -> e.findViewById(R.id.mudar).performClick());
        t.ver("e dá para voltar à primeira", esperar(30, () -> endereco(e).startsWith("https://sso.garmin.com/mobile/sso/pt_PT/sign-in?clientId=GCM_ANDROID_LIGHT&")) && painel(e).isEmpty(), endereco(e));
        esperar(120, () -> painel(e).contains("[Tentar outra vez]"));
        fingir(e, "https://sso.garmin.com.example.com/");
        Thread.sleep(2500);

        // Rotating the phone halfway through does not lose the page.
        WebView antes = pagina(e);
        t.runOnMainSync(() -> e.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        Thread.sleep(4000);
        t.ver("rodar o telemóvel não recomeça", viva(Entrar.class) == e && pagina(e) == antes && t.js(antes, "document.getElementById('ola').textContent").equals("Entrar"), true);
        t.runOnMainSync(() -> e.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        Thread.sleep(3000);

        // Going to the email for a code and coming back. Here the app was first opened the way the installer opens it, not from its icon.
        irEVoltar(e, antes, "aberta pelo instalador");

        // Now for real.
        fingirRecado(e, "USER_AUTHENTICATED", bilhete(true));
        t.ver("entra e fecha a janela", fechou(e) && Conta.ligada(c) && servico().equals(Extras.SERVICO), Conta.estado(c) + " " + servico());
        t.ver("não fica nenhuma sessão da Garmin", CookieManager.getInstance().getCookie("https://sso.garmin.com/") == null, CookieManager.getInstance().getCookie("https://sso.garmin.com/"));
        t.ver("as definições mostram a conta ligada", esperar(60, () -> js("document.getElementById('conta').innerText").contains("Ligados ✓")), js("document.getElementById('conta').innerText").split("\n")[0]);
        foto("definicoes");
        esperar(60, () -> !lido(hoje.minusDays(6)).isEmpty() && new File(c.getFilesDir(), Conta.PREVISOES).exists());
        Thread.sleep(1500);
        String ontem = "mais(HOJE,-1)";
        for (String[] q : new String[][] {{"stress", ontem, "Como foi o dia"}, {"sono", "HOJE", "Das "}, {"passos", ontem, "Hora a hora"}, {"tempos", "null", "5 km"}}) {
            js("ir('Hoje'); abreM('" + q[0] + "', " + q[1] + "); 1");
            boolean ha = esperar(40, () -> Integer.parseInt(js("document.querySelectorAll('#pagina svg.g').length")) > 0 && js("document.getElementById('pagina').innerText").contains(q[2]) && js("document.querySelectorAll('[data-aler]').length").equals("0"));
            t.ver("gráfico novo: " + q[0], ha, js("[...document.querySelectorAll('#pagina h2')].map(x => x.textContent).slice(0, 3).join(', ')"));
            foto(q[0]);
        }
        js("ir('Atividades'); 1");
        foto("atividades");
        t.ver("previsão de tempos em Atividades", js("document.getElementById('pagina').innerText").contains("Previsão de tempos"), true);
        js("ir('Hoje'); 1");
        foto("hoje");
        js("abrir('definicoes'); [...document.querySelectorAll('#pagina button')].find(x => x.textContent === 'Copiar relatório').click(); 1");
        boolean copiado = esperar(20, () -> colado().startsWith("Relatório: " + c.getString(R.string.nome)));
        t.ver("copiar o relatório", copiado && colado().contains("Garmin: chave sim, conta ligada") && !colado().contains("secret"), colado().split("\n")[0]);
        js("document.querySelector('#conta .simples').click(); document.querySelector('#conta .simples').click(); 1");
        t.ver("desligar nas definições", esperar(20, () -> !Conta.ligada(c)) && lido(hoje).isEmpty() && js("document.querySelectorAll('#conta .principal').length").equals("1"), Conta.estado(c));
    }

    /**
     * The emulator's processor gives −1 for bit operations with "undefined", which give 0 on a phone, and Garmin's page stays blank.
     * This gives it a 0 to start from. On a real phone it changes nothing.
     */
    private void emendarEmulador(Activity e) {
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.post(new Runnable() {
            private int vezes;
            @Override public void run() {
                WebView v = pagina(e);
                if (v != null) v.evaluateJavascript("(()=>{let u;if(location.host&&(u|0)!==0&&!('flags' in Object.prototype))Object.defineProperty(Object.prototype,'flags',{value:0,writable:true,configurable:true})})()", null);
                if (vezes++ < 900 && !e.isDestroyed()) h.postDelayed(this, 100);
            }
        });
    }

    /** The real page. What is typed into it stays here: the response to signing in is made up, and the request never leaves the phone. */
    private void verdadeira() throws Exception {
        for (boolean escuro : new boolean[] {false, true}) {
            t.comando("cmd uimode night " + (escuro ? "yes" : "no"));
            Thread.sleep(4000);
            String tema = escuro ? "escuro" : "claro", preenche = "const p=(q,v)=>{const i=document.querySelector(q);i.value=v;i.dispatchEvent(new Event('input',{bubbles:true}));i.dispatchEvent(new Event('change',{bubbles:true}))};p('input[type=email],input[name=email]','ninguem@example.com');p('input[type=password]','nao-e-uma-palavra-passe');1";
            Entrar e = abrirEntrada();
            emendarEmulador(e);
            boolean abriu = esperar(180, () -> pagina(e) != null && t.js(pagina(e), "document.querySelectorAll('input[type=password]').length").equals("1"));
            Thread.sleep(3000);
            t.ver("a página verdadeira abre, tema " + tema, abriu && painel(e).isEmpty() && caixa(e).isEmpty() && endereco(e).contains(escuro ? "GCM_ANDROID_DARK" : "GCM_ANDROID_LIGHT"), t.js(pagina(e), "document.body.innerText").replaceAll("\\s*\n\\s*", " | "));
            foto("real-" + tema);
            Fingida f = new Fingida(e);
            t.runOnMainSync(() -> pagina(e).setWebViewClient(f));
            t.js(pagina(e), preenche);
            Thread.sleep(1500);
            f.resposta = "{\"serviceURL\":null,\"serviceTicketId\":null,\"responseStatus\":{\"type\":\"INVALID_USERNAME_PASSWORD\",\"message\":\"generalLoginInvalidUsernameOrPassword\",\"httpStatus\":\"UNAUTHORIZED\"}}";
            f.codigo = 401;
            t.js(pagina(e), "document.querySelector('button[type=submit]').click(); 1");
            esperar(60, () -> !caixa(e).isEmpty());
            t.ver("palavra-passe errada na página verdadeira, tema " + tema, f.apanhados == 1 && caixa(e).startsWith("Início de sessão inválido") && !Conta.ligada(c), f.apanhados + " pedidos, " + caixa(e));
            foto("real-erro-" + tema);
            t.runOnMainSync(() -> e.aviso.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick());
            if (!escuro) {
                teclado(e, "real-teclado");
            }
            f.resposta = "{\"serviceURL\":\"" + Extras.SERVICO + "\",\"serviceTicketId\":\"" + BOM + "\",\"responseStatus\":{\"type\":\"SUCCESSFUL\",\"message\":\"\",\"httpStatus\":\"OK\"},\"customerMfaInfo\":null,\"consentTypeList\":null}";
            f.codigo = 200;
            t.js(pagina(e), preenche);
            Thread.sleep(1500);
            t.js(pagina(e), "document.querySelector('button[type=submit]').click(); 1");
            t.ver("entrar na página verdadeira liga a conta, tema " + tema, fechou(e) && Conta.ligada(c) && f.apanhados == 2, f.apanhados + " pedidos, " + Conta.estado(c));
            t.ver("não fica nenhuma sessão da Garmin, tema " + tema, esperar(20, () -> CookieManager.getInstance().getCookie("https://sso.garmin.com/") == null), CookieManager.getInstance().getCookie("https://sso.garmin.com/") == null);
            Conta.sair(c);
            js("redesenhar(); 1");
        }
        t.comando("cmd uimode night no");
        Thread.sleep(3000);
        Entrar e = abrirEntrada();
        t.runOnMainSync(() -> e.findViewById(R.id.mudar).performClick());
        emendarEmulador(e);
        boolean abriu = esperar(180, () -> pagina(e) != null && t.js(pagina(e), "document.querySelectorAll('input[type=password]').length").equals("1"));
        Thread.sleep(3000);
        t.ver("a página de reserva abre", abriu && painel(e).isEmpty() && endereco(e).contains("/portal/sso/pt-PT/"), t.js(pagina(e), "document.body.innerText").replaceAll("\\s*\n\\s*", " | "));
        foto("real-reserva");
        t.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        fechou(e);
    }

    /** Sits between the real page and the network: it answers the sign-in request itself, and lets the rest through. */
    private static final class Fingida extends android.webkit.WebViewClient {
        private final android.webkit.WebViewClient antes;
        volatile String resposta;
        volatile int codigo, apanhados;

        Fingida(Activity a) {
            android.webkit.WebViewClient[] x = new android.webkit.WebViewClient[1];
            CountDownLatch l = new CountDownLatch(1);
            a.runOnUiThread(() -> {
                x[0] = pagina(a).getWebViewClient();
                l.countDown();
            });
            try {
                l.await();
            } catch (InterruptedException erro) {
                throw new IllegalStateException(erro);
            }
            antes = x[0];
        }

        @Override
        public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, android.webkit.WebResourceRequest r) {
            if (!r.getMethod().equals("POST") || !r.getUrl().getPath().contains("/api/")) return null;
            if (r.getUrl().getPath().endsWith("/login")) apanhados++;
            return new android.webkit.WebResourceResponse("application/json", "utf-8", codigo, codigo == 200 ? "OK" : "Unauthorized", new java.util.HashMap<>(), new java.io.ByteArrayInputStream(resposta.getBytes(StandardCharsets.UTF_8)));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) { return antes.shouldOverrideUrlLoading(v, r); }
        @Override public void onPageStarted(WebView v, String url, Bitmap i) { antes.onPageStarted(v, url, i); }
        @Override public void doUpdateVisitedHistory(WebView v, String url, boolean x) { antes.doUpdateVisitedHistory(v, url, x); }
        @Override public void onReceivedError(WebView v, android.webkit.WebResourceRequest r, android.webkit.WebResourceError e) { antes.onReceivedError(v, r, e); }
        @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) { return antes.onRenderProcessGone(v, d); }
    }

    private void irEVoltar(Activity e, WebView antes, String como) throws Exception {
        for (String por : new String[] {"ícone", "notificação"}) {
            if (por.equals("notificação")) { // a real one, opened from Android's list of notifications
                Dados.opcoes(c).edit().putBoolean("aviso", true).putBoolean("por_confirmar", true).commit();
                Trabalho.confirmar(c);
            }
            t.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
            boolean saiu = esperar(30, () -> aFrente == null);
            Thread.sleep(1500);
            if (por.equals("ícone")) t.comando("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n " + c.getPackageName() + "/app.treinos.MainActivity");
            else {
                t.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS);
                saiu &= t.tocarTexto("O aviso de manhã está ligado", 60);
            }
            boolean voltou = esperar(40, () -> aFrente == e && abertas.size() == 2);
            Thread.sleep(2500); // and stays
            t.ver("voltar pelo ícone ou aviso não perde a página: " + por + ", " + como, saiu && voltou && aFrente == e && pagina(e) == antes && abertas.size() == 2 && t.js(antes, "document.getElementById('ola').textContent").equals("Entrar"), saiu + ", " + aFrente + ", " + abertas.size() + " janelas, " + criadas + " criadas");
        }
    }

    private void recuperacao() throws Exception {
        // Opened from the icon from the start.
        MainActivity velha = viva(MainActivity.class);
        t.runOnMainSync(velha::finish);
        fechou(velha);
        t.comando("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n " + c.getPackageName() + "/app.treinos.MainActivity");
        esperar(120, () -> js("document.body.innerText").contains("Esta semana"));
        Entrar e0 = abrirEntrada();
        esperar(120, () -> painel(e0).contains("[Tentar outra vez]"));
        fingir(e0, "https://sso.garmin.com.example.com/");
        Thread.sleep(2500);
        irEVoltar(e0, pagina(e0), "aberta pelo ícone");
        t.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        fechou(e0);

        // Closing before finishing: it does not stay connected behind your back.
        Entrar e = abrirEntrada();
        CountDownLatch espera = new CountDownLatch(1);
        s.aMeio = () -> {
            try {
                espera.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException erro) {
                Thread.currentThread().interrupt();
            }
        };
        fingir(e, endereco(true));
        boolean aLigar = esperar(60, () -> painel(e).startsWith("A ligar a conta"));
        foto("entrar-a-ligar");
        t.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        boolean fechou = fechou(e);
        espera.countDown();
        Thread.sleep(3000);
        t.ver("voltar atrás a meio cancela", aLigar && fechou && !Conta.ligada(c) && aFrente instanceof MainActivity, Conta.estado(c));

        // Going back without doing anything.
        Entrar e2 = abrirEntrada();
        esperar(120, () -> painel(e2).contains("[Tentar outra vez]"));
        t.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        t.ver("voltar atrás fecha a janela", fechou(e2) && !Conta.ligada(c) && esperar(20, () -> aFrente instanceof MainActivity), true);

        // Android shuts down the page engine, for example when memory runs out.
        Entrar e3 = abrirEntrada();
        esperar(120, () -> painel(e3).contains("[Tentar outra vez]"));
        fingir(e3, "https://sso.garmin.com/nada");
        Thread.sleep(2500);
        t.runOnMainSync(() -> pagina(e3).loadUrl("chrome://crash"));
        esperar(60, () -> painel(e3).startsWith("O Android fechou"));
        t.ver("motor das páginas fechado: explica e continua", painel(e3).startsWith("O Android fechou a página. Tenta outra vez. [Tentar"), painel(e3));
        t.runOnMainSync(() -> e3.findViewById(R.id.outra).performClick());
        esperar(120, () -> painel(e3).contains("[Tentar outra vez]"));
        fingir(e3, endereco(true));
        t.ver("e depois entra na mesma", fechou(e3) && Conta.ligada(c), Conta.estado(c));
        t.ver("a app volta com a conta ligada", esperar(180, () -> js("typeof APP === 'undefined' ? '' : String(APP.conta && APP.conta.ligada)").equals("true") && js("document.body.innerText").contains("Hoje")), js("typeof APP === 'undefined' ? 'sem dados' : JSON.stringify(APP.conta)"));
        js("ir('Hoje'); 1");
        t.runOnMainSync(() -> viva(MainActivity.class).finish());
    }
}
