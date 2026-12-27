package app.treinos;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import java.io.File;
import java.io.FileOutputStream;
import org.json.JSONObject;

/** The tutorial inside Android: it opens by itself once, real taps go through it, and the settings repeat it. */
final class NoTutorial {
    private final NoTelemovel t;
    private final Context c;
    private final Rede rede;
    private MainActivity a;

    NoTutorial(NoTelemovel t, Context c, Rede rede) {
        this.t = t;
        this.c = c;
        this.rede = rede;
    }

    void correr(String caso) throws Exception {
        Rede verdadeira = Dados.rede;
        Dados.rede = rede;
        try {
            if (caso.equals("primeira")) primeira();
            else if (caso.equals("visto")) visto();
            else if (caso.equals("ingles")) ingles();
            else if (caso.equals("atualizou")) atualizou();
            else throw new IllegalArgumentException(caso);
        } finally {
            Dados.rede = verdadeira;
        }
    }

    // ---------- The page ----------

    private WebView pagina() {
        return (WebView) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
    }

    private String js(String codigo) throws Exception {
        return t.js(pagina(), codigo);
    }

    private boolean esperar(String condicao) throws Exception {
        for (long fim = System.currentTimeMillis() + 180_000; System.currentTimeMillis() < fim; Thread.sleep(500)) if (js(condicao).equals("true")) return true;
        return false;
    }

    private void abrir() throws Exception {
        a = (MainActivity) t.startActivitySync(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        esperar("typeof redesenhar === 'function' && !!document.querySelector('nav button') && document.getElementById('pagina').innerText.length > 20");
    }

    /** Taps the middle of this piece of the page with a finger. */
    private void tocar(String peca) throws Exception {
        String[] p = js("(r => [(r.left + r.right) / 2 * devicePixelRatio, (r.top + r.bottom) / 2 * devicePixelRatio].join(' '))((" + peca + ").getBoundingClientRect())").split(" ");
        int[] canto = new int[2];
        t.runOnMainSync(() -> pagina().getLocationOnScreen(canto));
        t.comando("input tap " + Math.round(canto[0] + Double.parseDouble(p[0])) + " " + Math.round(canto[1] + Double.parseDouble(p[1])));
    }

    private static String botao(String texto) {
        return "[...document.querySelectorAll('#pagina button')].find(b => b.textContent === '" + texto + "')";
    }

    private void foto(String nome) throws Exception {
        t.waitForIdleSync();
        Thread.sleep(1200);
        Bitmap b = t.getUiAutomation().takeScreenshot();
        if (b == null) return;
        try (FileOutputStream f = new FileOutputStream(new File(c.getExternalFilesDir(null), nome + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }

    // ---------- The tour ----------

    private static final String MEDIR = "(() => { const r = e => e.getBoundingClientRect(), b = r(tu.balao), l = r(tu.luz), x = tu.passos[tu.k], e = x.alvo?.(), f = [], fundo = tu.balao.lastElementChild, c = e && r(e);"
            + " if (b.left < 8 || b.right > innerWidth - 8 || b.top < 8 || b.bottom > innerHeight - 8) f.push('balão fora do ecrã');"
            + " if (r(fundo).bottom > b.bottom + 1 || r(fundo).top < b.top) f.push('botões fora do balão');"
            + " if (x.alvo && !e) f.push('sem a peça de que fala');"
            + " if (e && Math.abs(l.top + l.bottom - c.top - c.bottom) + Math.abs(l.left + l.right - c.left - c.right) > 6) f.push('luz fora do sítio');"
            + " if (e && b.top < l.top + 20 && b.bottom > l.bottom - 20) f.push('balão por cima da peça');"
            + " for (const q of tu.balao.querySelectorAll('*')) if (!q.children.length && q.textContent.trim() && (r(q).right > b.right - 6 || r(q).left < b.left + 6)) f.push('cortado: ' + q.textContent);"
            + " if (tu.balao.scrollHeight <= tu.balao.clientHeight && [...tu.balao.children].some(q => q !== fundo && r(q).bottom > r(fundo).top + 1)) f.push('texto por baixo dos botões');"
            + " return f.join('; ') || 'certo'; })()";

    /** Goes through the whole tour with a finger. Along the way it goes back once with Android's button and moves on once by tapping the lit piece. */
    private void volta(String nome, String seguinte, String ultimo, boolean ingles) throws Exception {
        int passos = Integer.parseInt(js("tu.passos.length"));
        boolean voltou = false;
        for (int k = 0; k < passos; k++) {
            boolean chegou = esperar("!!tu && tu.k === " + k);
            Thread.sleep(1000); // the light and the balloon are still moving
            String medida = js(MEDIR), texto = js("tu.balao.innerText").replaceAll("\\s+", " ");
            boolean limpo = !texto.matches(".*(undefined|null|NaN|\\{\\d\\}).*") && !(ingles && texto.matches(".*[ãõçáéíóúâêôà].*"));
            t.ver(nome + ", passo " + (k + 1) + " de " + passos, chegou && medida.equals("certo") && limpo && js("document.querySelector('.tu-fundo .principal').textContent").equals(k + 1 < passos ? seguinte : ultimo), medida + " | " + texto);
            foto("tutorial-" + nome + "-" + (k + 1));
            if (k == 2 && !voltou) {
                voltou = true;
                t.comando("input keyevent KEYCODE_BACK");
                t.ver("o botão de voltar do Android anda um passo para trás", esperar("!!tu && tu.k === 1 && !pilha.length") && !a.isFinishing(), js("tu && tu.k"));
                k = 0;
                tocar("document.querySelector('.tu-fundo .principal')");
                esperar("tu.k === 2");
                k = 2;
            }
            if (k == 4) tocar("tu.luz");
            else tocar("document.querySelector('.tu-fundo .principal')");
        }
        t.ver("no fim fecha e fica em Hoje, no topo", esperar("!tu") && js("separador + ' ' + pilha.length + ' ' + scrollY + ' ' + !!document.getElementById('tu') + ' ' + document.getElementById('pagina').inert").equals("Hoje 0 0 false false"), js("separador + ' ' + scrollY"));
    }

    private boolean estaVisto() throws Exception {
        return Dados.opcoes(c).getBoolean("tutorial", false) && new JSONObject(Dados.paraEcra(c)).getBoolean("tutorial");
    }

    /** A new person: the three steps, the keys, the first update, and the tutorial at the end of it. */
    private void primeira() throws Exception {
        Dados.apagarTudo(c);
        abrir();
        String texto = js("document.getElementById('pagina').innerText").replaceAll("\\s+", " ");
        t.ver("o primeiro ecrã diz o que fazer", texto.matches("Três passos para começar 1 Liga o Garmin .* 2 Liga o Lyfta, se o usares .* 3 Dorme com o relógio .* Ligar agora ?Não tenho Garmin Português English"), texto);
        t.ver("sem nada para mostrar o tutorial não abre", js("!!tu").equals("false") && !estaVisto(), js("APP.tutorial"));
        foto("tutorial-inicio");
        tocar(botao("Ligar agora"));
        t.ver("Ligar agora abre as contas", esperar("pilha.length === 1 && !!document.getElementById('garmin')"), js("document.getElementById('titulo').textContent"));
        foto("tutorial-ligar");
        js("document.getElementById('garmin').value = 'chave-secreta-çã'; document.getElementById('lyfta').value = 'L'; " + botao("Guardar e atualizar") + ".scrollIntoView({ block: 'center' }); 1");
        Thread.sleep(1500);
        tocar(botao("Guardar e atualizar"));
        t.ver("abre sozinho no fim da primeira atualização", esperar("!!tu") && !estaVisto(), js("G.dias.length + ' dias, ' + APP.lyfta.length + ' treinos'"));
        volta("pt", "Seguinte", "Já percebi", false);
        t.ver("fica marcado como visto", estaVisto(), Dados.opcoes(c).getAll());
        t.ver("não volta a abrir depois de outra atualização", js("terminou(); !!tu").equals("false"), true);

        tocar("document.getElementById('definicoes')");
        esperar("pilha.length === 1");
        js(botao("Repetir o tutorial") + ".scrollIntoView({ block: 'center' }); 1");
        Thread.sleep(1500);
        foto("tutorial-definicoes");
        tocar(botao("Repetir o tutorial"));
        t.ver("repete-se nas Definições, desde o princípio", esperar("!!tu && tu.k === 0 && separador === 'Hoje' && !pilha.length"), js("tu && tu.k"));
        t.comando("input keyevent KEYCODE_BACK");
        t.ver("no primeiro passo, o botão de voltar fecha só o tutorial", esperar("!tu") && !a.isFinishing(), true);
        t.runOnMainSync(a::finish);
    }

    /** The app opened again after being closed by force. */
    private void visto() throws Exception {
        abrir();
        boolean ha = esperar("!!document.querySelector('.pronto')");
        Thread.sleep(4000);
        t.ver("já visto, a app abre sem ele", ha && js("!!tu").equals("false") && estaVisto(), Dados.opcoes(c).getAll());
        js("Android.apagarTudo(); 1");
        t.ver("depois de apagar tudo, quem começa de novo volta a vê-lo", !estaVisto(), Dados.opcoes(c).getAll());
        t.runOnMainSync(a::finish);
    }

    private void comDados() throws Exception {
        Dados.apagarTudo(c);
        Chaves.guardar(c, Chaves.GARMIN, "chave-secreta-çã");
        Chaves.guardar(c, Chaves.LYFTA, "L");
        Dados.atualizar(c, rede, x -> {});
    }

    private void ingles() throws Exception {
        comDados();
        Lingua.mudar(c, "en");
        abrir();
        t.ver("abre sozinho em inglês", esperar("!!tu"), "letra " + c.getResources().getConfiguration().fontScale + ", modo " + (c.getResources().getConfiguration().uiMode & 48));
        volta("en", "Next", "Got it", true);
        t.runOnMainSync(a::finish);
    }

    /** Someone who already had the app, with everything inside, sees it once after the update. */
    private void atualizou() throws Exception {
        t.ver("a versão anterior não o conhecia", !estaVisto() && !Dados.opcoes(c).contains("tutorial"), Dados.versao(c) + ", " + Dados.opcoes(c).getAll());
        abrir();
        t.ver("depois de atualizar a app abre sozinho", esperar("!!tu"), js("G.dias.length + ' dias, ' + APP.lyfta.length + ' treinos'"));
        tocar("document.querySelector('.tu-cima .simples')");
        t.ver("e Saltar chega", esperar("!tu") && estaVisto(), Dados.opcoes(c).getAll());
        t.runOnMainSync(a::finish);
    }
}
