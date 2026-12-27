package app.treinos;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.File;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** O ecrã é uma página incluída na app; a parte Android trata das chaves, da internet e dos ficheiros. */
public final class MainActivity extends Activity {
    private static final ExecutorService FILA = Executors.newSingleThreadExecutor(), CURVAS = Executors.newSingleThreadExecutor(), EXTRAS = Executors.newSingleThreadExecutor();
    private static final int ENTRAR = 2;
    private static long ultimaQueda;
    private static int tarefa = -1; // onde a app já está aberta
    private WebView web;
    private boolean pronta;
    private volatile boolean ocupada;

    @Override
    @SuppressLint("SetJavaScriptEnabled") // só carrega a página incluída na app, sem acesso à internet
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        if (!isTaskRoot() && getTaskId() == tarefa) {
            // O Android abriu-a outra vez por cima dela própria, o que acontece ao voltar pelo ícone se a primeira vez foi pelo instalador.
            finish(); // fica o que lá estava, por exemplo a página de entrada na conta a meio
            return;
        }
        tarefa = getTaskId();
        PackageInfo motor = WebView.getCurrentWebViewPackage();
        if (motor != null && motorAntigo(motor.versionName)) {
            pedirMotor(motor.packageName);
            return;
        }
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.fundo));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // a página nunca sai de onde está
            }

            /** O Android fecha às vezes o motor da página, por exemplo por falta de memória. Sem isto a app caía. */
            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                boolean repetido = System.currentTimeMillis() - ultimaQueda < 30_000;
                ultimaQueda = System.currentTimeMillis();
                if (repetido) finish();
                else recreate();
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) Registo.daPagina(m.message(), m.lineNumber());
                return false;
            }
        });
        web.addJavascriptInterface(new Ponte(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/app.html");
    }

    /** A página usa coisas que só há a partir do motor 97, de 2022. Num mais antigo, ficava em branco sem se perceber porquê. */
    static boolean motorAntigo(String versao) {
        return versao != null && versao.matches("\\d{1,3}\\..*") && Integer.parseInt(versao.substring(0, versao.indexOf('.'))) < 97;
    }

    private void pedirMotor(String pacote) {
        new AlertDialog.Builder(this).setMessage("Para mostrar os ecrãs, a app precisa de uma versão mais recente do motor de páginas do Android. Atualiza-o na Play Store e volta a abrir a app.")
                .setPositiveButton("Abrir a Play Store", (d, qual) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pacote)));
                    } catch (ActivityNotFoundException erro) {
                        Registo.erro("sem Play Store", erro);
                    }
                }).setNegativeButton(android.R.string.cancel, null).setOnDismissListener(d -> finish()).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Trabalho.confirmar(this); // pode vir das definições do Android, onde ligou as notificações
        if (pronta) atualizarSeAntigo();
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        web = null;
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web == null) super.onBackPressed();
        else web.evaluateJavascript("voltar()", r -> {
            if (!"true".equals(r)) finish();
        });
    }

    private void js(String codigo) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(codigo, null);
        });
    }

    private void atualizarSeAntigo() {
        js("redesenhar()"); // o trabalho em segundo plano ou as definições do Android podem ter mudado alguma coisa
        if (ocupada) return;
        long quando = Dados.objeto(new File(getFilesDir(), Dados.ESTADO)).optLong("quando");
        if (Dados.temChaves(this) && Math.abs(System.currentTimeMillis() - quando) > 20 * 60_000) atualizar();
    }

    private void atualizar() {
        ocupada = true;
        js("progresso('A atualizar…')");
        FILA.execute(() -> {
            Dados.atualizar(getApplicationContext(), Dados.rede, t -> js("progresso(" + JSONObject.quote(t) + ")"));
            Widget.atualizar(getApplicationContext());
            ocupada = false;
            js("terminou()");
        });
    }

    /** Acabou de entrar na conta: vai já buscar os gráficos que faltavam. */
    @Override
    protected void onActivityResult(int pedido, int resposta, Intent dados) {
        super.onActivityResult(pedido, resposta, dados);
        if (pedido != ENTRAR || resposta != RESULT_OK) return;
        ocupada = true;
        js("redesenhar();progresso('A ler o stress e as fases do sono…')");
        FILA.execute(() -> {
            Conta.atualizar(getApplicationContext(), Dados.rede, t -> {});
            ocupada = false;
            js("terminou()");
        });
    }

    @Override
    public void onRequestPermissionsResult(int pedido, String[] nomes, int[] respostas) {
        super.onRequestPermissionsResult(pedido, nomes, respostas);
        if (respostas.length == 0) return; // já havia uma pergunta aberta: a resposta que conta é a dela
        Trabalho.confirmar(this);
        js("redesenhar()"); // se não deixou, a página explica e tem um botão para as definições
    }

    /** O Android só pergunta uma ou duas vezes. Depois responde logo que não, sem mostrar nada, e só se liga nas definições. */
    private void pedirAviso() {
        Trabalho.criarCanal(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
            return;
        }
        Trabalho.confirmar(this);
        js("redesenhar()");
    }

    /** Ao colar, vêm às vezes espaços e caracteres invisíveis que uma chave nunca tem. */
    static String limpa(String chave) {
        return chave.replaceAll("[^\\x21-\\x7e]", "");
    }

    /** O que a página pode pedir à app. Corre fora do fio principal. */
    final class Ponte {
        @JavascriptInterface
        public String dados() {
            return Dados.paraEcra(getApplicationContext());
        }

        @JavascriptInterface
        public String curvas(String dia) {
            return Dados.curvas(getApplicationContext(), LocalDate.parse(dia));
        }

        /** Atualiza as curvas de um dia, se fizer falta, e avisa a página quando acabar. */
        @JavascriptInterface
        public void pedirCurvas(String dia) {
            LocalDate d = LocalDate.parse(dia);
            CURVAS.execute(() -> {
                String erro = Dados.curvasRecentes(getApplicationContext(), d) ? null : !Chaves.existe(getApplicationContext(), Chaves.GARMIN) ? "Falta ligar o Garmin." : Dados.pedirCurvas(getApplicationContext(), Dados.rede, d);
                js("curvasLidas('" + d + "'," + (erro == null ? "null" : JSONObject.quote(erro)) + ")");
            });
        }

        @JavascriptInterface
        public String extras(String dia) {
            return Conta.extras(getApplicationContext(), LocalDate.parse(dia));
        }

        /** O mesmo para o que só vem com a conta Garmin. */
        @JavascriptInterface
        public void pedirExtras(String dia) {
            LocalDate d = LocalDate.parse(dia);
            EXTRAS.execute(() -> {
                String erro = Conta.pedir(getApplicationContext(), Dados.rede, d);
                js("extrasLidos('" + d + "'," + (erro == null ? "null" : JSONObject.quote(erro)) + "," + Conta.estado(getApplicationContext()) + ")");
            });
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public void entrarConta() {
            runOnUiThread(() -> startActivityForResult(new Intent(MainActivity.this, Entrar.class), ENTRAR));
        }

        @JavascriptInterface
        public void sairConta() {
            Conta.sair(getApplicationContext());
        }

        @JavascriptInterface
        public void pronto() {
            runOnUiThread(() -> {
                if (Dados.temChaves(MainActivity.this)) Trabalho.agendar(getApplicationContext());
                pronta = true;
                atualizarSeAntigo();
            });
        }

        @JavascriptInterface
        public void atualizar() {
            MainActivity.this.atualizar();
        }

        @JavascriptInterface
        public void guardarChaves(String garmin, String lyfta) {
            try {
                if (!limpa(garmin).isEmpty()) {
                    Chaves.guardar(MainActivity.this, Chaves.GARMIN, limpa(garmin));
                    Chaves.apagar(MainActivity.this, Chaves.ACESSO);
                }
                if (!limpa(lyfta).isEmpty()) Chaves.guardar(MainActivity.this, Chaves.LYFTA, limpa(lyfta));
            } catch (GeneralSecurityException erro) {
                Registo.erro("chave não guardada", erro);
            }
            Trabalho.agendar(getApplicationContext());
            MainActivity.this.atualizar();
        }

        @JavascriptInterface
        public void abrirPagina(String qual) {
            Uri url = Uri.parse("garmin".equals(qual) ? "https://connect.garmin.com/app/settings/personalApiToken" : "https://my.lyfta.app/community/api");
            // Abre no browser e não na app do Garmin ou do Lyfta, que não têm esta página.
            Intent browser = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER).setData(url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(browser);
            } catch (ActivityNotFoundException erro) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, url));
                } catch (ActivityNotFoundException nenhum) {
                    android.util.Log.w("Treinos", "sem browser");
                }
            }
        }

        @JavascriptInterface
        public void aviso(boolean ligar) {
            Dados.opcoes(MainActivity.this).edit().putBoolean("aviso", ligar).putBoolean("por_confirmar", ligar).commit();
            if (ligar) runOnUiThread(MainActivity.this::pedirAviso);
            else js("redesenhar()");
        }

        @JavascriptInterface
        public void abrirNotificacoes() {
            try {
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            } catch (ActivityNotFoundException erro) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            }
        }

        @JavascriptInterface
        public String relatorio() {
            return Registo.relatorio(getApplicationContext());
        }

        @JavascriptInterface
        public void copiarRelatorio() {
            String texto = relatorio();
            runOnUiThread(() -> getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Relatório", texto)));
        }

        @JavascriptInterface
        public void apagarTudo() {
            Trabalho.cancelar(getApplicationContext());
            Dados.apagarTudo(getApplicationContext());
            Widget.atualizar(getApplicationContext());
        }
    }
}
