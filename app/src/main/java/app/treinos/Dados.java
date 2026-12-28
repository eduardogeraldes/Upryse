package app.treinos;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Fetches the new data and saves it in the app's private files. */
final class Dados {
    static final String GARMIN = "garmin.json", LYFTA = "lyfta.json", SESSOES = "sessoes.json", ESTADO = "estado.json", FORCA = "forca", CURVAS = "curvas";
    private static final Object UM_DE_CADA_VEZ = new Object();
    static volatile Rede rede = Registo.anotar(Rede.REAL); // the tests swap it for one with sample responses

    private Dados() {}

    static SharedPreferences opcoes(Context c) {
        return c.getSharedPreferences("opcoes", Context.MODE_PRIVATE);
    }

    static String ler(File f, String senao) {
        try (InputStream e = new FileInputStream(f)) {
            return new String(Rede.ler(e), StandardCharsets.UTF_8);
        } catch (IOException erro) {
            return senao;
        }
    }

    static void escrever(File f, String texto) throws IOException {
        escrever(f, texto, false);
    }

    /** Writes next to the file and only then swaps, so there is never half a file. With `mesmo`, waits until it is on disk: for what cannot be fetched again. */
    static void escrever(File f, String texto, boolean mesmo) throws IOException {
        File novo = new File(f.getPath() + ".novo");
        try (FileOutputStream s = new FileOutputStream(novo)) {
            s.write(texto.getBytes(StandardCharsets.UTF_8));
            if (mesmo) s.getFD().sync();
        }
        if (!novo.renameTo(f)) throw new IOException("não consegui guardar os dados");
    }

    static JSONObject objeto(File f) {
        try {
            return new JSONObject(ler(f, "{}"));
        } catch (JSONException erro) {
            return new JSONObject();
        }
    }

    /** Everything the screen shows, as JSON. */
    static String paraEcra(Context c) {
        JSONObject estado = objeto(new File(c.getFilesDir(), ESTADO));
        String quando = estado.has("quando") ? Instant.ofEpochMilli(estado.optLong("quando")).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)) : null;
        JSONArray avisos = avisos(estado);
        boolean quer = opcoes(c).getBoolean("aviso", false), pode = Trabalho.podeAvisar(c);
        JSONObject dados = objeto(new File(c.getFilesDir(), GARMIN));
        JSONObject resto = J.obj("avisos", avisos, "quando", quando, "nome", c.getString(R.string.nome), "versao", versao(c), "conta", Conta.estado(c), "saude", Saude.estado(c, dados),
                "aviso", quer && pode, "aviso_bloqueado", quer && !pode, "tutorial", opcoes(c).getBoolean("tutorial", false),
                "chaves", J.obj("garmin", Chaves.existe(c, Chaves.GARMIN), "lyfta", Chaves.existe(c, Chaves.LYFTA)),
                "garmin", Contas.resumo(dados, LocalDate.now()));
        String r = resto.toString();
        // These are already saved in the screen's format; joining them as text avoids reading them again.
        return r.substring(0, r.length() - 1) + ",\"previsoes\":" + ler(new File(c.getFilesDir(), Conta.PREVISOES), "{}") + ",\"lyfta\":" + ler(new File(c.getFilesDir(), LYFTA), "[]")
                + ",\"sessoes\":" + seguidas(ler(new File(c.getFilesDir(), SESSOES), "[]"), ler(new File(c.getFilesDir(), Meus.SESSOES), "[]"))
                + ",\"registo\":" + Meus.paraEcra(c.getFilesDir(), opcoes(c).getBoolean("registo", false)) + "}";
    }

    /** What went wrong in the last update, in the app's language. */
    static JSONArray avisos(JSONObject estado) {
        JSONArray l = estado.optJSONArray("avisos"), saida = new JSONArray();
        for (int i = 0; l != null && i < l.length(); i++) saida.put(Lingua.ler(l.opt(i)));
        return saida;
    }

    /** Two lists as text, joined into one. */
    static String seguidas(String a, String b) {
        return !b.startsWith("[{") || !b.endsWith("}]") ? a : !a.startsWith("[{") ? b : a.substring(0, a.length() - 1) + "," + b.substring(1);
    }

    static String versao(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException erro) {
            return "?";
        }
    }

    /** Whether there is anywhere to read from. */
    static boolean temLigacoes(Context c) {
        return Chaves.existe(c, Chaves.GARMIN) || Chaves.existe(c, Chaves.LYFTA) || Saude.ligada(c);
    }

    /** In the background, every 3 hours is enough; in the morning, every hour until the night's data arrives. */
    static boolean precisa(Context c, LocalDateTime agora) {
        if (!Chaves.existe(c, Chaves.GARMIN) && !Chaves.existe(c, Chaves.LYFTA) && !Saude.podeLer(c)) return false;
        long minutos = (System.currentTimeMillis() - objeto(new File(c.getFilesDir(), ESTADO)).optLong("tentou")) / 60_000;
        boolean faltaNoite = (Chaves.existe(c, Chaves.GARMIN) || Saude.podeLer(c)) && agora.getHour() >= 5 && agora.getHour() < 13 && J.num(objeto(new File(c.getFilesDir(), GARMIN)), 2, "dias." + agora.toLocalDate() + ".sono") == null;
        return minutos < 0 || minutos >= (faltaNoite ? 45 : 170);
    }

    /** For the background. It waits for a reading that is already running before asking whether one is due, so as not to read the same thing twice. */
    static void atualizarSePreciso(Context c, Rede rede) {
        synchronized (UM_DE_CADA_VEZ) {
            if (precisa(c, LocalDateTime.now())) atualizar(c, rede, t -> {});
        }
    }

    /** Returns true if the person left halfway through reading the band, which then has to be read again. */
    static boolean atualizar(Context c, Rede rede, Consumer<String> progresso) {
        synchronized (UM_DE_CADA_VEZ) {
            List<JSONArray> avisos = new ArrayList<>();
            if (!temLigacoes(c)) return false;
            boolean algum = false, aMeio = false;
            if (Chaves.existe(c, Chaves.GARMIN)) {
                try {
                    garmin(c, rede, progresso, avisos);
                    algum = true;
                } catch (IOException | RuntimeException | GeneralSecurityException erro) {
                    avisos.add(explicar("Garmin", erro));
                }
            } else if (Saude.podeLer(c)) {
                try {
                    saude(c, progresso, avisos);
                    algum = true;
                } catch (Leitura.Fechada erro) {
                    aMeio = true;
                    Registo.nota(Lingua.t("Saúde Connect: a app fechou a meio"));
                } catch (IOException | RuntimeException | LinkageError erro) {
                    avisos.add(explicarSaude(erro));
                }
            }
            if (Chaves.existe(c, Chaves.LYFTA)) {
                try {
                    progresso.accept(Lingua.t("A ler os treinos do Lyfta…"));
                    lyfta(c, rede);
                    algum |= !aMeio && (!Saude.ligada(c) || Saude.podeLer(c)); // with the band still to read, the data is not from now
                } catch (IOException | RuntimeException erro) {
                    avisos.add(explicar("Lyfta", erro));
                }
            }
            try {
                Meus.juntar(c.getFilesDir());
            } catch (IOException | RuntimeException erro) {
                Registo.erro("treinos da app por juntar", erro);
            }
            Conta.atualizar(c, rede, progresso);
            try {
                File f = new File(c.getFilesDir(), ESTADO);
                long agora = System.currentTimeMillis();
                // "quando" is the time of the data on screen; a failed attempt does not count.
                Object quando = algum ? (Object) agora : objeto(f).opt("quando");
                escrever(f, J.obj("quando", quando, "tentou", agora, "avisos", new JSONArray(avisos)).toString());
            } catch (IOException erro) {
                Registo.erro("estado não guardado", erro);
            }
            Registo.guardar(c);
            return aMeio;
        }
    }

    private static JSONArray explicar(String nome, Exception erro) {
        if (erro instanceof Rede.ErroHttp e) {
            if (e.chaveRecusada()) return Lingua.guardada("O {0} recusou a chave: está errada ou expirou. Cria outra e cola-a nas Definições.", nome);
            return Lingua.guardada("O {0} respondeu com um erro ({1}). Tenta mais tarde.", nome, e.codigo);
        }
        if (Rede.semLigacao(erro)) return Lingua.guardada("Sem ligação ao {0}. Estás a ver os últimos dados guardados.", nome);
        Registo.erro(nome, erro);
        return Lingua.guardada("Não consegui atualizar o {0} ({1}).", nome, erro.getClass().getSimpleName());
    }

    /** Health Connect is not the same on every phone, so a function that is missing there is one more way of failing, and not a crash. */
    private static JSONArray explicarSaude(Throwable erro) {
        if (erro instanceof Leitura.Fechada) return Lingua.guardada("Não consegui ler os dados da Saúde Connect. Tenta mais tarde.");
        Registo.erro("Saúde Connect", erro);
        return Lingua.guardada("Não consegui ler a Saúde Connect ({0}).", erro.getClass().getSimpleName());
    }

    private static String chave(Context c, String nome) throws IOException {
        String chave = Chaves.ler(c, nome);
        if (chave == null) throw new Rede.ErroHttp(401); // it can no longer be decrypted: it has to be pasted again
        return chave;
    }

    /** The token lasts a day; it is kept so as not to ask for another at every update. */
    private static String acesso(Context c, Rede rede, boolean novo) throws IOException, GeneralSecurityException {
        String guardado = novo ? null : Chaves.ler(c, Chaves.ACESSO);
        if (guardado != null) {
            int i = guardado.indexOf(' ');
            if (Long.parseLong(guardado.substring(0, i)) > System.currentTimeMillis()) return guardado.substring(i + 1);
        }
        String acesso = Garmin.entrar(rede, chave(c, Chaves.GARMIN));
        Chaves.guardar(c, Chaves.ACESSO, System.currentTimeMillis() + 20 * 3600_000L + " " + acesso);
        return acesso;
    }

    private static void garmin(Context c, Rede rede, Consumer<String> progresso, List<JSONArray> avisos) throws IOException, GeneralSecurityException {
        File f = new File(c.getFilesDir(), GARMIN);
        for (boolean novo = false; ; novo = true) {
            boolean jaHavia = Chaves.existe(c, Chaves.ACESSO);
            try {
                JSONObject dados = objeto(f);
                Garmin g = new Garmin(rede, acesso(c, rede, novo), dados, LocalDate.now());
                avisos.addAll(g.atualizar(progresso));
                escrever(f, dados.toString());
                forca(c, g, dados, progresso);
                pormenores(c, g, f, dados, progresso);
                return;
            } catch (Rede.ErroHttp erro) {
                if (!erro.chaveRecusada() || novo || !jaHavia) throw erro; // the stored token may have expired: tries once with another
            }
        }
    }

    /** Fitness age and the curves of the last week. If it fails, the rest is already saved and it tries again next time. */
    private static void pormenores(Context c, Garmin g, File f, JSONObject dados, Consumer<String> progresso) {
        try {
            progresso.accept(Lingua.t("A ler a frequência cardíaca…"));
            g.idade();
            escrever(f, dados.toString());
            LocalDate hoje = LocalDate.now();
            for (int k = 0; k < 7; k++) if (!curvasRecentes(c, hoje.minusDays(k))) guardarCurvas(c, g, hoje.minusDays(k));
        } catch (IOException | RuntimeException erro) {
            Registo.erro("pormenores por ler", erro);
        }
    }

    private static File ficheiroCurvas(Context c, LocalDate dia) {
        return new File(new File(c.getFilesDir(), CURVAS), dia + ".json");
    }

    /** The curves of a day that are already saved, or empty text. */
    static String curvas(Context c, LocalDate dia) {
        return ler(ficheiroCurvas(c, dia), "");
    }

    /** After two days they no longer change; today's and yesterday's are good for 15 minutes. If they came empty, the watch may sync later. */
    static boolean recente(File f, LocalDate dia, String... campos) {
        JSONObject guardadas = objeto(f);
        long lida = guardadas.optLong("lida"), idade = Math.abs(System.currentTimeMillis() - lida);
        if (lida <= 0) return false;
        LocalDate quando = Instant.ofEpochMilli(lida).atZone(ZoneId.systemDefault()).toLocalDate();
        if (!quando.isAfter(dia.plusDays(1))) return idade < 15 * 60_000L;
        for (String n : campos) if (guardadas.optJSONArray(n) != null && guardadas.optJSONArray(n).length() > 0) return true;
        return quando.isAfter(dia.plusDays(14)) || idade < 6 * 3_600_000L;
    }

    static boolean curvasRecentes(Context c, LocalDate dia) {
        return recente(ficheiroCurvas(c, dia), dia, "fc");
    }

    private static synchronized void guardarCurvas(Context c, Garmin g, LocalDate dia) throws IOException {
        String curvas = g.curvas(dia).toString();
        if (Chaves.existe(c, Chaves.GARMIN)) gravar(ficheiroCurvas(c, dia), curvas); // they may have deleted everything in the meantime
    }

    private static void gravar(File f, String texto) throws IOException {
        if (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) throw new IOException("sem espaço");
        escrever(f, texto);
    }

    // ---------- Other brands ----------

    private static void saude(Context c, Consumer<String> progresso, List<JSONArray> avisos) throws IOException {
        File f = new File(c.getFilesDir(), GARMIN);
        JSONObject dados = objeto(f);
        Leitura l = new Leitura(c);
        String antes = "" + dados.opt("lidas") + dados.opt("tentadas");
        try {
            avisos.addAll(l.atualizar(dados, LocalDate.now(), progresso));
        } finally {
            if (Saude.ligada(c)) escrever(f, dados.toString()); // what was read before it failed is good
        }
        // With something new allowed, the days already opened are missing it.
        if (!antes.equals("" + dados.opt("lidas") + dados.opt("tentadas"))) for (String n : new String[] {CURVAS, Conta.EXTRAS}) apagar(new File(c.getFilesDir(), n));
        progresso.accept(Lingua.t("A ler a frequência cardíaca…"));
        for (int k = 0; k < 7; k++) if (!curvasRecentes(c, LocalDate.now().minusDays(k))) curvasDaSaude(c, l, LocalDate.now().minusDays(k));
    }

    private static synchronized void curvasDaSaude(Context c, Leitura l, LocalDate dia) throws IOException {
        String curvas = l.curvas(dia).toString();
        if (Saude.ligada(c)) gravar(ficheiroCurvas(c, dia), curvas);
    }

    /** The curves, or the stages and steps by the hour, of a day opened on the screen. Returns null if it went well, or the explanation. */
    static String pedirSaude(Context c, LocalDate dia, boolean fases) {
        File f = fases ? Conta.ficheiro(c, dia) : ficheiroCurvas(c, dia);
        if (recente(f, dia, fases ? new String[] {"fases", "passos"} : new String[] {"fc"})) return null;
        try {
            if (!fases) {
                curvasDaSaude(c, new Leitura(c), dia);
                return null;
            }
            String texto = new Leitura(c).fases(dia).toString();
            synchronized (Dados.class) {
                if (Saude.ligada(c)) gravar(f, texto);
            }
            return null;
        } catch (IOException | RuntimeException | LinkageError erro) {
            return Lingua.ler(explicarSaude(erro));
        }
    }

    /** What came from the watch, for when it stops being that one. The workouts logged in the app stay. */
    static void esquecerRelogio(Context c) {
        synchronized (UM_DE_CADA_VEZ) {
            synchronized (Dados.class) {
                for (String n : new String[] {CURVAS, FORCA, Conta.EXTRAS}) apagar(new File(c.getFilesDir(), n));
                for (String n : new String[] {GARMIN, SESSOES}) {
                    File f = new File(c.getFilesDir(), n);
                    if (f.exists() && !f.delete()) android.util.Log.w("Treinos", "não apaguei " + n);
                }
            }
            try {
                Meus.juntar(c.getFilesDir());
            } catch (IOException | RuntimeException erro) {
                Registo.erro("treinos da app por juntar", erro);
            }
        }
    }

    /** Fetches the curves for a day opened on the screen. Returns null if it went well, or the explanation. */
    static String pedirCurvas(Context c, Rede rede, LocalDate dia) {
        for (boolean novo = false; ; novo = true) {
            try {
                guardarCurvas(c, new Garmin(rede, acesso(c, rede, novo), new JSONObject(), LocalDate.now()), dia);
                return null;
            } catch (Rede.ErroHttp erro) {
                if (erro.codigo != 401 || novo) return Lingua.ler(explicar("Garmin", erro));
            } catch (IOException | RuntimeException | GeneralSecurityException erro) {
                return Lingua.ler(explicar("Garmin", erro));
            }
        }
    }

    /** Downloads the heart rate of strength workouts not yet on the phone. Without Lyfta, only for days with workouts logged in the app. */
    private static void forca(Context c, Garmin g, JSONObject dados, Consumer<String> progresso) throws IOException {
        Set<String> dias = Chaves.existe(c, Chaves.LYFTA) ? null : Meus.dias(Meus.treinos(Meus.ler(c.getFilesDir())));
        if (dias != null && dias.isEmpty()) return;
        File pasta = new File(c.getFilesDir(), FORCA);
        if (!pasta.isDirectory() && !pasta.mkdirs()) throw new IOException("sem espaço");
        JSONObject atividades = dados.optJSONObject("atividades");
        for (Iterator<String> i = atividades.keys(); i.hasNext(); ) {
            String id = i.next();
            File f = new File(pasta, id + ".json");
            if (!"forca".equals(J.texto(atividades.optJSONObject(id), "grupo")) || f.exists() || dias != null && !Meus.nestesDias(atividades.optJSONObject(id), dias)) continue;
            progresso.accept(Lingua.t("A ler os treinos de força…"));
            byte[] zip;
            try {
                zip = g.ficheiro(id);
                if (zip.length < 2 || zip[0] != 'P' || zip[1] != 'K') continue; // something else came instead of the file: tries next time
            } catch (Rede.ErroHttp erro) {
                if (erro.chaveRecusada()) throw erro;
                if (erro.codigo != 404) continue; // tries again next time
                zip = new byte[0];
            } catch (IOException erro) {
                continue;
            }
            Forca.Atividade a = null;
            try {
                a = Forca.lerZip(zip);
            } catch (IOException | RuntimeException erro) {
                Registo.erro("ficheiro ilegível", erro); // not worth asking for it again
            }
            escrever(f, a == null ? "{}" : Forca.paraJson(a).toString());
        }
    }

    private static void lyfta(Context c, Rede rede) throws IOException {
        List<Lyfta.Treino> treinos = Lyfta.ler(rede, chave(c, Chaves.LYFTA));
        ZoneId zona = ZoneId.systemDefault();
        List<Forca.Atividade> atividades = new ArrayList<>();
        File[] ficheiros = new File(c.getFilesDir(), FORCA).listFiles((p, n) -> n.endsWith(".json"));
        if (ficheiros != null) for (File f : ficheiros) {
            JSONObject o = objeto(f);
            if (o.has("inicio")) atividades.add(Forca.deJson(o));
        }
        int[] par = Forca.juntar(treinos, atividades);
        JSONArray sessoes = new JSONArray();
        for (int i = 0; i < par.length; i++) if (par[i] >= 0) sessoes.put(Forca.analisar(treinos.get(i), atividades.get(par[i]), zona));
        escrever(new File(c.getFilesDir(), LYFTA), Forca.resumo(treinos, zona).toString());
        escrever(new File(c.getFilesDir(), SESSOES), sessoes.toString());
    }

    static void apagarTudo(Context c) {
        synchronized (UM_DE_CADA_VEZ) {
            Descanso.cancelar(c);
            for (String n : new String[] {Chaves.GARMIN, Chaves.LYFTA, Chaves.ACESSO}) Chaves.apagar(c, n);
            Conta.sair(c);
            Lingua.esquecerOResto(c);
            synchronized (Meus.class) { // so that no workout from the app is written again halfway through this
                apagar(c.getFilesDir());
            }
            Registo.esquecer();
        }
    }

    private static void apagar(File pasta) {
        File[] l = pasta.listFiles();
        if (l != null) for (File f : l) {
            if (f.isDirectory()) apagar(f);
            if (!f.delete()) android.util.Log.w("Treinos", "não apaguei " + f.getName());
        }
    }
}
