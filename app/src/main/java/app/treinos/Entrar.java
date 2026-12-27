package app.treinos;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Html;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A página de entrada da própria Garmin, aberta dentro da app. A palavra-passe é escrita nessa página e a app não a lê:
 * no fim só recebe o bilhete que a Garmin entrega, e troca-o por um acesso.
 */
public final class Entrar extends Activity {
    private static final ExecutorService TROCA = Executors.newSingleThreadExecutor();
    private FrameLayout area;
    private View painel, roda, outra, rodape;
    private ProgressBar progresso;
    private TextView sitio, texto, mudar;
    private WebView web;
    AlertDialog aviso;
    private boolean aTrocar, reserva, teclado;

    @Override
    @SuppressWarnings("deprecation") // as medidas do teclado no Android 10
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        setContentView(R.layout.entrar);
        area = findViewById(R.id.area);
        painel = findViewById(R.id.painel);
        roda = findViewById(R.id.roda);
        outra = findViewById(R.id.outra);
        progresso = findViewById(R.id.progresso);
        sitio = findViewById(R.id.sitio);
        texto = findViewById(R.id.texto);
        rodape = findViewById(R.id.rodape);
        mudar = findViewById(R.id.mudar);
        findViewById(R.id.fechar).setOnClickListener(v -> finish());
        outra.setOnClickListener(v -> abrir());
        mudar.setOnClickListener(v -> trocarPagina());
        // Com o teclado aberto, o espaço é todo para a página. No Android 14 só a janela inteira é avisada; o que está dentro dela, não.
        getWindow().getDecorView().setOnApplyWindowInsetsListener((v, i) -> {
            teclado = Build.VERSION.SDK_INT >= 30 ? i.isVisible(WindowInsets.Type.ime()) : i.getSystemWindowInsetBottom() > i.getStableInsetBottom();
            arrumar();
            return v.onApplyWindowInsets(i);
        });
        abrir();
    }

    private void arrumar() {
        rodape.setVisibility(teclado || aTrocar ? View.GONE : View.VISIBLE);
    }

    /** A Garmin tem duas páginas de entrada. Se uma não funcionar, a outra pode funcionar. */
    private void trocarPagina() {
        reserva = !reserva;
        abrir();
    }

    /** Começa sempre do zero, sem nada da última vez. */
    @SuppressLint("SetJavaScriptEnabled") // a página da Garmin não funciona sem isto
    private void abrir() {
        fecharPagina();
        painel.setVisibility(View.GONE);
        mudar.setText(reserva ? R.string.entrar_primeira : R.string.entrar_reserva);
        arrumar();
        WebView nova = web = new WebView(this);
        nova.setBackgroundColor(getColor(R.color.fundo));
        WebSettings s = nova.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        nova.addJavascriptInterface(new Caixa(nova), "GMNEventHandler"); // o nome por que a página da Garmin procura
        nova.setWebViewClient(new Janela());
        nova.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int quanto) {
                progresso.setProgress(quanto);
                progresso.setVisibility(quanto < 100 ? View.VISIBLE : View.INVISIBLE);
            }
        });
        area.addView(nova, 0, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        String pagina = reserva ? Extras.RESERVA : Extras.pagina(getResources().getBoolean(R.bool.claro));
        sitio.setText(Uri.parse(pagina).getHost());
        limpar(nova, () -> {
            if (web == nova) nova.loadUrl(pagina);
        });
    }

    /** Apaga os cookies e o que a página tiver guardado: na app não fica nenhuma sessão da Garmin aberta. */
    private static void limpar(WebView v, Runnable depois) {
        v.clearCache(true);
        WebStorage.getInstance().deleteAllData();
        CookieManager.getInstance().removeAllCookies(r -> {
            if (depois != null) depois.run();
        });
    }

    private void fecharPagina() {
        if (aviso != null) aviso.dismiss();
        aviso = null;
        if (web == null) return;
        WebView antiga = web;
        web = null;
        area.removeView(antiga);
        antiga.stopLoading();
        limpar(antiga, null);
        antiga.destroy();
    }

    private void mostrar(String mensagem, boolean espera) {
        progresso.setVisibility(View.INVISIBLE);
        texto.setText(mensagem);
        roda.setVisibility(espera ? View.VISIBLE : View.GONE);
        outra.setVisibility(espera ? View.GONE : View.VISIBLE);
        painel.setVisibility(View.VISIBLE);
        arrumar();
    }

    /** Se este endereço trouxer o bilhete, usa-o. */
    private boolean apanhar(String url) {
        String[] bilhete = Extras.bilhete(url);
        if (bilhete == null) return false;
        trocar(bilhete[0], bilhete[1]);
        return true;
    }

    /** Troca o bilhete por um acesso. O mesmo bilhete pode aparecer mais do que uma vez. */
    private void trocar(String bilhete, String servico) {
        if (aTrocar) return;
        aTrocar = true;
        web.stopLoading();
        mostrar("A ligar a conta…", true);
        Context c = getApplicationContext();
        TROCA.execute(() -> {
            String erro = Conta.entrar(c, Dados.rede, bilhete, servico);
            Registo.guardar(c);
            runOnUiThread(() -> acabar(erro));
        });
    }

    /** A página para telemóvel não mostra os erros dela, como a palavra-passe errada: pede à app que os mostre. */
    private void ler(String recado) {
        String[] r = Extras.recado(recado);
        if (r == null) return;
        Registo.nota("página da Garmin → " + r[0]);
        switch (r[0]) {
            case "bilhete" -> trocar(r[1], Extras.SERVICO);
            case "sair" -> finish();
            case "acabou" -> {
                abrir();
                dizer("Passou demasiado tempo e a Garmin pede para começares outra vez.", false);
            }
            default -> {
                String limpo = Html.fromHtml(r[1], Html.FROM_HTML_MODE_COMPACT).toString().trim();
                boolean erro = r[0].equals("erro");
                if (!limpo.isEmpty() || erro) dizer(limpo.isEmpty() ? "A Garmin não aceitou. Confirma o e-mail e a palavra-passe." : limpo, erro);
            }
        }
    }

    private void dizer(String mensagem, boolean erro) {
        if (isFinishing()) return;
        if (aviso != null) aviso.dismiss();
        AlertDialog.Builder b = new AlertDialog.Builder(this).setMessage(mensagem).setPositiveButton(android.R.string.ok, null);
        if (erro) b.setNeutralButton(R.string.entrar_mudar, (d, qual) -> trocarPagina());
        aviso = b.show();
    }

    private void acabar(String erro) {
        if (isDestroyed()) return;
        aTrocar = false;
        if (erro != null) {
            mostrar(erro, false);
            return;
        }
        setResult(RESULT_OK);
        finish();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web != null && painel.getVisibility() != View.VISIBLE && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (aTrocar) Conta.esquecer(getApplicationContext()); // fechou antes de acabar: não fica ligada às escondidas
        fecharPagina();
        super.onDestroy();
    }

    /** Onde a página da Garmin deixa os recados para a app. A página só pode escrever aqui: não lê nem manda em nada. */
    private final class Caixa {
        private final WebView de;

        Caixa(WebView de) {
            this.de = de;
        }

        @JavascriptInterface
        public void handleEvent(String recado) {
            runOnUiThread(() -> {
                if (web == de && !aTrocar) ler(recado);
            });
        }
    }

    private final class Janela extends WebViewClient {
        /** A janela não sai da Garmin; o resto abre no browser, onde se vê bem onde se está. */
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String url = r.getUrl().toString();
            if (!r.isForMainFrame()) return false;
            if (apanhar(url)) return true;
            if (Extras.daGarmin(url)) return false;
            if (r.hasGesture() && url.startsWith("https://")) try {
                startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
            } catch (ActivityNotFoundException erro) {
                android.util.Log.w("Treinos", "sem browser");
            }
            return true;
        }

        @Override
        public void onPageStarted(WebView v, String url, Bitmap icone) {
            if (v == web && !apanhar(url)) sitio.setText(Uri.parse(url).getHost());
        }

        @Override
        public void doUpdateVisitedHistory(WebView v, String url, boolean recarregou) {
            if (v == web) apanhar(url);
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError erro) {
            if (v != web || !r.isForMainFrame() || aTrocar || apanhar(r.getUrl().toString())) return;
            Registo.nota(Registo.endereco(r.getUrl().toString()) + " → não abriu, " + erro.getErrorCode());
            mostrar("Não consegui abrir a página da Garmin. Vê se tens internet e tenta outra vez.", false);
        }

        /** Só para o relatório: destes erros trata a própria página. */
        @Override
        public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse resposta) {
            Registo.nota(Registo.endereco(r.getUrl().toString()) + " → erro " + resposta.getStatusCode());
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            if (v != web) return true;
            fecharPagina();
            if (!aTrocar) mostrar("O Android fechou a página. Tenta outra vez.", false);
            return true;
        }
    }
}
