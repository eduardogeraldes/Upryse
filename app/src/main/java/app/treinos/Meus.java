package app.treinos;

import android.content.Context;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Workouts logged in the app itself. They exist only on this phone, so nothing is replaced or deleted without being able to read what was there. */
final class Meus {
    static final String TREINOS = "meus.json", ATUAL = "a-meio.json", SESSOES = "sessoes-meus.json";
    static final int MAX_COPIA = 5_000_000; // enough for more than ten years of workouts
    private static final int MAX_TREINO = 200_000, MAX_SERIES = 300;
    private static final long DIA = 86_400_000L, ANO_2000 = 946_684_800_000L;
    private static final String ILEGIVEL = Lingua.n("Não consegui ler este treino.");

    /** What is wrong with a workout, in a sentence to show. */
    static final class Recusado extends Exception {
        Recusado(String frase, Object... valores) {
            super(Lingua.t(frase, valores));
        }
    }

    private Meus() {}

    // ---------- What is accepted ----------

    private static String texto(Object v) {
        return v instanceof String s ? s.trim() : "";
    }

    private static Double numero(JSONObject o, String campo) {
        return o.opt(campo) instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
    }

    private static String fuso(String nome) {
        try {
            return nome.isEmpty() || nome.length() > 60 ? null : ZoneId.of(nome).getId();
        } catch (DateTimeException erro) {
            return null;
        }
    }

    /** The workout with only the known fields, all within what makes sense. */
    static JSONObject limpo(Object v, long agora) throws Recusado {
        if (!(v instanceof JSONObject o) || !(o.opt("series") instanceof JSONArray series)) throw new Recusado(ILEGIVEL);
        String id = texto(o.opt("id")), titulo = texto(o.opt("titulo")), fuso = fuso(texto(o.opt("fuso")));
        Double inicio = numero(o, "inicio"), fim = numero(o, "fim");
        if (id.isEmpty() || id.length() > 40) throw new Recusado(ILEGIVEL);
        if (titulo.length() > 100) throw new Recusado("O nome do treino é comprido demais.");
        if (inicio == null || inicio < ANO_2000 || inicio > agora + DIA) throw new Recusado("A data do treino não está certa. Vê a data e a hora do telemóvel.");
        if (series.length() == 0) throw new Recusado("Não há séries para guardar.");
        if (series.length() > MAX_SERIES) throw new Recusado("Este treino tem séries a mais.");
        JSONArray certas = new JSONArray();
        double ultima = inicio;
        for (int i = 0; i < series.length(); i++) {
            if (!(series.opt(i) instanceof JSONObject s)) throw new Recusado(ILEGIVEL);
            String nome = texto(s.opt("exercicio"));
            Double peso = numero(s, "peso"), reps = numero(s, "reps"), quando = numero(s, "quando"), rir = numero(s, "rir");
            if (nome.isEmpty()) throw new Recusado("Falta o nome de um exercício.");
            if (nome.length() > 120) throw new Recusado("Há um exercício com o nome comprido demais.");
            if (peso == null || peso < 0 || peso > 1500) throw new Recusado("O peso em «{0}» não está certo.", nome);
            if (reps == null || reps < 1 || reps > 1000 || reps != Math.rint(reps)) throw new Recusado("As repetições em «{0}» não estão certas.", nome);
            if (rir == null ? !s.isNull("rir") : rir < 0 || rir > 10) throw new Recusado("As repetições que ainda fazias em «{0}» têm de ser de 0 a 10.", nome);
            boolean sabe = quando != null && quando >= ANO_2000 && quando <= agora + DIA;
            if (sabe && quando - inicio <= DIA) ultima = Math.max(ultima, quando);
            certas.put(J.obj("exercicio", nome, "peso", peso, "reps", reps.intValue(), "rir", rir == null ? JSONObject.NULL : rir, "quando", sabe ? (Object) quando.longValue() : JSONObject.NULL));
        }
        // A workout left open from one day to the next ended at its last set.
        if (fim == null || fim < inicio || fim - inicio > DIA) fim = ultima;
        // The page turns the names of the exercises it knows into the language the app is in. Without this, they are in Portuguese.
        String lingua = Lingua.EN.equals(texto(o.opt("lingua"))) ? Lingua.EN : null;
        return J.obj("id", id, "titulo", titulo.isEmpty() ? Lingua.t("Treino") : titulo, "inicio", inicio.longValue(), "fim", fim.longValue(), "series", certas, "fuso", fuso, "lingua", lingua);
    }

    // ---------- Files ----------

    private static List<JSONObject> lista(String texto) throws JSONException {
        List<JSONObject> l = J.lista(new JSONArray(texto));
        l.sort((a, b) -> Long.compare(a.optLong("inicio"), b.optLong("inicio")));
        return l;
    }

    /** The saved workouts, in date order. */
    static List<JSONObject> ler(File pasta) {
        try {
            return lista(Dados.ler(new File(pasta, TREINOS), "[]"));
        } catch (JSONException erro) {
            Registo.nota(Lingua.t("! treinos da app ilegíveis")); // without the error, which carries the text of the file
            return new ArrayList<>();
        }
    }

    /** The same, but to be written over next: if it cannot be read, what is there is not lost. */
    private static List<JSONObject> paraMudar(File pasta) throws IOException {
        File f = new File(pasta, TREINOS);
        if (!f.exists()) return new ArrayList<>();
        String texto;
        try (InputStream e = new FileInputStream(f)) {
            texto = new String(Rede.ler(e), StandardCharsets.UTF_8);
        }
        try {
            return lista(texto);
        } catch (JSONException erro) {
            Registo.nota(Lingua.t("! treinos da app ilegíveis")); // without the error, which carries the text of the file
            if (!f.renameTo(new File(pasta, "meus-estragado-" + System.currentTimeMillis() + ".json"))) throw new IOException("não consegui pôr de lado o ficheiro estragado");
            return new ArrayList<>();
        }
    }

    private static void escrever(File pasta, List<JSONObject> l) throws IOException {
        l.sort((a, b) -> Long.compare(a.optLong("inicio"), b.optLong("inicio")));
        Dados.escrever(new File(pasta, TREINOS), new JSONArray(l).toString(), true);
    }

    /** Saves a workout, or replaces the one with the same number. Returns empty text, or what is wrong. */
    static synchronized String guardar(File pasta, String json) {
        try {
            if (json == null || json.length() > MAX_TREINO) return json == null ? Lingua.t(ILEGIVEL) : Lingua.t("Este treino é grande demais.");
            JSONObject novo = limpo(new JSONTokener(json).nextValue(), System.currentTimeMillis());
            String id = novo.optString("id"), fuso = null;
            List<JSONObject> l = paraMudar(pasta);
            for (Iterator<JSONObject> i = l.iterator(); i.hasNext(); ) {
                JSONObject t = i.next();
                if (!id.equals(t.optString("id"))) continue;
                fuso = J.texto(t, "fuso");
                i.remove();
            }
            // The time shown is the one where the workout took place, even if the person travels far afterwards.
            if (!novo.has("fuso")) J.por(novo, "fuso", fuso != null ? fuso : ZoneId.systemDefault().getId());
            l.add(novo);
            escrever(pasta, l);
            esquecerSessao(pasta, id);
            return "";
        } catch (Recusado erro) {
            return erro.getMessage();
        } catch (JSONException | StackOverflowError erro) {
            return Lingua.t(ILEGIVEL);
        } catch (IOException erro) {
            Registo.erro("treino por guardar", erro);
            return Lingua.t("Não consegui guardar o treino. Vê se o telemóvel ainda tem espaço.");
        }
    }

    static synchronized void apagar(File pasta, String id) {
        try {
            List<JSONObject> l = paraMudar(pasta);
            if (l.removeIf(t -> t.optString("id").equals(id))) escrever(pasta, l);
            esquecerSessao(pasta, id);
        } catch (IOException erro) {
            Registo.erro("treino por apagar", erro);
        }
    }

    /** The workout under way belongs to the page: it is stored and returned untouched. */
    static synchronized void guardarAtual(File pasta, String json) {
        File f = new File(pasta, ATUAL);
        try {
            if (json == null || json.isEmpty()) {
                if (f.exists() && !f.delete()) throw new IOException("não consegui apagar");
            } else if (json.length() <= 5 * MAX_TREINO) Dados.escrever(f, json);
        } catch (IOException erro) {
            Registo.erro("treino a meio por guardar", erro);
        }
    }

    private static Object atual(File pasta) {
        try {
            if (new JSONTokener(Dados.ler(new File(pasta, ATUAL), "")).nextValue() instanceof JSONObject o) return o;
        } catch (JSONException | StackOverflowError erro) {
            return JSONObject.NULL; // it also comes through here when there is no file
        }
        return JSONObject.NULL;
    }

    static JSONObject paraEcra(File pasta, boolean ligado) {
        return J.obj("ligado", ligado, "atual", atual(pasta), "treinos", Forca.resumo(treinos(ler(pasta)), ZoneId.systemDefault()));
    }

    // ---------- Backup to a file ----------

    static String copia(File pasta, String app) {
        return J.obj("app", app, "formato", 1, "treinos", new JSONArray(ler(pasta))).toString();
    }

    private static String quantos(int n) {
        return n == 1 ? Lingua.t("1 treino") : Lingua.t("{0} treinos", n);
    }

    static String guardarEm(Context c, Uri onde) {
        int n = ler(c.getFilesDir()).size();
        try (OutputStream s = c.getContentResolver().openOutputStream(onde, "wt")) {
            if (s == null) throw new IOException("sem ficheiro");
            s.write(copia(c.getFilesDir(), c.getString(R.string.nome)).getBytes(StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException erro) { // each file app fails in its own way
            Registo.erro("cópia por guardar", erro);
            return Lingua.t("Não consegui guardar a cópia. Experimenta noutra pasta.");
        }
        return Lingua.t("Cópia guardada, com {0}.", quantos(n));
    }

    static String reporDe(Context c, Uri de) {
        try (InputStream e = c.getContentResolver().openInputStream(de)) {
            if (e == null) throw new IOException("sem ficheiro");
            return repor(c.getFilesDir(), e);
        } catch (IOException | RuntimeException erro) {
            Registo.erro("cópia por ler", erro);
            return Lingua.t("Não consegui ler o ficheiro. Não mudei nada.");
        }
    }

    /** Adds the workouts from a backup to the ones already here. Those that already exist stay as they are. */
    static String repor(File pasta, InputStream entrada) throws IOException {
        ByteArrayOutputStream lido = new ByteArrayOutputStream();
        byte[] parte = new byte[16_384];
        for (int n; (n = entrada.read(parte)) > 0; lido.write(parte, 0, n))
            if (lido.size() + n > MAX_COPIA) return Lingua.t("Este ficheiro é grande demais para ser uma cópia dos teus treinos.");
        List<JSONObject> novos = new ArrayList<>();
        int maus = 0;
        try {
            Object o = new JSONTokener(new String(lido.toByteArray(), StandardCharsets.UTF_8)).nextValue();
            if (!((o instanceof JSONObject x ? x.opt("treinos") : o) instanceof JSONArray l)) return Lingua.t("Este ficheiro não é uma cópia dos teus treinos.");
            for (int i = 0; i < l.length(); i++) {
                try {
                    novos.add(limpo(l.opt(i), System.currentTimeMillis()));
                } catch (Recusado erro) {
                    maus++;
                }
            }
        } catch (JSONException | StackOverflowError | OutOfMemoryError erro) {
            return Lingua.t("Este ficheiro não é uma cópia dos teus treinos.");
        }
        int entraram = 0;
        synchronized (Meus.class) {
            List<JSONObject> l = paraMudar(pasta);
            Set<String> ids = new HashSet<>();
            for (JSONObject t : l) ids.add(t.optString("id"));
            for (JSONObject t : novos) {
                if (!ids.add(t.optString("id"))) continue;
                if (!t.has("fuso")) J.por(t, "fuso", ZoneId.systemDefault().getId());
                l.add(t);
                entraram++;
            }
            if (entraram > 0) escrever(pasta, l);
        }
        String resto = maus == 0 ? "" : " " + Lingua.t("Não consegui ler {0}.", quantos(maus));
        if (entraram > 0) return (entraram == 1 ? Lingua.t("Entrou {0}.", quantos(1)) : Lingua.t("Entraram {0}.", quantos(entraram))) + resto;
        return (novos.isEmpty() ? maus == 0 ? Lingua.t("Esta cópia não tem treinos.") : "" : Lingua.t("Estes treinos já cá estavam.")).concat(resto).trim();
    }

    // ---------- Watch ----------

    static List<Lyfta.Treino> treinos(List<JSONObject> guardados) {
        List<Lyfta.Treino> l = new ArrayList<>();
        for (JSONObject o : guardados) l.add(treino(o));
        return l;
    }

    /** In the same format as Lyfta's workouts, so nothing else notices the difference. */
    private static Lyfta.Treino treino(JSONObject o) {
        Lyfta.Treino t = new Lyfta.Treino();
        String fuso = fuso(o.optString("fuso"));
        long inicio = o.optLong("inicio"), fim = Math.max(inicio, o.optLong("fim")), ultima = 0;
        t.titulo = o.optString("titulo", Lingua.t("Treino"));
        t.inicio = Instant.ofEpochMilli(inicio);
        t.zona = fuso == null ? null : ZoneId.of(fuso);
        t.meu = o;
        for (JSONObject x : J.lista(o.opt("series"))) {
            Lyfta.Serie s = new Lyfta.Serie(x.optString("exercicio", "?"), J.ou0(J.num(x, 3, "peso")), x.optInt("reps"), "");
            s.rir = Lyfta.rir(J.campo(x, "rir"));
            s.quando = x.optLong("quando");
            if (s.quando <= fim) ultima = Math.max(ultima, s.quando);
            t.volume += s.peso * s.reps;
            t.series.add(s);
        }
        t.fim = Instant.ofEpochMilli(ultima > inicio ? ultima : fim);
        return t;
    }

    /** The days around these workouts: only what the watch recorded on them can belong to them. */
    static Set<String> dias(List<Lyfta.Treino> treinos) {
        Set<String> dias = new HashSet<>();
        for (Lyfta.Treino t : treinos) {
            LocalDate d = t.inicio.atZone(t.zona == null ? ZoneId.systemDefault() : t.zona).toLocalDate();
            for (int k = -1; k <= 1; k++) dias.add(d.plusDays(k).toString());
        }
        return dias;
    }

    static boolean nestesDias(JSONObject atividade, Set<String> dias) {
        String inicio = J.texto(atividade, "inicio");
        return inicio != null && inicio.length() >= 10 && dias.contains(inicio.substring(0, 10));
    }

    private static void esquecerSessao(File pasta, String id) throws IOException {
        File f = new File(pasta, SESSOES);
        if (!f.exists()) return;
        JSONArray ficam = new JSONArray();
        boolean mudou = false;
        for (JSONObject s : J.lista(sessoes(f))) {
            if (id.equals(s.optString("meu"))) mudou = true;
            else ficam.put(s);
        }
        if (mudou) Dados.escrever(f, ficam.toString());
    }

    private static JSONArray sessoes(File f) {
        try {
            return new JSONArray(Dados.ler(f, "[]"));
        } catch (JSONException erro) {
            return new JSONArray(); // it is done again at the next update
        }
    }

    /**
     * Matches these workouts with what the watch recorded, using only what is already on the phone. An activity Lyfta also uses
     * serves both, if they happened at the same time. Says whether anything changed.
     */
    static boolean juntar(File pasta) throws IOException {
        File f = new File(pasta, SESSOES), guardados = new File(pasta, TREINOS);
        while (true) {
            String antes = Dados.ler(guardados, "[]");
            List<Lyfta.Treino> meus = treinos(ler(pasta));
            String feito = meus.isEmpty() ? "[]" : comRelogio(pasta, meus).toString();
            synchronized (Meus.class) {
                if (!antes.equals(Dados.ler(guardados, "[]"))) continue; // one was saved or deleted in the meantime: again
                if (feito.equals(Dados.ler(f, "[]"))) return false;
                Dados.escrever(f, feito);
                return true;
            }
        }
    }

    private static JSONArray comRelogio(File pasta, List<Lyfta.Treino> meus) {
        Set<String> dias = dias(meus);
        List<Forca.Atividade> atividades = new ArrayList<>();
        JSONObject todas = Dados.objeto(new File(pasta, Dados.GARMIN)).optJSONObject("atividades");
        if (todas != null) for (Iterator<String> i = todas.keys(); i.hasNext(); ) {
            String id = i.next();
            if (!nestesDias(todas.optJSONObject(id), dias)) continue;
            JSONObject a = Dados.objeto(new File(new File(pasta, Dados.FORCA), id + ".json"));
            if (a.has("inicio")) atividades.add(Forca.deJson(a));
        }
        Set<Integer> doLyfta = new HashSet<>();
        for (int j : Forca.juntar(horasDoLyfta(pasta), atividades)) doLyfta.add(j);
        JSONArray saida = new JSONArray();
        int[] par = Forca.juntar(meus, atividades);
        for (int i = 0; i < par.length; i++) {
            if (par[i] < 0) continue;
            Lyfta.Treino t = meus.get(i);
            Forca.Atividade a = atividades.get(par[i]);
            if (Forca.emComum(t, a) == 0 && (doLyfta.contains(par[i]) || !marcadoDepois(t, a))) continue;
            JSONObject s = Forca.analisar(t, a, ZoneId.systemDefault());
            J.por(s, "meu", t.meu.optString("id"));
            saida.put(s);
        }
        return saida;
    }

    /** Someone who ticks the sets only after training ticks them all in one go. If that took as long as a workout, it was another one, without the watch. */
    private static boolean marcadoDepois(Lyfta.Treino t, Forca.Atividade a) {
        return a.inicio < t.inicio.toEpochMilli() && t.fim.toEpochMilli() - t.inicio.toEpochMilli() < t.series.size() * 60_000L;
    }

    /** Only what time the Lyfta workouts were, from what is stored. */
    private static List<Lyfta.Treino> horasDoLyfta(File pasta) {
        List<Lyfta.Treino> l = new ArrayList<>();
        try {
            for (JSONObject o : J.lista(new JSONArray(Dados.ler(new File(pasta, Dados.LYFTA), "[]")))) {
                Lyfta.Treino t = new Lyfta.Treino();
                t.inicio = LocalDateTime.parse(o.optString("data").replace(' ', 'T')).atZone(ZoneId.systemDefault()).toInstant();
                l.add(t);
            }
        } catch (JSONException | DateTimeException erro) {
            Registo.nota(Lingua.t("! treinos do Lyfta ilegíveis"));
        }
        return l;
    }
}
