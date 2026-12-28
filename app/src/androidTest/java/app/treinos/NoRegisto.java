package app.treinos;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.PowerManager;
import android.service.notification.StatusBarNotification;
import android.view.ViewGroup;
import android.webkit.WebView;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Workout logging inside Android: files, backup, matching with the watch, rest with the screen off, and permissions. */
final class NoRegisto {
    private static final String A_MEIO = "{\"exercicios\":[{\"nome\":\"Supino\",\"séries\":[[60,10],[60,null]]}],\"passo\":3}";
    private final NoTelemovel t;
    private final Context c;
    private final NotificationManager n;
    private final Rede rede;
    private final List<String> pedidos;
    private MainActivity.Ponte p;

    NoRegisto(NoTelemovel t, Context c, Rede rede, List<String> pedidos) {
        this.t = t;
        this.c = c;
        this.rede = rede;
        this.pedidos = pedidos;
        n = c.getSystemService(NotificationManager.class);
    }

    void correr(String caso) throws Exception {
        if (caso.equals("depois")) {
            depois();
            return;
        }
        if (caso.equals("igual")) {
            igual();
            return;
        }
        if (caso.equals("acabar")) {
            acabar(abrir());
            return;
        }
        NoTelemovel.limpar(c);
        n.cancelAll();
        MainActivity a = abrir();
        if (caso.equals("guardar")) guardar();
        else if (caso.equals("descanso")) descanso(true);
        else if (caso.equals("mudo")) descanso(false);
        else if (caso.equals("antes")) antes();
        else if (caso.equals("pagina")) pagina(a);
        else if (caso.equals("fazer")) fazer(a);
        else permissao(a, caso);
    }

    private MainActivity abrir() {
        MainActivity a = (MainActivity) t.startActivitySync(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        p = a.new Ponte();
        return a;
    }

    private static JSONObject serie(String nome, double peso, int reps, Object rir, long quando) {
        return J.obj("exercicio", nome, "peso", peso, "reps", reps, "rir", rir, "quando", quando);
    }

    private static JSONObject treino(long inicio, JSONObject... series) {
        return J.obj("id", String.valueOf(inicio), "titulo", "Peito", "inicio", inicio, "fim", inicio + 2_400_000, "series", new JSONArray(List.of(series)));
    }

    private JSONObject ecra() throws Exception {
        return new JSONObject(p == null ? Dados.paraEcra(c) : p.dados());
    }

    private JSONObject registo() throws Exception {
        return ecra().getJSONObject("registo");
    }

    // ---------- Saving, backing up and matching ----------

    private void guardar() throws Exception {
        t.ver("vem sempre, desligado e vazio", registo().toString().equals("{\"ligado\":false,\"atual\":null,\"treinos\":[]}"), registo());
        p.registo(true);
        t.ver("liga", registo().getBoolean("ligado"), true);
        Rede nenhuma = (m, u, a) -> { throw new AssertionError("pediu " + u); };
        Dados.atualizar(c, nenhuma, x -> {});
        t.ver("sem contas não pede nada à internet", !Dados.precisa(c, LocalDateTime.now()) && !Dados.temLigacoes(c) && !new File(c.getFilesDir(), Dados.ESTADO).exists(), true);

        long antes = System.nanoTime();
        for (int i = 0; i < 50; i++) p.guardarAtual(A_MEIO.replace("3}", i + "}"));
        t.ver("treino a meio", registo().getJSONObject("atual").toString().equals(new JSONObject(A_MEIO.replace("3}", "49}")).toString()), registo().get("atual") + ", " + (System.nanoTime() - antes) / 50_000 + " µs por toque");
        // 23 December at 18:32 is when the watch's sample workout starts; the other one is there so that the activity, which has today's date in the list, gets downloaded.
        long inicio = 1_798_050_720_000L, hoje = System.currentTimeMillis() - 3_600_000;
        JSONObject comRelogio = treino(inicio, serie("Supino", 60, 10, 2, inicio + 300_000), serie("Supino", 60, 9, 1.5, inicio + 500_000), serie("Supino", 60, 8, 0, inicio + 700_000), serie("Flexões", 0, 20, JSONObject.NULL, inicio + 900_000));
        String erro = p.guardarTreino(comRelogio.toString()) + p.guardarTreino(treino(hoje, serie("Remo", 40, 10, JSONObject.NULL, hoje + 60_000)).toString());
        JSONArray l = registo().getJSONArray("treinos");
        t.ver("guarda", erro.isEmpty() && l.length() == 2 && l.getJSONObject(0).getInt("volume") == 1620 && l.getJSONObject(0).getJSONArray("series").toString().equals("[[\"Supino\",60,10,80,2],[\"Supino\",60,9,78,1.5],[\"Supino\",60,8,76,0],[\"Flexões\",0,20,null]]"), erro + l);
        t.ver("recusa e explica", p.guardarTreino(treino(inicio, serie("Remo", -5, 10, 1, inicio)).toString()).equals("O peso em «Remo» não está certo.") && registo().getJSONArray("treinos").length() == 2, p.guardarTreino("{"));
        p.guardarAtual("");
        t.ver("o treino a meio sai", registo().isNull("atual"), true);

        // A backup to a file and back.
        File f = new File(c.getExternalFilesDir(null), "copia.json");
        Uri onde = Uri.fromFile(f);
        String frase = Meus.guardarEm(c, onde);
        t.ver("guardar cópia", frase.equals("Cópia guardada, com 2 treinos.") && f.length() > 300, frase + " " + f.length() + " bytes");
        String original = registo().getJSONArray("treinos").toString();
        p.apagarTreino(String.valueOf(inicio));
        t.ver("apagar", registo().getJSONArray("treinos").length() == 1, registo().getJSONArray("treinos").length());
        frase = Meus.reporDe(c, onde);
        t.ver("repor", frase.equals("Entrou 1 treino.") && registo().getJSONArray("treinos").toString().equals(original), frase);
        Dados.escrever(f, "[".repeat(3_000_000));
        frase = Meus.reporDe(c, onde);
        t.ver("ficheiro estragado", frase.equals("Este ficheiro não é uma cópia dos teus treinos.") && registo().getJSONArray("treinos").toString().equals(original), frase);
        Dados.escrever(f, " ".repeat(Meus.MAX_COPIA + 10));
        frase = Meus.reporDe(c, onde);
        t.ver("ficheiro gigante", frase.startsWith("Este ficheiro é grande demais") && registo().getJSONArray("treinos").toString().equals(original), frase);
        frase = Meus.reporDe(c, Uri.fromFile(new File(c.getExternalFilesDir(null), "nada.json"))) + " " + Meus.guardarEm(c, Uri.parse("content://nao.existe/1"));
        t.ver("ficheiro que não há", frase.equals("Não consegui ler o ficheiro. Não mudei nada. Não consegui guardar a cópia. Experimenta noutra pasta."), frase);
        f.delete();

        // With Garmin and without Lyfta: it downloads only the activity from the day of the workout, and matches it.
        Chaves.guardar(c, Chaves.GARMIN, "chave-secreta-çã");
        Dados.atualizar(c, rede, x -> {});
        JSONArray s = ecra().getJSONArray("sessoes");
        t.ver("com o Garmin e sem o Lyfta", s.length() == 1 && ecra().getJSONArray("avisos").length() == 0 && s.getJSONObject(0).getString("meu").equals(String.valueOf(inicio)) && s.getJSONObject(0).getString("modo").equals("app")
                && s.getJSONObject(0).getString("data").equals(registo().getJSONArray("treinos").getJSONObject(0).getString("data")) && !s.getJSONObject(0).getJSONArray("series").getJSONObject(2).isNull("fc_media") && ecra().getJSONArray("lyfta").length() == 0,
                s.length() + " sessão, " + (s.length() == 0 ? "" : s.getJSONObject(0).getString("modo") + " " + s.getJSONObject(0).get("series")));
        t.ver("pediu um ficheiro", conta("/files/activity/") == 1, conta("/files/activity/"));
        p.apagarTreino(String.valueOf(inicio));
        t.ver("sem o treino, a sessão sai", ecra().getJSONArray("sessoes").length() == 0, true);
        p.guardarTreino(comRelogio.toString());
        for (int i = 0; i < 40 && ecra().getJSONArray("sessoes").length() == 0; i++) Thread.sleep(500);
        t.ver("e volta logo, sem internet", ecra().getJSONArray("sessoes").length() == 1 && conta("/files/activity/") == 1, ecra().getJSONArray("sessoes").length());

        // With Lyfta as well: each one keeps its own.
        Chaves.guardar(c, Chaves.LYFTA, "L");
        Dados.atualizar(c, rede, x -> {});
        JSONObject e = ecra();
        int doLyfta = new JSONArray(Dados.ler(new File(c.getFilesDir(), Dados.SESSOES), "[]")).length(), meus = 0;
        for (JSONObject x : J.lista(e.get("sessoes"))) if (x.has("meu")) meus++;
        t.ver("com o Lyfta também", e.getJSONArray("lyfta").length() > 100 && !e.getJSONArray("lyfta").toString().contains("\"meu\"") && doLyfta > 0 && meus == 1 && e.getJSONArray("sessoes").length() == doLyfta + 1, e.getJSONArray("lyfta").length() + " do Lyfta, " + doLyfta + " sessões dele e " + meus + " da app");
        Dados.atualizar(c, (m, u, a) -> { if (u.contains("lyfta")) throw new Rede.ErroHttp(401); return rede.pedir(m, u, a); }, x -> {});
        t.ver("com o Lyfta a falhar fica tudo", ecra().getJSONArray("sessoes").toString().equals(e.getJSONArray("sessoes").toString()) && ecra().getJSONArray("avisos").length() == 1, ecra().getJSONArray("avisos"));

        String r = p.relatorio();
        t.ver("relatório sem exercícios nem pesos", r.contains("Registo na app: ligado, treinos: 2, juntos: 1\n") && !r.contains("Supino") && !r.contains("Remo") && !r.contains("1620") && !r.contains(String.valueOf(inicio)), r.substring(r.indexOf("Registo na app"), r.indexOf("\n", r.indexOf("Registo na app"))));
        p.registo(false);
        t.ver("desligado, os treinos ficam", !registo().getBoolean("ligado") && registo().getJSONArray("treinos").length() == 2, true);
        p.descanso(300, "a", "b");
        p.guardarAtual(A_MEIO);
        p.apagarTudo();
        String sobra = String.join(" ", c.getFilesDir().list());
        t.ver("apagar tudo leva isto também", registo().toString().equals("{\"ligado\":false,\"atual\":null,\"treinos\":[]}") && !alarme() && !sobra.contains("meus") && !sobra.contains("a-meio"), sobra.isEmpty() ? "pasta vazia" : sobra);
    }

    private int conta(String parte) {
        int k = 0;
        for (String u : pedidos) if (u.contains(parte)) k++;
        return k;
    }

    // ---------- Rest ----------

    /** Whether an alarm of this app is waiting. Further down, Android also lists the ones that have gone off. */
    private boolean alarme() throws Exception {
        String tudo = t.comando("dumpsys alarm");
        int de = tudo.indexOf("pending alarms:"), ate = tudo.indexOf("LazyAlarmStore", de);
        if (de < 0 || ate < 0) throw new IllegalStateException("não percebo a lista de alarmes deste Android");
        return tudo.substring(de, ate).contains("app.treinos/.Descanso");
    }

    private StatusBarNotification notificacao(int id) {
        for (StatusBarNotification s : n.getActiveNotifications()) if (s.getId() == id) return s;
        return null;
    }

    private String todas() {
        String s = "";
        for (StatusBarNotification x : n.getActiveNotifications()) s += x.getId() + " " + x.getNotification().getChannelId() + " «" + x.getNotification().extras.getCharSequence("android.title") + "» ";
        return s.isEmpty() ? "nenhuma" : s.trim();
    }

    /** When it vibrated because of this app, according to Android's own record. */
    private List<Long> vibracoes() throws Exception {
        List<Long> l = new ArrayList<>();
        for (String linha : t.comando("dumpsys vibrator_manager").split("\n")) {
            Matcher m = Pattern.compile("startTime: (\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3}).*status: (\\w+)").matcher(linha);
            if (linha.contains("app.treinos") && m.find() && m.group(2).startsWith("finished"))
                l.add(LocalDateTime.parse(java.time.LocalDate.now().getYear() + "-" + m.group(1), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        l.sort(null);
        return l;
    }

    private long esperarVibracao(int quantas, int segundos) throws Exception {
        for (long fim = System.currentTimeMillis() + segundos * 1000L; System.currentTimeMillis() < fim; Thread.sleep(1500)) if (vibracoes().size() > quantas) return vibracoes().get(vibracoes().size() - 1);
        return 0;
    }

    private void descanso(boolean deixa) throws Exception {
        p.registo(true);
        t.ver("notificações", n.areNotificationsEnabled() == deixa, n.areNotificationsEnabled() ? "permitidas" : "bloqueadas");
        t.ver("alarme exato permitido", c.getSystemService(AlarmManager.class).canScheduleExactAlarms(), true);
        t.ver("canais", n.getNotificationChannel(Descanso.CONTAGEM).getImportance() == NotificationManager.IMPORTANCE_LOW && n.getNotificationChannel(Descanso.FIM).getImportance() == NotificationManager.IMPORTANCE_HIGH, n.getNotificationChannel(Descanso.CONTAGEM).getName() + ", " + n.getNotificationChannel(Descanso.FIM).getName());

        // One minute, with the screen off and the phone in Android's deepest sleep.
        int antes = vibracoes().size();
        long pedido = System.currentTimeMillis(), certo = pedido + 60_000;
        p.descanso(60, "Já podes começar", "Supino, série 3 de 4");
        t.comando("input keyevent KEYCODE_SLEEP");
        Thread.sleep(4000);
        t.comando("dumpsys deviceidle enable");
        String fundo = t.comando("dumpsys deviceidle force-idle").trim();
        StatusBarNotification s = notificacao(Descanso.ID_CONTAGEM);
        Notification x = s == null ? null : s.getNotification();
        if (deixa) t.ver("a contar", x != null && x.when - certo < 500 && (x.flags & Notification.FLAG_ONGOING_EVENT) != 0 && (x.flags & Notification.FLAG_LOCAL_ONLY) != 0 && x.extras.getBoolean("android.chronometerCountDown") && "Supino, série 3 de 4".contentEquals(x.extras.getCharSequence("android.text")) && notificacao(Descanso.ID_FIM) == null, todas());
        else t.ver("não mostra nada", n.getActiveNotifications().length == 0, todas());
        t.ver("alarme marcado, ecrã apagado", alarme() && !c.getSystemService(PowerManager.class).isInteractive(), fundo);
        long vibrou = esperarVibracao(antes, 120);
        t.ver("vibra no fim, com o ecrã apagado", vibrou > 0 && Math.abs(vibrou - certo) < 3000 && !c.getSystemService(PowerManager.class).isInteractive(), vibrou == 0 ? "não vibrou" : (vibrou - certo) + " ms depois da hora pedida");
        s = notificacao(Descanso.ID_FIM);
        if (deixa) t.ver("notificação do fim", s != null && notificacao(Descanso.ID_CONTAGEM) == null && Descanso.FIM.equals(s.getNotification().getChannelId()) && "Já podes começar".contentEquals(s.getNotification().extras.getCharSequence("android.title")) && (s.getNotification().flags & Notification.FLAG_LOCAL_ONLY) == 0, s == null ? "nenhuma" : (s.getPostTime() - certo) + " ms depois; " + todas());
        else t.ver("sem notificação do fim", n.getActiveNotifications().length == 0, todas());
        t.ver("só um alarme", !alarme(), true);
        t.ver("o Android estava mesmo a dormir", t.comando("dumpsys deviceidle get deep").trim().equals("IDLE"), fundo);
        t.comando("dumpsys deviceidle unforce");
        t.comando("dumpsys deviceidle disable");
        t.comando("input keyevent KEYCODE_WAKEUP");
        t.comando("wm dismiss-keyguard");
        for (int i = 0; i < 40 && notificacao(Descanso.ID_FIM) != null; i++) Thread.sleep(500);
        t.ver("ao voltar à app, a do fim sai", n.getActiveNotifications().length == 0, todas());

        // Another countdown in place of the first, and cancelling.
        antes = vibracoes().size();
        p.descanso(70, "Primeira", "");
        long segunda = System.currentTimeMillis() + 8000;
        p.descanso(8, "Segunda", "");
        vibrou = esperarVibracao(antes, 40);
        s = notificacao(Descanso.ID_FIM);
        t.ver("a segunda substitui a primeira", vibrou > 0 && Math.abs(vibrou - segunda) < 3000 && !alarme() && (!deixa || s != null && "Segunda".contentEquals(s.getNotification().extras.getCharSequence("android.title"))), vibrou == 0 ? "não vibrou" : (vibrou - segunda) + " ms depois da hora, " + todas());
        antes = vibracoes().size();
        p.descanso(10, "Não devia aparecer", "");
        Thread.sleep(1500);
        p.descanso(0, "", "");
        t.ver("0 cancela", !alarme() && n.getActiveNotifications().length == 0, todas());
        t.ver("e não vibra", esperarVibracao(antes, 14) == 0 && n.getActiveNotifications().length == 0, true);
    }

    // ---------- Closing the app ----------

    private void antes() throws Exception {
        long inicio = System.currentTimeMillis() - 3_000_000;
        p.registo(true);
        t.ver("guardado", p.guardarTreino(treino(inicio, serie("Supino", 60, 10, 2, inicio + 300_000)).toString()).isEmpty(), true);
        p.guardarAtual(A_MEIO);
        long pedido = System.currentTimeMillis();
        p.descanso(75, "Com a app fechada", "Supino");
        t.ver("a contar", alarme(), "acaba às " + java.time.Instant.ofEpochMilli(pedido + 75_000));
    }

    private void depois() throws Exception {
        JSONObject r = registo();
        t.ver("o treino a meio sobrevive", r.getBoolean("ligado") && String.valueOf(r.opt("atual")).equals(new JSONObject(A_MEIO).toString()), r.opt("atual"));
        t.ver("e o guardado também", r.getJSONArray("treinos").length() == 1 && r.getJSONArray("treinos").getJSONObject(0).getInt("volume") == 600, r.getJSONArray("treinos").length());
    }

    // ---------- Through the page, with a finger ----------

    /** The same requests, but made from the page, and the backup through Android's file picker. */
    private void pagina(MainActivity a) throws Exception {
        t.verJanelas();
        WebView web = web(a, "redesenhar");
        String r = t.js(web, "Android.registo(true); JSON.parse(Android.dados()).registo.ligado");
        t.ver("liga pela página", r.equals("true"), r);
        r = t.js(web, "Android.guardarTreino(JSON.stringify({ id: '1767200000000', titulo: 'Péito', inicio: 1767200000000, fim: 1767200900000, series: [{ exercicio: 'Supino', peso: 62.5, reps: 8, rir: null, quando: 1767200300000 }] })) + '|' + Android.guardarTreino('{') + '|' + JSON.stringify(JSON.parse(Android.dados()).registo.treinos[0].series)");
        t.ver("guarda pela página", r.equals("|Não consegui ler este treino.|[[\"Supino\",62.5,8,79.2]]"), r);
        r = t.js(web, "Android.guardarAtual(JSON.stringify({ a: 'é «ó»' })); const x = JSON.stringify(JSON.parse(Android.dados()).registo.atual); Android.guardarAtual(''); x + JSON.parse(Android.dados()).registo.atual");
        t.ver("treino a meio pela página", r.equals("{\"a\":\"é «ó»\"}null"), r);
        t.js(web, "Android.descanso(89.6, 'Fim', 'Série 2'); 1");
        t.ver("descanso pela página", alarme() && notificacao(Descanso.ID_CONTAGEM) != null, todas());
        t.js(web, "Android.descanso(0, '', ''); 1");
        t.ver("e cancela", !alarme() && notificacao(Descanso.ID_CONTAGEM) == null, todas());

        t.js(web, "window.recado = ''; window.copiaFeita = f => { recado = f; }; Android.guardarCopia(); 1");
        t.ver("abre o seletor e guardo", t.tocarTexto("SAVE", 120) || t.tocarTexto("Save", 20), true);
        r = recado(web);
        t.ver("a página sabe que a cópia ficou", r.equals("Cópia guardada, com 1 treino."), r);
        t.js(web, "Android.apagarTreino('1767200000000'); recado = ''; Android.reporCopia(); 1");
        t.ver("escolho o ficheiro", t.tocarTexto("treinos-" + java.time.LocalDate.now() + ".json", 120), true);
        r = recado(web);
        t.ver("e os treinos voltam", r.equals("Entrou 1 treino.") && registo().getJSONArray("treinos").length() == 1, r);
        t.js(web, "recado = ''; Android.apagarTreino('1767200000000'); Android.guardarCopia(); 1");
        r = recado(web);
        t.ver("sem treinos não abre nada", r.equals("Ainda não há treinos para guardar."), r);
    }

    /** Waits until the page is open and has this function. */
    private WebView web(MainActivity a, String funcao) throws Exception {
        WebView web = (WebView) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
        String r = "";
        for (int i = 0; i < 90 && !r.equals("function"); i++) {
            Thread.sleep(1000);
            r = t.js(web, "typeof " + funcao);
        }
        t.ver("a página está aberta", r.equals("function"), r);
        return web;
    }

    /** Taps the first button on the page with this text. */
    private boolean toque(WebView web, String texto) throws Exception {
        for (int i = 0; i < 30; i++) {
            if (t.js(web, "(() => { const b = [...document.querySelectorAll('button')].find(b => b.textContent.includes(" + JSONObject.quote(texto) + ")); if (b) b.click(); return !!b; })()").equals("true")) return true;
            Thread.sleep(1000);
        }
        return false;
    }

    private void foto(String nome) throws Exception {
        Thread.sleep(2500);
        t.comando("screencap -p /sdcard/Download/registo-" + nome + ".png");
    }

    /** Start to finish through the page's buttons: turns logging on, does a set, rests and leaves the workout halfway. */
    private void fazer(MainActivity a) throws Exception {
        WebView web = web(a, "comecarTreino");
        t.js(web, "ir('Força'); 1");
        t.ver("a Força pergunta onde registar", toque(web, "Aqui na app"), true);
        t.ver("começo um treino", toque(web, "Começar treino") && registo().getBoolean("ligado"), true);
        t.ver("escolho o exercício", toque(web, "Supino"), t.js(web, "rg.treino.ex.map(e => e.nome).join()"));
        foto("serie");
        t.ver("faço a série", toque(web, "Feita"), true);
        JSONObject atual = registo().optJSONObject("atual");
        t.ver("fica logo guardado", atual != null && atual.toString().matches(".*\"feita\":1\\d{12}.*"), atual);
        t.ver("começa a contar", alarme() && notificacao(Descanso.ID_CONTAGEM) != null, todas());
        for (int i = 0; i < 12 && !t.js(web, "rg.treino.pausa.fim - Date.now() < 16000").equals("true"); i++) toque(web, "−15");
        foto("descanso");
        for (int i = 0; i < 40 && notificacao(Descanso.ID_FIM) == null; i++) Thread.sleep(500);
        t.ver("e no fim avisa com a série seguinte", notificacao(Descanso.ID_FIM) != null && notificacao(Descanso.ID_CONTAGEM) == null, todas() + " | " + t.js(web, "document.getElementById('rg-rodape').textContent"));
        foto("fim");
    }

    /** After the app is force-stopped: it opens on the workout, finishes it and saves it. */
    private void acabar(MainActivity a) throws Exception {
        WebView web = web(a, "comecarTreino");
        String r = t.js(web, "pilha.map(d => d.tipo).join() + '|' + rgFeitas(rg.treino).length");
        t.ver("volta a abrir no treino", r.equals("rgTreino|1"), r);
        t.ver("acabo e guardo", toque(web, "Acabar treino") && toque(web, "Guardar treino"), true);
        JSONArray l = registo().getJSONArray("treinos");
        r = t.js(web, "pilha.map(d => d.tipo).join() + '|' + APP.lyfta.length");
        JSONObject atual = registo().optJSONObject("atual"); // the page also keeps here how long the person chose to rest
        t.ver("fica guardado e abre-se o treino", l.length() == 1 && (atual == null || atual.isNull("treino")) && r.equals("treino|1"), r + " " + atual + " " + l);
        foto("guardado");
        t.js(web, "abrir('definicoes'); document.querySelector('.rg-copia').scrollIntoView({ block: 'center' }); 1");
        foto("definicoes");
        t.ver("sem erros na página", !Registo.texto().contains("! página"), Registo.texto());
    }

    private String recado(WebView web) throws Exception {
        String r = "";
        for (int i = 0; i < 60 && r.isEmpty(); i++) {
            Thread.sleep(1000);
            r = t.js(web, "recado");
        }
        return r;
    }

    // ---------- Updating the app ----------

    /** Installed over an older version: the screen gets the same data that version left in ecra.json. */
    private void igual() throws Exception {
        JSONObject antes = new JSONObject(Dados.ler(new File(c.getExternalFilesDir(null), "ecra.json"), "{}")), depois = ecra();
        t.ver("quem já tinha a app continua em português", Lingua.atual().equals("pt"), Lingua.atual() + ", com o telemóvel em " + java.util.Locale.getDefault());
        t.ver("o registo vem desligado e vazio", depois.remove("registo").toString().equals("{\"ligado\":false,\"atual\":null,\"treinos\":[]}"), antes.remove("versao") + " para " + depois.remove("versao"));
        Object registo = antes.remove("registo"); // 1.5 did not have it
        t.ver("e já era assim", registo == null || registo.toString().equals("{\"ligado\":false,\"atual\":null,\"treinos\":[]}"), registo);
        Object visto = antes.remove("tutorial"); // 1.7 did not have it
        t.ver("o tutorial fica como estava", (visto == null ? Boolean.FALSE : visto).equals(depois.remove("tutorial")), visto);
        Object saude = antes.remove("saude"); // 1.8 did not have it
        JSONObject agora = (JSONObject) depois.remove("saude");
        t.ver("a ligação às outras marcas vem desligada", saude != null ? saude.toString().equals(String.valueOf(agora)) : agora != null && !agora.getBoolean("ligada") && (!agora.getBoolean("existe") || agora.getJSONArray("apps").length() == 0), agora);
        Object nome = antes.remove("nome"), novo = depois.remove("nome"); // Stryde until 1.9.1
        t.ver("o nome é o desta versão", novo.equals(c.getApplicationInfo().loadLabel(c.getPackageManager()).toString()), nome + " para " + novo);
        java.util.Set<String> campos = new java.util.TreeSet<>(), mudou = new java.util.TreeSet<>();
        for (JSONObject o : new JSONObject[] {antes, depois}) o.keys().forEachRemaining(campos::add);
        for (String x : campos) if (!String.valueOf(antes.opt(x)).equals(String.valueOf(depois.opt(x)))) mudou.add(x);
        t.ver("o resto vem igual", antes.length() > 8 && mudou.isEmpty() && antes.toString().equals(depois.toString()), campos + ", " + antes.toString().length() + " caracteres; mudou: " + mudou);
        Dados.atualizar(c, rede, x -> {});
        depois = ecra();
        for (String k : new String[] {"lyfta", "sessoes"}) t.ver("e depois de atualizar, " + k, antes.getJSONArray(k).length() > 0 && antes.getJSONArray(k).toString().equals(depois.getJSONArray(k).toString()), depois.getJSONArray(k).length());
        t.ver("sem ficheiros a mais", !String.join(" ", c.getFilesDir().list()).contains("meus"), String.join(" ", c.getFilesDir().list()));
    }

    // ---------- Permission ----------

    /** Turning logging on asks about notifications. It stays on whatever the answer, and does not touch the morning notification. */
    private void permissao(MainActivity a, String caso) throws Exception {
        t.verJanelas();
        Thread.sleep(3000);
        p.registo(true);
        boolean sim = caso.equals("sim");
        t.ver("o Android pergunta e respondo " + caso, t.tocar(sim ? "permission_allow_button" : "permission_deny_button", 90), true);
        for (int i = 0; i < 20 && n.areNotificationsEnabled() != sim; i++) Thread.sleep(500);
        Thread.sleep(2500);
        JSONObject e = ecra();
        t.ver("fica ligado", e.getJSONObject("registo").getBoolean("ligado") && n.areNotificationsEnabled() == sim, "notificações " + (n.areNotificationsEnabled() ? "permitidas" : "bloqueadas"));
        t.ver("o aviso da manhã não se mexe", !e.getBoolean("aviso") && !e.getBoolean("aviso_bloqueado") && n.getActiveNotifications().length == 0, todas());
        p.registo(false);
        // If the morning notification was still to be confirmed, it is still right after this question.
        if (sim) {
            p.aviso(true);
            for (int i = 0; i < 20 && n.getActiveNotifications().length == 0; i++) Thread.sleep(500);
            t.ver("e continua a ligar-se à parte", ecra().getBoolean("aviso") && todas().equals("1 manha «O aviso de manhã está ligado»"), todas());
        } else {
            p.aviso(true);
            Thread.sleep(3000);
            t.ver("e continua a pedir por si", t.tocar("permission_allow_button", 60) || ecra().getBoolean("aviso_bloqueado"), todas());
        }
        t.runOnMainSync(a::finish);
    }
}
