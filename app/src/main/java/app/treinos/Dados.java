package app.treinos;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Vai buscar os dados novos e guarda-os nos ficheiros privados da app. */
final class Dados {
    static final String GARMIN = "garmin.json", LYFTA = "lyfta.json", SESSOES = "sessoes.json", ESTADO = "estado.json", FORCA = "forca", CURVAS = "curvas";
    private static final Object UM_DE_CADA_VEZ = new Object();
    static volatile Rede rede = Registo.anotar(Rede.REAL); // os testes trocam-na por uma com respostas de exemplo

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

    /** Escreve ao lado e só depois troca, para nunca ficar meio ficheiro. */
    static void escrever(File f, String texto) throws IOException {
        File novo = new File(f.getPath() + ".novo");
        try (OutputStream s = new FileOutputStream(novo)) {
            s.write(texto.getBytes(StandardCharsets.UTF_8));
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

    /** Tudo o que o ecrã mostra, em JSON. */
    static String paraEcra(Context c) {
        JSONObject estado = objeto(new File(c.getFilesDir(), ESTADO));
        String quando = estado.has("quando") ? Instant.ofEpochMilli(estado.optLong("quando")).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)) : null;
        JSONArray avisos = estado.optJSONArray("avisos");
        boolean quer = opcoes(c).getBoolean("aviso", false), pode = Trabalho.podeAvisar(c);
        JSONObject resto = J.obj("avisos", avisos == null ? new JSONArray() : avisos, "quando", quando, "nome", c.getString(R.string.nome), "versao", versao(c), "conta", Conta.estado(c),
                "aviso", quer && pode, "aviso_bloqueado", quer && !pode,
                "chaves", J.obj("garmin", Chaves.existe(c, Chaves.GARMIN), "lyfta", Chaves.existe(c, Chaves.LYFTA)),
                "garmin", Contas.resumo(objeto(new File(c.getFilesDir(), GARMIN)), LocalDate.now()));
        String r = resto.toString();
        // Estes já estão guardados no formato do ecrã; juntá-los como texto evita relê-los.
        return r.substring(0, r.length() - 1) + ",\"previsoes\":" + ler(new File(c.getFilesDir(), Conta.PREVISOES), "{}") + ",\"lyfta\":" + ler(new File(c.getFilesDir(), LYFTA), "[]")
                + ",\"sessoes\":" + ler(new File(c.getFilesDir(), SESSOES), "[]") + "}";
    }

    static String versao(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException erro) {
            return "?";
        }
    }

    static boolean temChaves(Context c) {
        return Chaves.existe(c, Chaves.GARMIN) || Chaves.existe(c, Chaves.LYFTA);
    }

    /** Em segundo plano basta de 3 em 3 horas; de manhã, de hora a hora até chegarem os dados da noite. */
    static boolean precisa(Context c, LocalDateTime agora) {
        if (!temChaves(c)) return false;
        long minutos = (System.currentTimeMillis() - objeto(new File(c.getFilesDir(), ESTADO)).optLong("tentou")) / 60_000;
        boolean faltaNoite = agora.getHour() >= 5 && agora.getHour() < 13 && J.num(objeto(new File(c.getFilesDir(), GARMIN)), 2, "dias." + agora.toLocalDate() + ".sono") == null;
        return minutos < 0 || minutos >= (faltaNoite ? 45 : 170);
    }

    static void atualizar(Context c, Rede rede, Consumer<String> progresso) {
        synchronized (UM_DE_CADA_VEZ) {
            List<String> avisos = new ArrayList<>();
            if (!temChaves(c)) return;
            boolean algum = false;
            if (Chaves.existe(c, Chaves.GARMIN)) {
                try {
                    garmin(c, rede, progresso, avisos);
                    algum = true;
                } catch (IOException | RuntimeException | GeneralSecurityException erro) {
                    avisos.add(explicar("Garmin", erro));
                }
            }
            if (Chaves.existe(c, Chaves.LYFTA)) {
                try {
                    progresso.accept("A ler os treinos do Lyfta…");
                    lyfta(c, rede);
                    algum = true;
                } catch (IOException | RuntimeException erro) {
                    avisos.add(explicar("Lyfta", erro));
                }
            }
            Conta.atualizar(c, rede, progresso);
            try {
                File f = new File(c.getFilesDir(), ESTADO);
                long agora = System.currentTimeMillis();
                // "quando" é a hora dos dados que se veem; uma tentativa falhada não conta.
                Object quando = algum ? (Object) agora : objeto(f).opt("quando");
                escrever(f, J.obj("quando", quando, "tentou", agora, "avisos", new JSONArray(avisos)).toString());
            } catch (IOException erro) {
                Registo.erro("estado não guardado", erro);
            }
            Registo.guardar(c);
        }
    }

    private static String explicar(String nome, Exception erro) {
        if (erro instanceof Rede.ErroHttp e) {
            if (e.chaveRecusada()) return "O " + nome + " recusou a chave: está errada ou expirou. Cria outra e cola-a nas Definições.";
            return "O " + nome + " respondeu com um erro (" + e.codigo + "). Tenta mais tarde.";
        }
        if (erro instanceof java.net.UnknownHostException || erro instanceof java.net.SocketException || erro instanceof java.net.SocketTimeoutException)
            return "Sem ligação ao " + nome + ". Estás a ver os últimos dados guardados.";
        Registo.erro(nome, erro);
        return "Não consegui atualizar o " + nome + " (" + erro.getClass().getSimpleName() + ").";
    }

    private static String chave(Context c, String nome) throws IOException {
        String chave = Chaves.ler(c, nome);
        if (chave == null) throw new Rede.ErroHttp(401); // já não dá para decifrar: tem de ser colada outra vez
        return chave;
    }

    /** O acesso dura um dia; guarda-se para não pedir outro a cada atualização. */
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

    private static void garmin(Context c, Rede rede, Consumer<String> progresso, List<String> avisos) throws IOException, GeneralSecurityException {
        File f = new File(c.getFilesDir(), GARMIN);
        for (boolean novo = false; ; novo = true) {
            boolean jaHavia = Chaves.existe(c, Chaves.ACESSO);
            try {
                JSONObject dados = objeto(f);
                Garmin g = new Garmin(rede, acesso(c, rede, novo), dados, LocalDate.now());
                avisos.addAll(g.atualizar(progresso));
                escrever(f, dados.toString());
                if (Chaves.existe(c, Chaves.LYFTA)) forca(c, g, dados, progresso);
                pormenores(c, g, f, dados, progresso);
                return;
            } catch (Rede.ErroHttp erro) {
                if (!erro.chaveRecusada() || novo || !jaHavia) throw erro; // o acesso guardado pode ter expirado: tenta uma vez com outro
            }
        }
    }

    /** Idade física e curvas da última semana. Se falhar, o resto já está guardado e tenta-se na próxima vez. */
    private static void pormenores(Context c, Garmin g, File f, JSONObject dados, Consumer<String> progresso) {
        try {
            progresso.accept("A ler a frequência cardíaca…");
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

    /** As curvas de um dia já guardadas, ou texto vazio. */
    static String curvas(Context c, LocalDate dia) {
        return ler(ficheiroCurvas(c, dia), "");
    }

    /** Dois dias depois já não mudam; as de hoje e de ontem valem 15 minutos. Se vieram vazias, o relógio pode sincronizar mais tarde. */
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
        File f = ficheiroCurvas(c, dia);
        if (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) throw new IOException("sem espaço");
        String curvas = g.curvas(dia).toString();
        if (Chaves.existe(c, Chaves.GARMIN)) escrever(f, curvas); // podem ter apagado tudo entretanto
    }

    /** Vai buscar as curvas de um dia que se abriu no ecrã. Devolve null se correu bem, ou a explicação. */
    static String pedirCurvas(Context c, Rede rede, LocalDate dia) {
        for (boolean novo = false; ; novo = true) {
            try {
                guardarCurvas(c, new Garmin(rede, acesso(c, rede, novo), new JSONObject(), LocalDate.now()), dia);
                return null;
            } catch (Rede.ErroHttp erro) {
                if (erro.codigo != 401 || novo) return explicar("Garmin", erro);
            } catch (IOException | RuntimeException | GeneralSecurityException erro) {
                return explicar("Garmin", erro);
            }
        }
    }

    /** Descarrega a frequência cardíaca dos treinos de força que ainda não estão no telemóvel. */
    private static void forca(Context c, Garmin g, JSONObject dados, Consumer<String> progresso) throws IOException {
        File pasta = new File(c.getFilesDir(), FORCA);
        if (!pasta.isDirectory() && !pasta.mkdirs()) throw new IOException("sem espaço");
        JSONObject atividades = dados.optJSONObject("atividades");
        for (Iterator<String> i = atividades.keys(); i.hasNext(); ) {
            String id = i.next();
            File f = new File(pasta, id + ".json");
            if (!"forca".equals(J.texto(atividades.optJSONObject(id), "grupo")) || f.exists()) continue;
            progresso.accept("A ler os treinos de força…");
            byte[] zip;
            try {
                zip = g.ficheiro(id);
                if (zip.length < 2 || zip[0] != 'P' || zip[1] != 'K') continue; // em vez do ficheiro veio outra coisa: tenta da próxima vez
            } catch (Rede.ErroHttp erro) {
                if (erro.chaveRecusada()) throw erro;
                if (erro.codigo != 404) continue; // volta a tentar da próxima vez
                zip = new byte[0];
            } catch (IOException erro) {
                continue;
            }
            Forca.Atividade a = null;
            try {
                a = Forca.lerZip(zip);
            } catch (IOException | RuntimeException erro) {
                Registo.erro("ficheiro ilegível", erro); // não vale a pena voltar a pedi-lo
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
            for (String n : new String[] {Chaves.GARMIN, Chaves.LYFTA, Chaves.ACESSO}) Chaves.apagar(c, n);
            Conta.sair(c);
            opcoes(c).edit().clear().commit();
            apagar(c.getFilesDir());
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
