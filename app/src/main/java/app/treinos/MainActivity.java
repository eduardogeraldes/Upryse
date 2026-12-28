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
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** The screen is a page included in the app; the Android side handles the keys, the internet and the files. */
public final class MainActivity extends Activity {
    private static final String PAGINA = "file:///android_asset/app.html";
    private static final ExecutorService FILA = Executors.newSingleThreadExecutor(), CURVAS = Executors.newSingleThreadExecutor(), EXTRAS = Executors.newSingleThreadExecutor();
    private static final int ENTRAR = 2, GUARDAR = 3, REPOR = 4;
    private static final int PEDIR_AVISO = 1, PEDIR_DESCANSO = 2, PEDIR_SAUDE = 3, PEDIR_FUNDO = 4;
    private static long ultimaQueda;
    private static int tarefa = -1; // where the app is already open
    private WebView web;
    private boolean pronta;
    private String porDizer; // what the page was not ready to hear yet
    private volatile boolean ocupada;
    private boolean naSaude; // went to Android's screen with what the app may read, and has not come back yet

    @Override
    @SuppressLint("SetJavaScriptEnabled") // loads only the page included in the app, with no internet access
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        if (!isTaskRoot() && getTaskId() == tarefa) {
            // Android opened it again on top of itself, which happens when coming back through the icon if the first time was from the installer.
            finish(); // whatever was there stays, for example the sign-in page halfway through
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
                return !PAGINA.equals(r.getUrl().toString()); // the page never leaves where it is; it only opens itself again when the language changes
            }

            /** Android sometimes shuts down the page's engine, for example when memory runs out. Without this the app would crash. */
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
        web.loadUrl(PAGINA);
    }

    /** The page uses things that exist only from engine 97 on, from 2022. On an older one it would stay blank without saying why. */
    static boolean motorAntigo(String versao) {
        return versao != null && versao.matches("\\d{1,3}\\..*") && Integer.parseInt(versao.substring(0, versao.indexOf('.'))) < 97;
    }

    private void pedirMotor(String pacote) {
        new AlertDialog.Builder(this).setMessage(Lingua.t("Para mostrar os ecrãs, a app precisa de uma versão mais recente do motor de páginas do Android. Atualiza-o na Play Store e volta a abrir a app."))
                .setPositiveButton(Lingua.t("Abrir a Play Store"), (d, qual) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pacote)));
                    } catch (ActivityNotFoundException erro) {
                        Registo.erro("sem Play Store", erro);
                    }
                }).setNegativeButton(Lingua.t("Cancelar"), null).setOnDismissListener(d -> finish()).show();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) Saude.saiu(); // turning the phone is not leaving
    }

    @Override
    protected void onResume() {
        super.onResume();
        Trabalho.confirmar(this); // may be coming from the Android settings, where notifications were turned on
        Descanso.vista(this);
        if (naSaude) {
            naSaude = false;
            if (Saude.existe(this) && !Saude.permitidas(this).isEmpty()) respondeuSaude();
            else dizer("redesenhar()"); // everything may have been taken back there
        }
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

    /** While the page is opening there is no one to tell; as soon as it is ready it reads everything. */
    private void js(String codigo) {
        runOnUiThread(() -> {
            if (web != null && pronta) web.evaluateJavascript(codigo, null);
        });
    }

    private void atualizarSeAntigo() {
        js("redesenhar()"); // background work or the Android settings may have changed something
        if (ocupada) return;
        long quando = Dados.objeto(new File(getFilesDir(), Dados.ESTADO)).optLong("quando");
        // Health Connect is on the phone itself: asking more often costs nothing and shows what the band has just handed over.
        boolean soSaude = Saude.ligada(this) && !Chaves.existe(this, Chaves.GARMIN);
        if (Dados.temLigacoes(this) && Math.abs(System.currentTimeMillis() - quando) > (soSaude ? 3 : 20) * 60_000) atualizar();
    }

    private void progresso(String frase) {
        js("progresso(" + JSONObject.quote(frase) + ")");
    }

    private void atualizar() {
        ocupada = true;
        progresso(Lingua.t("A atualizar…"));
        FILA.execute(() -> {
            boolean aMeio = Dados.atualizar(getApplicationContext(), Dados.rede, this::progresso);
            Widget.atualizar(getApplicationContext());
            ocupada = false;
            js("terminou()");
            if (aMeio && web != null && Saude.podeLer(getApplicationContext())) runOnUiThread(this::atualizarSeAntigo); // came back before this one had stopped
        });
    }

    @Override
    protected void onActivityResult(int pedido, int resposta, Intent dados) {
        super.onActivityResult(pedido, resposta, dados);
        if (resposta != RESULT_OK) return;
        if (pedido == ENTRAR) entrou();
        else if (dados != null && dados.getData() != null) copiar(pedido == GUARDAR, dados.getData());
    }

    /** Just signed in to the account: fetches the missing charts right away. */
    private void entrou() {
        ocupada = true;
        js("redesenhar()");
        progresso(Lingua.t("A ler o stress e as fases do sono…"));
        FILA.execute(() -> {
            Conta.atualizar(getApplicationContext(), Dados.rede, t -> {});
            ocupada = false;
            js("terminou()");
        });
    }

    /** Opens Android's files so the person can choose where the workout backup goes, or where it comes from. */
    @SuppressWarnings("deprecation")
    private void escolherFicheiro(boolean guardar) {
        Intent i = new Intent(guardar ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(guardar ? "application/json" : "*/*"); // when opening, some apps give the same file another type
        if (guardar) i.putExtra(Intent.EXTRA_TITLE, Lingua.t("treinos") + "-" + LocalDate.now() + ".json");
        try {
            startActivityForResult(i, guardar ? GUARDAR : REPOR);
        } catch (ActivityNotFoundException erro) {
            copiaFeita(Lingua.t("Este telemóvel não tem onde escolher ficheiros."));
        }
    }

    private void copiar(boolean guardar, Uri onde) {
        new Thread(() -> {
            String frase = guardar ? Meus.guardarEm(getApplicationContext(), onde) : Meus.reporDe(getApplicationContext(), onde);
            if (!guardar) juntarMeus();
            copiaFeita(frase);
        }, "copia").start();
    }

    private void copiaFeita(String frase) {
        dizer("copiaFeita(" + JSONObject.quote(frase) + ")");
    }

    /** A workout from the app that changed may already have its heart rate on the phone. */
    private void juntarMeus() {
        FILA.execute(() -> {
            try {
                if (Meus.juntar(getFilesDir())) js("redesenhar()");
            } catch (IOException | RuntimeException erro) {
                Registo.erro("treinos da app por juntar", erro);
            }
        });
    }

    /** While the file is being chosen, Android may have closed the app: the page hears about it when it is back. */
    private void dizer(String codigo) {
        runOnUiThread(() -> {
            if (pronta) js(codigo);
            else porDizer = codigo;
        });
    }

    @Override
    public void onRequestPermissionsResult(int pedido, String[] nomes, int[] respostas) {
        super.onRequestPermissionsResult(pedido, nomes, respostas);
        if (respostas.length == 0) return; // there was already a question open: the answer that counts is the one to that
        if (pedido == PEDIR_SAUDE) {
            respondeuSaude();
            return;
        }
        Trabalho.confirmar(this);
        js("redesenhar()"); // if it was not allowed, the page explains and has a button to the settings
    }

    /** It is connected if the person allowed something, even if it was not everything. The page says what is missing. */
    private void respondeuSaude() {
        boolean sim = !Saude.permitidas(this).isEmpty();
        if (sim) {
            Saude.ligar(this);
            Trabalho.agendar(getApplicationContext());
        }
        dizer("saudeRespondeu(" + sim + ")"); // Android may have closed the app behind its own screen
        if (sim) atualizar();
    }

    /** Android asks only once or twice. After that it says no straight away, showing nothing, and it can be turned on only in the settings. Returns false if there was already permission. */
    private boolean pedirNotificacoes(int pedido) {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false;
        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, pedido);
        return true;
    }

    private void pedirAviso() {
        Trabalho.criarCanal(this);
        if (pedirNotificacoes(PEDIR_AVISO)) return;
        Trabalho.confirmar(this);
        js("redesenhar()");
    }

    /** It stops counting right away; deleting waits for an update that may be halfway through. */
    private void largarSaude() {
        Saude.desligar(this);
        FILA.execute(() -> {
            Dados.esquecerRelogio(getApplicationContext());
            Widget.atualizar(getApplicationContext());
            js("redesenhar()");
        });
    }

    /** Pasting sometimes brings spaces and invisible characters that a key never has. */
    static String limpa(String chave) {
        return chave.replaceAll("[^\\x21-\\x7e]", "");
    }

    /** What the page can ask the app for. Runs outside the main thread. */
    final class Ponte {
        @JavascriptInterface
        public String lingua() {
            return Lingua.atual();
        }

        /** Every sentence in English, whatever the language: the page also uses them to recognise what was written in the other one. */
        @JavascriptInterface
        public String textos() {
            return Lingua.textos(getApplicationContext());
        }

        /** The page opens itself again right after this. */
        @JavascriptInterface
        public void mudarLingua(String lingua) {
            runOnUiThread(() -> pronta = false);
            Lingua.mudar(getApplicationContext(), lingua);
        }

        /** The tutorial opens by itself only until the person has seen it. */
        @JavascriptInterface
        public void tutorialVisto() {
            Dados.opcoes(MainActivity.this).edit().putBoolean("tutorial", true).commit();
        }

        @JavascriptInterface
        public String dados() {
            return Dados.paraEcra(getApplicationContext());
        }

        @JavascriptInterface
        public String curvas(String dia) {
            return Dados.curvas(getApplicationContext(), LocalDate.parse(dia));
        }

        /** Updates a day's curves, if needed, and tells the page when it is done. */
        @JavascriptInterface
        public void pedirCurvas(String dia) {
            LocalDate d = LocalDate.parse(dia);
            CURVAS.execute(() -> {
                String erro = Dados.curvasRecentes(getApplicationContext(), d) ? null : Saude.ligada(getApplicationContext()) ? Dados.pedirSaude(getApplicationContext(), d, false) : !Chaves.existe(getApplicationContext(), Chaves.GARMIN) ? Lingua.t("Falta ligar o Garmin.") : Dados.pedirCurvas(getApplicationContext(), Dados.rede, d);
                js("curvasLidas('" + d + "'," + (erro == null ? "null" : JSONObject.quote(erro)) + ")");
            });
        }

        @JavascriptInterface
        public String extras(String dia) {
            return Conta.extras(getApplicationContext(), LocalDate.parse(dia));
        }

        /** The same for what comes only with the Garmin account. */
        @JavascriptInterface
        public void pedirExtras(String dia) {
            LocalDate d = LocalDate.parse(dia);
            EXTRAS.execute(() -> {
                String erro = Saude.ligada(getApplicationContext()) ? Dados.pedirSaude(getApplicationContext(), d, true) : Conta.pedir(getApplicationContext(), Dados.rede, d);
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

        /** The other brands: opens Android's screen where the person chooses what the app may read. */
        @JavascriptInterface
        public void ligarSaude() {
            runOnUiThread(() -> {
                if (Saude.existe(MainActivity.this)) requestPermissions(Saude.pedir(), PEDIR_SAUDE);
            });
        }

        @JavascriptInterface
        public void pedirFundo() {
            runOnUiThread(() -> requestPermissions(Saude.pedirFundo(), PEDIR_FUNDO));
        }

        /** After two refusals Android stops asking, and this is the only way left. */
        @JavascriptInterface
        public void abrirSaude() {
            runOnUiThread(() -> {
                Intent[] ecras = Saude.ecras(MainActivity.this);
                for (int i = 0; i < ecras.length; i++) {
                    try {
                        startActivity(ecras[i]);
                        naSaude = true;
                        if (i > 0) Toast.makeText(MainActivity.this, Lingua.t("Abre «Permissões das apps» e escolhe {0}.", getString(R.string.nome)), Toast.LENGTH_LONG).show();
                        return;
                    } catch (ActivityNotFoundException | SecurityException erro) {
                        Registo.erro("sem ecrã de permissões", erro);
                    }
                }
            });
        }

        @JavascriptInterface
        public void desligarSaude() {
            largarSaude();
        }

        @JavascriptInterface
        public void pronto() {
            runOnUiThread(() -> {
                if (Dados.temLigacoes(MainActivity.this)) Trabalho.agendar(getApplicationContext());
                pronta = true;
                atualizarSeAntigo();
                if (porDizer != null) js(porDizer);
                porDizer = null;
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
                    if (Saude.ligada(MainActivity.this)) largarSaude(); // one watch at a time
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
            // Opens in the browser and not in the Garmin or Lyfta app, which do not have this page.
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

        /** Workout logging in the app. The permission is for the notice at the end of the rest; without it, logging works all the same. */
        @JavascriptInterface
        public void registo(boolean ligar) {
            Dados.opcoes(MainActivity.this).edit().putBoolean("registo", ligar).commit();
            if (ligar) {
                Descanso.criarCanais(getApplicationContext());
                runOnUiThread(() -> pedirNotificacoes(PEDIR_DESCANSO));
            } else Descanso.cancelar(getApplicationContext());
            js("redesenhar()");
        }

        /** Called at every tap: what has been entered so far is not lost if the app closes. */
        @JavascriptInterface
        public void guardarAtual(String json) {
            Meus.guardarAtual(getFilesDir(), json);
        }

        /** Returns empty text if it was saved, or what is wrong. */
        @JavascriptInterface
        public String guardarTreino(String json) {
            String erro = Meus.guardar(getFilesDir(), json);
            if (erro.isEmpty()) juntarMeus();
            return erro;
        }

        @JavascriptInterface
        public void apagarTreino(String id) {
            Meus.apagar(getFilesDir(), id);
        }

        @JavascriptInterface
        public void descanso(int segundos, String titulo, String texto) {
            Descanso.comecar(getApplicationContext(), segundos, titulo, texto);
        }

        @JavascriptInterface
        public void guardarCopia() {
            if (Meus.ler(getFilesDir()).isEmpty()) copiaFeita(Lingua.t("Ainda não há treinos para guardar."));
            else runOnUiThread(() -> escolherFicheiro(true));
        }

        @JavascriptInterface
        public void reporCopia() {
            runOnUiThread(() -> escolherFicheiro(false));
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
            runOnUiThread(() -> getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(Lingua.t("Relatório"), texto)));
        }

        @JavascriptInterface
        public void apagarTudo() {
            Trabalho.cancelar(getApplicationContext());
            Dados.apagarTudo(getApplicationContext());
            Widget.atualizar(getApplicationContext());
        }
    }
}
