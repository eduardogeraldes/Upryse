package app.treinos;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.text.Html;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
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
 * Garmin's own sign-in page, opened inside the app. The password is typed on that page and the app does not read it:
 * at the end it receives only the ticket Garmin hands over, and exchanges it for a token.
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
    private String pagina; // the address of the page that was asked for

    @Override
    @SuppressWarnings("deprecation") // the keyboard's size on Android 10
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
        escrever();
        findViewById(R.id.fechar).setOnClickListener(v -> finish());
        outra.setOnClickListener(v -> abrir());
        mudar.setOnClickListener(v -> trocarPagina());
        // With the keyboard open, all the space goes to the page. On Android 14 only the whole window is told; what is inside it is not.
        getWindow().getDecorView().setOnApplyWindowInsetsListener((v, i) -> {
            teclado = Build.VERSION.SDK_INT >= 30 ? i.isVisible(WindowInsets.Type.ime()) : i.getSystemWindowInsetBottom() > i.getStableInsetBottom();
            arrumar();
            return v.onApplyWindowInsets(i);
        });
        abrir();
    }

    private void escrever() {
        setTitle(Lingua.t("Entrar na conta Garmin"));
        this.<TextView>findViewById(R.id.titulo).setText(getTitle());
        this.<TextView>findViewById(R.id.nota).setText(Lingua.t("Esta página é da Garmin. A app não vê a tua palavra-passe."));
        this.<TextView>findViewById(R.id.outra).setText(Lingua.t("Tentar outra vez"));
        findViewById(R.id.fechar).setContentDescription(Lingua.t("Fechar"));
    }

    private void arrumar() {
        rodape.setVisibility(teclado || aTrocar ? View.GONE : View.VISIBLE);
    }

    /** Garmin has two sign-in pages. If one does not work, the other might. */
    private void trocarPagina() {
        reserva = !reserva;
        abrir();
    }

    /** Always starts from scratch, with nothing from the last time. */
    @SuppressLint("SetJavaScriptEnabled") // Garmin's page does not work without this
    private void abrir() {
        fecharPagina();
        painel.setVisibility(View.GONE);
        mudar.setText(reserva ? Lingua.t("Voltar à primeira página") : Lingua.t("Não funciona? Usa a outra página da Garmin"));
        arrumar();
        WebView nova = web = new WebView(this);
        nova.setBackgroundColor(getColor(R.color.fundo));
        WebSettings s = nova.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        nova.addJavascriptInterface(new Caixa(nova), "GMNEventHandler"); // the name Garmin's page looks for
        nova.setWebViewClient(new Janela());
        nova.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int quanto) {
                progresso.setProgress(quanto);
                progresso.setVisibility(quanto < 100 ? View.VISIBLE : View.INVISIBLE);
            }
        });
        area.addView(nova, 0, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        pagina = reserva ? Extras.reserva() : Extras.pagina(getResources().getBoolean(R.bool.claro));
        sitio.setText(Uri.parse(pagina).getHost());
        limpar(nova, () -> {
            if (web == nova) nova.loadUrl(pagina);
        });
    }

    /** Clears the cookies and whatever the page has stored: no Garmin session stays open in the app. */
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

    /** If this address carries the ticket, uses it. */
    private boolean apanhar(String url) {
        String[] bilhete = Extras.bilhete(url);
        if (bilhete == null) return false;
        trocar(bilhete[0], bilhete[1]);
        return true;
    }

    /** Exchanges the ticket for a token. The same ticket may show up more than once. */
    private void trocar(String bilhete, String servico) {
        if (aTrocar) return;
        aTrocar = true;
        web.stopLoading();
        mostrar(Lingua.t("A ligar a conta…"), true);
        Context c = getApplicationContext();
        TROCA.execute(() -> {
            String erro = Conta.entrar(c, Dados.rede, bilhete, servico);
            Registo.guardar(c);
            runOnUiThread(() -> acabar(erro));
        });
    }

    /** The phone page does not show its own errors, such as a wrong password: it asks the app to show them. */
    private void ler(String recado) {
        String[] r = Extras.recado(recado);
        if (r == null) return;
        Registo.nota(Lingua.t("página da Garmin") + " → " + r[0]);
        switch (r[0]) {
            case "bilhete" -> trocar(r[1], Extras.SERVICO);
            case "sair" -> finish();
            case "acabou" -> {
                abrir();
                dizer(Lingua.t("Passou demasiado tempo e a Garmin pede para começares outra vez."), false);
            }
            default -> {
                String limpo = Html.fromHtml(r[1], Html.FROM_HTML_MODE_COMPACT).toString().trim();
                boolean erro = r[0].equals("erro");
                if (!limpo.isEmpty() || erro) dizer(limpo.isEmpty() ? Lingua.t("A Garmin não aceitou. Confirma o e-mail e a palavra-passe.") : limpo, erro);
            }
        }
    }

    private void dizer(String mensagem, boolean erro) {
        if (isFinishing()) return;
        if (aviso != null) aviso.dismiss();
        AlertDialog.Builder b = new AlertDialog.Builder(this).setMessage(mensagem).setPositiveButton(android.R.string.ok, null);
        if (erro) b.setNeutralButton(Lingua.t("Usar outra página"), (d, qual) -> trocarPagina());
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
        if (aTrocar) Conta.esquecer(getApplicationContext()); // closed before finishing: it does not stay connected behind your back
        fecharPagina();
        super.onDestroy();
    }

    /** Where Garmin's page leaves messages for the app. The page can only write here: it cannot read or control anything. */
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
        /** The window does not leave Garmin; anything else opens in the browser, where you can see where you are. */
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
            if (v == web && r.isForMainFrame() && !aTrocar && !apanhar(r.getUrl().toString())) naoAbriu(r.getUrl().toString(), erro.getErrorCode());
        }

        /** The network gets in the way of the secure connection, as public Wi-Fi does until you sign in to it. The app never goes ahead, but Android would leave the window blank. */
        @Override
        public void onReceivedSslError(WebView v, SslErrorHandler h, SslError erro) {
            h.cancel();
            if (v == web && !aTrocar && Registo.endereco(erro.getUrl()).equals(Registo.endereco(pagina))) naoAbriu(erro.getUrl(), "SSL " + erro.getPrimaryError()); // for a picture or a script, the page itself is there
        }

        private void naoAbriu(String url, Object codigo) {
            Registo.nota(Registo.endereco(url) + " → " + Lingua.t("não abriu, {0}", codigo));
            mostrar(Lingua.t("Não consegui abrir a página da Garmin. Vê se tens internet e tenta outra vez."), false);
        }

        /** Only for the report: the page itself deals with these errors. */
        @Override
        public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse resposta) {
            Registo.nota(Registo.endereco(r.getUrl().toString()) + " → " + Lingua.t("erro {0}", resposta.getStatusCode()));
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            if (v != web) return true;
            fecharPagina();
            if (!aTrocar) mostrar(Lingua.t("O Android fechou a página. Tenta outra vez."), false);
            return true;
        }
    }
}
