package app.treinos;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Runs inside Android: encrypted keys, syncing with sample responses, morning notification and widget. */
public class NoTelemovel extends Instrumentation {
    private final Bundle resultado = new Bundle();
    private int falhas, n;
    private String ecra; // "nao" skips the screen; "simples" only checks that the page engine works; "conta", "janela", "ingles" and "real" are the Garmin account connection; "registo-…" are the workouts logged in the app; "lingua-…" is its language; "tutorial-…" is the guided tour

    @Override
    public void onCreate(Bundle args) {
        super.onCreate(args);
        ecra = args.getString("ecra", "sim");
        start();
    }

    void ver(String nome, boolean certo, Object valor) {
        if (!certo) falhas++;
        Bundle b = new Bundle(); // shows each result as soon as there is one
        b.putString(String.format("%02d", ++n), (certo ? "OK    " : "FALHA ") + nome + ": " + valor);
        sendStatus(0, b);
    }

    @Override
    public void onStart() {
        super.onStart();
        try {
            // The other tests read the texts in Portuguese, whatever language the phone is in. Over an older version, the app has to get there by itself.
            runOnMainSync(() -> {}); // the app is still starting on its own thread, and that is where it settles on a language
            if (!ecra.startsWith("lingua-") && !ecra.equals("registo-igual")) Lingua.mudar(getTargetContext(), Lingua.PT);
            if (ecra.equals("simples")) motor();
            else if (ecra.startsWith("aviso-")) permissao(getTargetContext(), ecra.substring(6));
            else if (ecra.startsWith("registo-")) {
                List<String> pedidos = new ArrayList<>();
                new NoRegisto(this, getTargetContext(), rede(respostas(), pedidos), pedidos).correr(ecra.substring(8));
            } else if (ecra.startsWith("lingua-")) new NaLingua(this, getTargetContext(), rede(respostas(), new ArrayList<>())).correr(ecra.substring(7));
            else if (ecra.startsWith("pulseira-")) new NaPulseira(this, getTargetContext(), rede(respostas(), new ArrayList<>())).correr(ecra.substring(9));
            else if (ecra.startsWith("tutorial-")) new NoTutorial(this, getTargetContext(), rede(respostas(), new ArrayList<>())).correr(ecra.substring(9));
            else if (ecra.equals("conta") || ecra.equals("janela") || ecra.startsWith("ingles") || ecra.equals("real")) conta(getTargetContext());
            else testar(getTargetContext());
        } catch (Throwable erro) {
            falhas++;
            resultado.putString("erro", android.util.Log.getStackTraceString(erro));
        }
        finish(falhas == 0 ? Activity.RESULT_OK : 1, resultado);
    }

    /** Leaves the app as new, with the tutorial already seen: it would cover the pages the other tests tap. */
    static void limpar(Context c) {
        Dados.apagarTudo(c);
        Dados.opcoes(c).edit().putBoolean("tutorial", true).commit();
    }

    private JSONObject respostas() throws Exception {
        try (InputStream e = getContext().getAssets().open("respostas.json")) {
            return paraHoje(new JSONObject(new String(Rede.ler(e), StandardCharsets.UTF_8)));
        }
    }

    private void conta(Context c) throws Exception {
        JSONObject respostas = respostas();
        limpar(c);
        Chaves.guardar(c, Chaves.GARMIN, "chave-secreta-çã");
        Chaves.guardar(c, Chaves.LYFTA, "L");
        NaConta n = new NaConta(this, c, rede(respostas, new ArrayList<>()), respostas);
        if (ecra.equals("conta")) n.contas();
        else if (ecra.startsWith("ingles")) n.emIngles(ecra.equals("ingles-real"));
        else n.janela(ecra.equals("real"));
    }

    /** Answers the way Garmin and Lyfta would, with the sample data. */
    private Rede rede(JSONObject respostas, List<String> pedidos) {
        return (metodo, url, autorizacao) -> {
            pedidos.add(url);
            if (url.endsWith("/token")) {
                if (!autorizacao.matches("ApiKey chave-secreta-(çã)?")) throw new Rede.ErroHttp(401); // typed on the page, the app takes out the letters no key has
                return "acesso".getBytes(StandardCharsets.UTF_8);
            }
            if (url.contains("/files/activity/")) {
                try (InputStream e = getContext().getAssets().open("treino.zip")) {
                    return Rede.ler(e);
                }
            }
            Object r = respostas.opt(url);
            if (r == null) return "[]".getBytes(StandardCharsets.UTF_8);
            if (r instanceof Integer codigo) {
                if (codigo == 204) return new byte[0];
                throw new Rede.ErroHttp(codigo);
            }
            return r.toString().getBytes(StandardCharsets.UTF_8);
        };
    }

    /** The screen is reading and the background job starts: the job waits, sees that there is nothing left to do and asks for nothing. */
    private void aoMesmoTempo(Context c, Rede rede) throws Exception {
        File estado = new File(c.getFilesDir(), Dados.ESTADO);
        java.util.concurrent.atomic.AtomicInteger ecra = new java.util.concurrent.atomic.AtomicInteger(), fundo = new java.util.concurrent.atomic.AtomicInteger();
        Rede doFundo = (m, u, a) -> {
            fundo.incrementAndGet();
            return rede.pedir(m, u, a);
        };
        estado.delete();
        boolean precisava = Dados.precisa(c, LocalDateTime.now());
        Thread t = new Thread(() -> Dados.atualizar(c, (m, u, a) -> {
            if (ecra.incrementAndGet() == 1) android.os.SystemClock.sleep(1500);
            return rede.pedir(m, u, a);
        }, x -> {}));
        t.start();
        while (ecra.get() == 0) Thread.sleep(20);
        Dados.atualizarSePreciso(c, doFundo);
        t.join();
        ver("o trabalho de fundo não lê outra vez o que o ecrã acabou de ler", precisava && fundo.get() == 0, ecra.get() + " pedidos do ecrã, " + fundo.get() + " do fundo");
        estado.delete();
        Dados.atualizarSePreciso(c, doFundo);
        ver("mas lê quando faz falta", fundo.get() > 0, fundo.get());
    }

    private void testar(Context c) throws Exception {
        JSONObject respostas = respostas();
        limpar(c);
        ver("sem chaves não atualiza", !Dados.precisa(c, LocalDateTime.now()), true);
        Chaves.guardar(c, Chaves.GARMIN, "chave-secreta-çã");
        Chaves.guardar(c, Chaves.LYFTA, "L");
        ver("chave volta igual", "chave-secreta-çã".equals(Chaves.ler(c, Chaves.GARMIN)), "sim");
        String guardado = Dados.ler(new File(c.getDataDir(), "shared_prefs/chaves.xml"), "");
        ver("chave está cifrada no disco", guardado.contains("garmin") && !guardado.contains("secreta"), guardado.length() + " caracteres");

        List<String> pedidos = new ArrayList<>();
        boolean[] expirado = {true};
        Rede rede = rede(respostas, pedidos);
        List<String> passos = new ArrayList<>();
        long antes = System.currentTimeMillis();
        Dados.atualizar(c, rede, passos::add);
        JSONObject ecra = new JSONObject(Dados.paraEcra(c));
        ver("sincronizou sem avisos", ecra.optJSONArray("avisos").length() == 0, ecra.optJSONArray("avisos") + " em " + (System.currentTimeMillis() - antes) + " ms, " + pedidos.size() + " pedidos");
        ver("dias do Garmin", ecra.optJSONObject("garmin").optJSONArray("dias").length() > 0, ecra.optJSONObject("garmin").optJSONArray("dias").length());
        ver("atividades", ecra.optJSONObject("garmin").optJSONArray("atividades").length() > 0, ecra.optJSONObject("garmin").optJSONArray("atividades").length());
        ver("treinos do Lyfta", ecra.optJSONArray("lyfta").length() > 0, ecra.optJSONArray("lyfta").length());
        ver("treino com frequência cardíaca", ecra.optJSONArray("sessoes").length() > 0, ecra.optJSONArray("sessoes").length() + ", modo " + J.campo(ecra.optJSONArray("sessoes").opt(0), "modo"));
        int primeira = pedidos.size();
        Dados.atualizar(c, rede, passos::add);
        ver("da segunda vez pede menos", pedidos.size() - primeira < primeira && !pedidos.subList(primeira, pedidos.size()).toString().contains("/token"), pedidos.size() - primeira);
        ver("acabou de atualizar, não precisa", !Dados.precisa(c, LocalDateTime.of(2026, 1, 1, 20, 0)), true);
        aoMesmoTempo(c, rede);

        Dados.atualizar(c, (m, u, a) -> {
            if (u.contains("garmin") && !u.endsWith("/token") && expirado[0]) {
                expirado[0] = false;
                throw new Rede.ErroHttp(401);
            }
            return rede.pedir(m, u, a);
        }, passos::add);
        ver("acesso expirado renova-se sozinho", new JSONObject(Dados.paraEcra(c)).optJSONArray("avisos").length() == 0, true);
        Dados.atualizar(c, (m, u, a) -> { throw new Rede.ErroHttp(401); }, passos::add);
        ecra = new JSONObject(Dados.paraEcra(c));
        ver("chave recusada explica e mantém dados", ecra.optJSONArray("avisos").length() == 2 && ecra.optJSONArray("lyfta").length() > 0, ecra.optJSONArray("avisos"));
        Dados.atualizar(c, (m, u, a) -> { throw new java.net.UnknownHostException(); }, passos::add);
        ecra = new JSONObject(Dados.paraEcra(c));
        ver("sem rede dá um aviso por conta", ecra.optJSONArray("avisos").length() == 2 && ecra.optJSONArray("avisos").toString().contains("Sem liga"), ecra.optJSONArray("avisos"));
        ver("hora dos dados não muda se falhar", Dados.objeto(new File(c.getFilesDir(), Dados.ESTADO)).optLong("quando") < Dados.objeto(new File(c.getFilesDir(), Dados.ESTADO)).optLong("tentou"), true);
        ver("chave colada fica limpa", "abC-1_=".equals(MainActivity.limpa(" ab\u200bC-1_=\n")), true);
        Dados.atualizar(c, rede, passos::add);
        novidades(c, rede, pedidos, respostas);

        // A night from today, for the notification and the widget.
        LocalDate hoje = LocalDate.now();
        File f = new File(c.getFilesDir(), Dados.GARMIN);
        JSONObject dados = Dados.objeto(f);
        J.por(dados.optJSONObject("dias"), hoje.toString(), J.obj("sono", 7.53, "sono_nota", 81, "hrv", 40, "hrv_min", 45, "fc_repouso", 52, "bateria_max", 88));
        Dados.escrever(f, dados.toString());
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.cancelAll();
        Trabalho.avisar(c, hoje.atTime(8, 0));
        ver("aviso desligado não aparece", m.getActiveNotifications().length == 0, true);
        Dados.opcoes(c).edit().putBoolean("aviso", true).commit();
        Trabalho.avisar(c, hoje.atTime(8, 0));
        Thread.sleep(4000);
        StatusBarNotification[] l = m.getActiveNotifications();
        ver("aviso da manhã", l.length == 1, l.length == 0 ? "nenhum" : l[0].getNotification().extras.getCharSequence("android.title") + " | " + l[0].getNotification().extras.getCharSequence("android.text"));
        m.cancelAll();
        Trabalho.avisar(c, hoje.atTime(9, 0));
        Thread.sleep(1500);
        ver("só um aviso por dia", m.getActiveNotifications().length == 0, true);

        android.view.View[] v = new android.view.View[1];
        runOnMainSync(() -> v[0] = Widget.vista(c, hoje).apply(c, new FrameLayout(c)));
        StringBuilder t = new StringBuilder();
        for (int id : new int[] {R.id.sono, R.id.hrv, R.id.fc, R.id.bateria, R.id.estado}) t.append(((TextView) v[0].findViewById(id)).getText()).append(" / ");
        ver("widget", t.toString().matches("7 h 32 / 40 / 52 / 88 / ! (Prontidão \\d+\\. )?Atenção: HRV.*"), t);

        Trabalho.agendar(c);
        ver("atualização em segundo plano agendada", c.getSystemService(android.app.job.JobScheduler.class).getPendingJob(1) != null, true);

        Dados.escrever(new File(c.getExternalFilesDir(null), "ecra.json"), Dados.paraEcra(c)); // so the computer can look at what the phone produced
        if (this.ecra.equals("nao")) return;
        Activity a = startActivitySync(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ver("a app abre", a != null && !a.isFinishing(), true);
        android.webkit.WebView web = (android.webkit.WebView) ((android.view.ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
        String texto = "";
        for (int i = 0; i < 60 && !texto.contains("Esta semana"); i++) {
            Thread.sleep(2000);
            texto = js(web, "document.body.innerText");
        }
        ver("o ecrã mostra os dados", texto.contains("Esta semana") && texto.contains("7 h 32"), texto.length() + " caracteres");
        for (String s : new String[] {"Análise", "Recuperação", "Carga", "Atividades", "Força"}) {
            String r = js(web, "ir('" + s + "'); document.querySelectorAll('#pagina svg').length + ' gráficos'");
            ver("separador " + s, r.matches("[1-9][0-9]* gráficos"), r);
        }
        for (String q : new String[] {"fc", "sono", "hrv", "stress", "bateria", "passos", "calorias"}) {
            String r = js(web, "abreM('" + q + "'); var r = document.querySelectorAll('#pagina svg.g').length + ' gráficos em ' + document.getElementById('titulo').textContent; voltar(); r");
            ver("página " + q, r.matches("[1-9][0-9]* gráficos em .+"), r);
        }
        texto = js(web, "abreM('idade'); var r = document.getElementById('pagina').innerText; voltar(); r"); // with a single reading there is no trend to draw yet
        ver("página idade", texto.contains("O corpo parece 2,5 anos mais novo") && texto.contains("O que conta"), texto.length() + " caracteres");
        js(web, "abrir('definicoes'); document.querySelectorAll('#pagina input')[0].value = 'primeira'; 1");
        js(web, "redesenhar(); 1");
        ver("chave escrita não se perde", js(web, "document.querySelectorAll('#pagina input')[0].value").equals("primeira"), true);
        ver("voltar fecha as definições", js(web, "voltar() + ' ' + pilha.length").equals("true 0"), true);
        js(web, "ir('Hoje'); 1");
    }

    /** The responses were made for a certain day: moves Garmin's to the day the test runs on. */
    private static JSONObject paraHoje(JSONObject o) throws Exception {
        long dias = LocalDate.now().toEpochDay() - LocalDate.parse(o.getString("_hoje")).toEpochDay();
        Pattern datas = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})|\\b(1[78]\\d{11})\\b");
        JSONObject novo = new JSONObject();
        for (Iterator<String> i = o.keys(); i.hasNext(); ) {
            String chave = i.next();
            if (dias == 0 || chave.contains("lyfta")) {
                novo.put(chave, o.get(chave));
                continue;
            }
            String[] partes = {chave, o.get(chave).toString()};
            for (int k = 0; k < 2; k++) {
                Matcher m = datas.matcher(partes[k]);
                StringBuffer b = new StringBuffer();
                while (m.find()) m.appendReplacement(b, m.group(1) != null ? LocalDate.parse(m.group(1)).plusDays(dias).toString() : String.valueOf(Long.parseLong(m.group(2)) + dias * 86_400_000L));
                partes[k] = m.appendTail(b).toString();
            }
            novo.put(partes[0], chave.equals("_hoje") ? partes[1] : new JSONTokener(partes[1]).nextValue());
        }
        return novo;
    }

    private static boolean curvasIguais(JSONObject a, JSONObject b) {
        for (String n : new String[] {"fc", "hrv", "bateria"}) if (!String.valueOf(a.optJSONArray(n)).equals(String.valueOf(b.optJSONArray(n)))) return false;
        JSONArray x = a.optJSONArray("eventos"), y = b.optJSONArray("eventos");
        if (x == null || x.length() != y.length()) return false;
        for (int i = 0; i < x.length(); i++) for (String n : new String[] {"inicio", "dura", "impacto"}) if (!J.num(x.opt(i), 0, n).equals(J.num(y.opt(i), 0, n))) return false;
        return a.optString("dia").equals(b.optString("dia"));
    }

    private static void apagarCurvas(Context c) {
        File[] l = new File(c.getFilesDir(), Dados.CURVAS).listFiles();
        if (l != null) for (File f : l) f.delete();
    }

    private static int contar(List<String> pedidos, int desde, String parte) {
        int n = 0;
        for (String p : pedidos.subList(desde, pedidos.size())) if (p.contains(parte)) n++;
        return n;
    }

    /** What 1.4 brought: more data per day, fitness age and the day in detail. */
    private void novidades(Context c, Rede rede, List<String> pedidos, JSONObject respostas) throws Exception {
        LocalDate hoje = LocalDate.now();
        File f = new File(c.getFilesDir(), Dados.GARMIN);
        JSONObject garmin = new JSONObject(Dados.paraEcra(c)).getJSONObject("garmin"), certos = respostas.getJSONObject("_dias");
        JSONArray dias = garmin.getJSONArray("dias");
        int iguais = 0, total = 0, noites = 0, idades = 0;
        for (int i = 0; i < dias.length(); i++) {
            JSONObject x = dias.getJSONObject(i), y = certos.optJSONObject(x.optString("dia"));
            if (x.has("idade_fisica")) idades++;
            if (x.has("deitou") && x.has("levantou") && x.optDouble("deitou") < x.optDouble("levantou")) noites++;
            if (y == null) continue;
            total++;
            boolean certo = true;
            for (Iterator<String> k = y.keys(); k.hasNext(); ) {
                String n = k.next();
                certo &= x.has(n) && x.optDouble(n) == y.optDouble(n);
            }
            if (certo) iguais++;
        }
        ver("campos novos de cada dia", total > 0 && iguais == total, iguais + " de " + total + " dias");
        ver("horas de deitar e acordar", noites > 0, noites + " noites");
        // There is an age only on days when there was already a watch, and never a day made of nothing else.
        int esperadas = 0;
        boolean soIdade = false;
        JSONObject todos = Dados.objeto(f).getJSONObject("dias");
        for (int k = 0; k < 5; k++) if (todos.has(hoje.minusDays(30L * k).toString())) esperadas++;
        for (Iterator<String> k = todos.keys(); k.hasNext(); ) soIdade |= todos.getJSONObject(k.next()).length() < 2;
        ver("idade física", Double.valueOf(21.5).equals(J.num(garmin, 1, "idade.fisica")) && garmin.getJSONObject("idade").getJSONArray("partes").length() == 2 && idades == esperadas && idades > 0 && !soIdade, garmin.opt("idade") + ", " + idades + " valores no gráfico");

        JSONArray curvas = respostas.getJSONArray("_curvas");
        String erradas = "";
        for (int k = 0; k < 3; k++) if (!curvasIguais(new JSONObject(Dados.curvas(c, hoje.minusDays(k))), curvas.getJSONObject(k))) erradas += " " + hoje.minusDays(k);
        ver("curvas de hoje e dos 2 dias antes", erradas.isEmpty(), erradas.isEmpty() ? new JSONObject(Dados.curvas(c, hoje)).getJSONArray("fc").length() + " pontos de FC hoje" : "erradas:" + erradas);
        int guardadas = 0;
        for (int k = 0; k < 7; k++) if (!Dados.curvas(c, hoje.minusDays(k)).isEmpty()) guardadas++;
        ver("a semana inteira fica guardada", guardadas == 7 && new JSONObject(Dados.curvas(c, hoje.minusDays(5))).getJSONArray("fc").length() == 60, guardadas + " dias");

        // An old day, opened on the screen.
        LocalDate velho = hoje.minusDays(20);
        ver("dia por ler vem vazio", Dados.curvas(c, velho).isEmpty() && !Dados.curvasRecentes(c, velho), true);
        String erro = Dados.pedirCurvas(c, (m, u, a) -> { throw new java.net.UnknownHostException(); }, velho);
        ver("curva sem rede explica-se", erro != null && erro.contains("Sem liga") && Dados.curvas(c, velho).isEmpty(), erro);
        boolean[] expirado = {true};
        erro = Dados.pedirCurvas(c, (m, u, a) -> {
            if (expirado[0] && !u.endsWith("/token")) {
                expirado[0] = false;
                throw new Rede.ErroHttp(401);
            }
            return rede.pedir(m, u, a);
        }, velho);
        ver("curva de um dia antigo, com o acesso expirado", erro == null && Dados.curvasRecentes(c, velho) && new JSONObject(Dados.curvas(c, velho)).optString("dia").equals(velho.toString()), erro == null ? "lida" : erro);

        // Coming from 1.3, the days lack the new fields: it reads the year again once, without losing anything.
        JSONObject dados = Dados.objeto(f);
        dados.remove("formato");
        J.por(dados.getJSONObject("dias"), hoje.minusDays(200).toString(), J.obj("hrv", 44));
        Dados.escrever(f, dados.toString());
        int n = pedidos.size();
        Dados.atualizar(c, rede, t -> {});
        int vezes = contar(pedidos, n, "/dailysummaries");
        dados = Dados.objeto(f);
        ver("dados da versão antiga: relê o ano", vezes == 14 && dados.optInt("formato") == Garmin.FORMATO && Double.valueOf(44).equals(J.num(dados, 0, "dias." + hoje.minusDays(200) + ".hrv")), vezes + " pedidos de resumos, formato " + dados.optInt("formato"));
        n = pedidos.size();
        Dados.atualizar(c, rede, t -> {});
        ver("e só uma vez", contar(pedidos, n, "/dailysummaries") == 1, contar(pedidos, n, "/dailysummaries"));

        // A watch or an account without this data, and Garmin failing: the rest stays whole.
        int antes = dados.getJSONObject("dias").length();
        for (int codigo : new int[] {403, 500}) {
            dados = Dados.objeto(f);
            dados.remove("idade");
            Dados.escrever(f, dados.toString());
            apagarCurvas(c);
            Dados.atualizar(c, (m, u, a) -> {
                if (u.contains("/fitnessage") || u.contains("/dailyHeartRate")) throw new Rede.ErroHttp(codigo);
                return rede.pedir(m, u, a);
            }, t -> {});
            JSONObject ecra = new JSONObject(Dados.paraEcra(c));
            dados = Dados.objeto(f);
            String hojeCurvas = Dados.curvas(c, hoje);
            boolean parcial = codigo == 500 ? hojeCurvas.isEmpty() : new JSONObject(hojeCurvas).getJSONArray("fc").length() == 0 && new JSONObject(hojeCurvas).getJSONArray("hrv").length() == 20;
            ver("erro " + codigo + " na idade e na FC não estraga o resto", ecra.getJSONArray("avisos").length() == 0 && dados.getJSONObject("dias").length() == antes && J.num(dados, 1, "idade.fisica") == null && parcial, dados.getJSONObject("dias").length() + " dias, avisos " + ecra.getJSONArray("avisos"));
        }
        apagarCurvas(c);
        Dados.atualizar(c, rede, t -> {});
        ver("volta a ler o que faltou", Double.valueOf(21.5).equals(J.num(Dados.objeto(f), 1, "idade.fisica")) && curvasIguais(new JSONObject(Dados.curvas(c, hoje)), curvas.getJSONObject(0)), true);
        // Tomorrow Garmin gives no age: the last one stays.
        dados = Dados.objeto(f);
        J.por(dados.getJSONObject("idade"), "dia", hoje.minusDays(1).toString());
        Dados.escrever(f, dados.toString());
        Dados.atualizar(c, (m, u, a) -> {
            if (u.contains("/fitnessage")) throw new Rede.ErroHttp(404);
            return rede.pedir(m, u, a);
        }, t -> {});
        dados = Dados.objeto(f);
        ver("sem idade nova fica a última", Double.valueOf(21.5).equals(J.num(dados, 1, "idade.fisica")) && hoje.toString().equals(J.texto(dados, "idade.dia")), dados.opt("idade"));
    }

    /** On the emulator the page engine crashes; only the Android side matters here, so the app does not close. */
    @Override
    public void callActivityOnCreate(Activity a, Bundle b) {
        super.callActivityOnCreate(a, b);
        if (!ecra.startsWith("aviso-") && !ecra.startsWith("registo-") || !(a instanceof MainActivity)) return;
        ((android.webkit.WebView) ((android.view.ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0)).setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public boolean onRenderProcessGone(android.webkit.WebView v, android.webkit.RenderProcessGoneDetail d) {
                return true;
            }
        });
    }

    /** Presses a button in whichever window is in front, of any app. */
    boolean tocar(String id, int segundos) throws Exception {
        for (int i = 0; i < segundos; i++) {
            android.view.accessibility.AccessibilityNodeInfo r = getUiAutomation().getRootInActiveWindow();
            if (r != null) for (android.view.accessibility.AccessibilityNodeInfo b : r.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/" + id)) return b.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
            Thread.sleep(1000);
        }
        return false;
    }

    void verJanelas() {
        android.accessibilityservice.AccessibilityServiceInfo info = getUiAutomation().getServiceInfo();
        info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS | android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        getUiAutomation().setServiceInfo(info);
    }

    /**
     * Where this text is, in any window on the screen. It goes through everything, because Android's own search does not look
     * inside notifications or pages.
     */
    private android.graphics.Rect onde(String texto) {
        List<android.view.accessibility.AccessibilityNodeInfo> porVer = new ArrayList<>();
        porVer.add(getUiAutomation().getRootInActiveWindow());
        for (android.view.accessibility.AccessibilityWindowInfo w : getUiAutomation().getWindows()) porVer.add(w.getRoot());
        while (!porVer.isEmpty()) {
            android.view.accessibility.AccessibilityNodeInfo n = porVer.remove(porVer.size() - 1);
            if (n == null) continue;
            if ((n.getText() + "|" + n.getContentDescription()).contains(texto) && n.isVisibleToUser()) {
                android.graphics.Rect b = new android.graphics.Rect();
                n.getBoundsInScreen(b);
                if (!b.isEmpty()) return b;
            }
            for (int i = 0; i < n.getChildCount(); i++) porVer.add(n.getChild(i));
        }
        return null;
    }

    /** Taps whatever has this text with a finger, once it has stopped moving on the screen. */
    boolean tocarTexto(String texto, int segundos) throws Exception {
        for (long fim = System.currentTimeMillis() + segundos * 1000L; System.currentTimeMillis() < fim; ) {
            android.graphics.Rect antes = onde(texto);
            Thread.sleep(1200);
            if (antes == null || !antes.equals(onde(texto))) continue;
            comando("input tap " + antes.centerX() + " " + antes.centerY());
            return true;
        }
        return false;
    }

    String comando(String c) throws IOException {
        try (InputStream e = new android.os.ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(c))) {
            return new String(Rede.ler(e), StandardCharsets.UTF_8);
        }
    }

    private String aFrente() {
        android.view.accessibility.AccessibilityNodeInfo r = getUiAutomation().getRootInActiveWindow();
        return r == null ? "nada" : String.valueOf(r.getPackageName());
    }

    private String estadoAviso(Context c) throws Exception {
        JSONObject e = new JSONObject(Dados.paraEcra(c));
        StatusBarNotification[] l = c.getSystemService(NotificationManager.class).getActiveNotifications();
        return (e.optBoolean("aviso") ? "ligado" : e.optBoolean("aviso_bloqueado") ? "bloqueado" : "desligado") + ", " + (l.length == 0 ? "sem notificação" : l[0].getNotification().extras.getCharSequence("android.title"));
    }

    private String esperar(Context c, String certo) throws Exception {
        String e = estadoAviso(c);
        for (int i = 0; i < 40 && !e.equals(certo); i++) {
            Thread.sleep(1000);
            e = estadoAviso(c);
        }
        return e;
    }

    /** caso: sim (taps Allow), nao (taps Don't allow) or fixo (Android no longer asks). */
    private void permissao(Context c, String caso) throws Exception {
        verJanelas();
        String ligado = "ligado, O aviso de manhã está ligado", bloqueado = "bloqueado, sem notificação";
        Dados.opcoes(c).edit().clear().commit();
        c.getSystemService(NotificationManager.class).cancelAll();
        MainActivity a = (MainActivity) startActivitySync(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Thread.sleep(3000);
        ver("começa desligado", estadoAviso(c).equals("desligado, sem notificação"), estadoAviso(c));
        a.new Ponte().aviso(true);
        if (caso.equals("fixo")) ver("o Android já não pergunta", !tocar("permission_allow_button", 15), aFrente());
        else ver("o Android pergunta e respondo " + caso, tocar(caso.equals("sim") ? "permission_allow_button" : "permission_deny_button", 90), true);
        String certo = caso.equals("sim") ? ligado : bloqueado, e = esperar(c, certo);
        ver("depois da resposta", e.equals(certo), e);
        if (!caso.equals("sim")) {
            a.new Ponte().abrirNotificacoes();
            for (int i = 0; i < 90 && !aFrente().equals("com.android.settings"); i++) Thread.sleep(1000);
            ver("abre as definições do Android", aFrente().equals("com.android.settings"), aFrente());
            getUiAutomation().grantRuntimePermission(c.getPackageName(), "android.permission.POST_NOTIFICATIONS"); // what the settings button does
            getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
            e = esperar(c, ligado);
            ver("ao voltar fica ligado sozinho", e.equals(ligado), e);
        }
        c.getSystemService(NotificationManager.class).cancelAll();
        a.new Ponte().aviso(false);
        e = esperar(c, "desligado, sem notificação"); // Android takes a moment to remove the notification
        ver("desliga", e.equals("desligado, sem notificação"), e);
        a.new Ponte().aviso(true);
        e = esperar(c, ligado);
        ver("volta a ligar sem perguntar", e.equals(ligado), e);
        runOnMainSync(a::finish);
    }

    private void motor() throws Exception {
        android.webkit.WebView[] w = new android.webkit.WebView[1];
        runOnMainSync(() -> {
            w[0] = new android.webkit.WebView(getTargetContext());
            w[0].getSettings().setJavaScriptEnabled(true);
            w[0].loadData("<h1>Ola</h1>", "text/html", "utf-8");
        });
        Thread.sleep(20_000);
        String r = js(w[0], "1 + 1");
        ver("o motor de páginas funciona", r.equals("2"), r);
    }

    String js(android.webkit.WebView web, String codigo) throws Exception {
        java.util.concurrent.ArrayBlockingQueue<String> r = new java.util.concurrent.ArrayBlockingQueue<>(1);
        runOnMainSync(() -> web.evaluateJavascript(codigo, r::add));
        String v = r.poll(60, java.util.concurrent.TimeUnit.SECONDS);
        if (v == null) return "(sem resposta)";
        Object o = new org.json.JSONTokener(v).nextValue();
        return String.valueOf(o);
    }
}
