package app.treinos;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.UnknownHostException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import org.json.JSONObject;

/** The app's language inside Android: the one it starts with, changing it in the settings, and what Android itself shows in each one. */
final class NaLingua {
    private final NoTelemovel t;
    private final Context c;
    private final Rede rede;
    private final NotificationManager n;

    NaLingua(NoTelemovel t, Context c, Rede rede) {
        this.t = t;
        this.c = c;
        this.rede = rede;
        n = c.getSystemService(NotificationManager.class);
    }

    void correr(String caso) throws Exception {
        if (caso.startsWith("nova-")) nova(caso.substring(5));
        else if (caso.equals("mudar")) mudar();
        else if (caso.equals("ficou")) ficou();
        else if (caso.equals("avisos")) avisos();
        else throw new IllegalArgumentException(caso);
    }

    // ---------- The page ----------

    private MainActivity a;

    private String js(String codigo) throws Exception {
        View v = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
        return t.js((WebView) v, codigo);
    }

    /** Opens the app and waits until the page has drawn something. */
    private void abrir() throws Exception {
        a = (MainActivity) t.startActivitySync(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        esperar("typeof redesenhar === 'function' && !!document.querySelector('nav button') && document.getElementById('pagina').innerText.length > 20");
    }

    private boolean esperar(String condicao) throws Exception {
        for (long fim = System.currentTimeMillis() + 120_000; System.currentTimeMillis() < fim; Thread.sleep(500)) if (js(condicao).equals("true")) return true;
        return false;
    }

    private String separadores() throws Exception {
        return js("LINGUA + ' ' + document.documentElement.lang + ': ' + [...document.querySelectorAll('nav button')].map(x => x.textContent).join(' ')");
    }

    private static final String EM_PT = "pt pt: Hoje Análise Recuperação Treinos Força", EM_EN = "en en: Today Analysis Recovery Workouts Strength";

    /** What a new installation chooses, from the phone's language. */
    private void nova(String certa) throws Exception {
        t.ver("a língua de uma instalação nova", Lingua.atual().equals(certa) && certa.equals(Dados.opcoes(c).getString("lingua", "")), Lingua.atual() + ", com o telemóvel em " + Locale.getDefault());
        abrir();
        t.ver("a página abre nessa língua", separadores().replaceFirst("pt-PT", "pt").equals(certa.equals("en") ? EM_EN : EM_PT), separadores());
        String escolha = js("[...document.querySelectorAll('#idioma button')].map(x => x.textContent + (x.getAttribute('aria-pressed') === 'true' ? '*' : '')).join(' ')");
        t.ver("e deixa logo escolher a outra", escolha.equals(certa.equals("en") ? "Português English*" : "Português* English"), escolha + " | " + js("document.getElementById('pagina').innerText").replaceAll("\\s+", " "));
        foto("primeiro-" + certa);
        t.runOnMainSync(a::finish);
    }

    /** Taps the language in the settings, as the person does. */
    private boolean escolher(String lingua) throws Exception {
        js("window.antiga = 1; abrir('definicoes'); document.querySelector('#idioma button[lang=" + lingua + "]').click(); 1");
        return esperar("typeof antiga === 'undefined' && typeof LINGUA === 'string' && LINGUA === '" + lingua + "' && !!document.querySelector('#idioma')");
    }

    private String canais() {
        TreeSet<String> l = new TreeSet<>();
        for (NotificationChannel x : n.getNotificationChannels()) l.add(x.getName().toString());
        return String.join(", ", l);
    }

    private void mudar() throws Exception {
        Dados.apagarTudo(c);
        for (NotificationChannel x : n.getNotificationChannels()) n.deleteNotificationChannel(x.getId());
        Lingua.mudar(c, "pt");
        Registo.esquecer();
        abrir();
        t.ver("começa em português", separadores().replaceFirst("pt-PT", "pt").equals(EM_PT) && canais().isEmpty(), separadores() + " " + canais());
        Trabalho.criarCanal(c);
        boolean foi = escolher("en");
        t.ver("tocar em English muda a app", foi && separadores().equals(EM_EN) && Lingua.atual().equals("en"), separadores());
        t.ver("e volta ao mesmo sítio", js("document.getElementById('titulo').textContent").equals("Settings") && js("(r => r.top >= 0 && r.bottom <= innerHeight)(document.getElementById('idioma').getBoundingClientRect())").equals("true"), js("document.getElementById('titulo').textContent"));
        t.ver("o aviso que já havia muda de nome, e não aparecem outros", canais().equals("Morning notification"), canais());
        foto("definicoes-en");
        js("Android.registo(true); 1");
        t.ver("os do descanso nascem em inglês", canais().equals("End of rest, Morning notification, Rest countdown"), canais());
        foi = escolher("pt");
        t.ver("e de volta a português", foi && separadores().replaceFirst("pt-PT", "pt").equals(EM_PT) && canais().equals("Aviso de manhã, Contagem do descanso, Fim do descanso"), canais());
        foi = escolher("en");
        t.ver("apagar tudo não muda a língua", foi && js("Android.apagarTudo(); redesenhar(); Android.lingua()").equals("en") && "en".equals(Dados.opcoes(c).getString("lingua", "")) && Dados.opcoes(c).getAll().size() == 1, Dados.opcoes(c).getAll());
        t.ver("sem erros na página", !Registo.texto().contains("! "), Registo.texto());
        t.runOnMainSync(a::finish);
    }

    /** After the app is closed by force: the language is still the one that was chosen. */
    private void ficou() throws Exception {
        t.ver("a escolha fica", Lingua.atual().equals("en"), Lingua.atual());
        abrir();
        t.ver("e a página abre nela", separadores().equals(EM_EN), separadores());
        t.runOnMainSync(a::finish);
    }

    // ---------- What Android shows ----------

    private JSONObject ecra() throws Exception {
        return new JSONObject(Dados.paraEcra(c));
    }

    private String notificacoes() {
        String s = "";
        for (StatusBarNotification x : n.getActiveNotifications()) s += x.getNotification().extras.getCharSequence("android.title") + " | " + x.getNotification().extras.getCharSequence("android.text");
        return s;
    }

    private void avisos() throws Exception {
        Dados.apagarTudo(c);
        n.cancelAll();
        Lingua.mudar(c, "en");
        Chaves.guardar(c, Chaves.GARMIN, "chave-secreta-çã");
        Chaves.guardar(c, Chaves.LYFTA, "L");
        List<String> passos = new ArrayList<>();
        Dados.atualizar(c, rede, passos::add);
        t.ver("o progresso em inglês", passos.size() > 8 && passos.stream().allMatch(x -> x.matches("Reading [A-Za-z0-9 ]+…")), new TreeSet<>(passos));

        Rede semNet = (m, u, x) -> { throw new UnknownHostException(); };
        Dados.atualizar(c, semNet, x -> {});
        String en = ecra().getJSONArray("avisos").toString();
        t.ver("sem rede, em inglês", en.equals("[\"No connection to Garmin. You are seeing the last data saved.\",\"No connection to Lyfta. You are seeing the last data saved.\"]"), en);
        Lingua.mudar(c, "pt");
        String pt = ecra().getJSONArray("avisos").toString();
        t.ver("a mesma falha, depois de mudar para português", pt.equals("[\"Sem ligação ao Garmin. Estás a ver os últimos dados guardados.\",\"Sem ligação ao Lyfta. Estás a ver os últimos dados guardados.\"]"), pt);
        Lingua.mudar(c, "en");
        String erro = Dados.pedirCurvas(c, semNet, LocalDate.now().minusDays(30));
        t.ver("um dia sem rede, em inglês", "No connection to Garmin. You are seeing the last data saved.".equals(erro), erro);
        // The phone's own network: Garmin answers, or whatever is in the way counts as having no connection.
        String resposta = "respondeu";
        try {
            Rede.REAL.pedir("GET", "https://sso.garmin.com/", "Bearer nada");
        } catch (Rede.ErroHttp e) {
            resposta = "respondeu com o erro " + e.codigo;
        } catch (IOException e) {
            resposta = (Rede.semLigacao(e) ? "sem ligação, " : "NÃO RECONHECIDO, ") + e;
        }
        t.ver("a rede verdadeira deste telemóvel", !resposta.startsWith("NÃO"), resposta);
        Dados.atualizar(c, rede, x -> {});

        // A night from today, with a low HRV.
        LocalDate hoje = LocalDate.now();
        File f = new File(c.getFilesDir(), Dados.GARMIN);
        JSONObject dados = Dados.objeto(f);
        J.por(dados.optJSONObject("dias"), hoje.toString(), J.obj("sono", 7.53, "sono_nota", 81, "hrv", 40, "hrv_min", 45, "fc_repouso", 52, "bateria_max", 88));
        Dados.escrever(f, dados.toString());
        Dados.opcoes(c).edit().putBoolean("aviso", true).commit();
        Trabalho.avisar(c, hoje.atTime(8, 0));
        for (int i = 0; i < 20 && notificacoes().isEmpty(); i++) Thread.sleep(500);
        t.ver("o aviso da manhã em inglês", notificacoes().matches("You slept 7h 32m \\| (Readiness \\d+: [a-z ]+\\. )?Worth noting\\. HRV: 40 ms; your normal range starts at 45 ms.*") && !notificacoes().matches(".*[ãõçáéíóúâêô].*"), notificacoes());
        n.cancelAll();

        for (String lingua : new String[] {"pt", "en"}) {
            Lingua.mudar(c, lingua);
            for (int largura : new int[] {250, 330}) cabe(hoje, largura, 1, lingua, "");
            cabe(hoje, 330, 1.3f, lingua, "");
        }
        t.ver("o widget diz o mesmo em inglês", escrito.matches("Sleep 7h 32m / HRV 40 / Resting HR 52 / Body Battery 88 / ! (Readiness \\d+\\. )?Worth noting: HRV.*"), escrito);
        // The longest values a night can have, at the smallest size.
        J.por(dados.optJSONObject("dias"), hoje.toString(), J.obj("sono", 10.53, "sono_nota", 81, "hrv", 128, "hrv_min", 45, "fc_repouso", 52, "bateria_max", 100));
        Dados.escrever(f, dados.toString());
        for (String lingua : new String[] {"pt", "en"}) {
            Lingua.mudar(c, lingua);
            cabe(hoje, 250, 1, lingua, "-longo");
        }

        Dados.opcoes(c).edit().putBoolean("registo", true).commit();
        Descanso.comecar(c, 60, "Rest over", "Bench press, set 3 of 4");
        for (int i = 0; i < 20 && notificacoes().isEmpty(); i++) Thread.sleep(500);
        t.ver("o descanso em inglês", notificacoes().equals("Resting | Bench press, set 3 of 4"), notificacoes());
        Descanso.cancelar(c);

        String r = Registo.relatorio(c);
        t.ver("o relatório em inglês", r.startsWith("Report: Stryde ") && !r.matches("(?s).*[ãõçáéíóúâêôà].*"), "\n" + r);
        Lingua.mudar(c, "pt");
        r = Registo.relatorio(c);
        t.ver("e em português", r.startsWith("Relatório: Stryde ") && r.contains("\nAviso de manhã: ligado\n"), r.substring(0, r.indexOf("\n\n")));
        Dados.apagarTudo(c);
    }

    private String escrito;

    private void cabe(LocalDate hoje, int largura, float letra, String lingua, String nome) throws Exception {
        String cortado = widget(hoje, largura, letra, "widget-" + lingua + "-" + largura + (letra > 1 ? "-grande" : "") + nome);
        t.ver("widget em " + lingua + " com " + largura + (letra > 1 ? " e letra grande" : ""), cortado.isEmpty(), cortado + escrito);
    }

    /** Draws the widget this wide, in dp, and says which texts do not fit. */
    private String widget(LocalDate hoje, int largura, float letra, String nome) throws Exception {
        String[] cortado = {""};
        float dp = c.getResources().getDisplayMetrics().density;
        int l = Math.round(largura * dp), h = Math.round(80 * dp);
        Bitmap imagem = Bitmap.createBitmap(l, h, Bitmap.Config.ARGB_8888);
        Configuration g = new Configuration(c.getResources().getConfiguration());
        g.fontScale = letra;
        Context com = c.createConfigurationContext(g);
        t.runOnMainSync(() -> {
            View v = Widget.vista(c, hoje).apply(com, new FrameLayout(com));
            v.measure(View.MeasureSpec.makeMeasureSpec(l, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, l, h);
            v.draw(new Canvas(imagem));
            escrito = "";
            ViewGroup linhas = (ViewGroup) v, colunas = (ViewGroup) linhas.getChildAt(0);
            for (int i = 0; i < 4; i++) for (int k = 0; k < 2; k++) {
                TextView x = (TextView) ((ViewGroup) colunas.getChildAt(i)).getChildAt(k);
                escrito += x.getText() + (k == 0 ? " " : " / ");
                if (x.getPaint().measureText(x.getText().toString()) > x.getWidth()) cortado[0] += x.getText() + " (" + Math.round(x.getPaint().measureText(x.getText().toString()) / dp) + " em " + Math.round(x.getWidth() / dp) + ") ";
            }
            TextView estado = (TextView) linhas.getChildAt(1);
            escrito += estado.getText();
            if (estado.getLayout().getHeight() > estado.getHeight()) cortado[0] += "a última linha tem " + Math.round(estado.getHeight() / dp) + " de altura e precisa de " + Math.round(estado.getLayout().getHeight() / dp) + " ";
        });
        guardar(imagem, nome);
        return cortado[0];
    }

    private void guardar(Bitmap b, String nome) throws Exception {
        try (FileOutputStream f = new FileOutputStream(new File(c.getExternalFilesDir(null), nome + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }

    private void foto(String nome) throws Exception {
        t.waitForIdleSync();
        Thread.sleep(1500);
        Bitmap b = t.getUiAutomation().takeScreenshot();
        if (b != null) guardar(b, nome);
    }
}
