package app.treinos;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Workouts logged in the app: saving, replacing, deleting, backing up and matching with the watch. The right values were worked out by hand. Runs on a computer. */
public class ProvaMeus {
    static int certos, falhas;
    /** The sample workout starts at 18:00 on 10 March 2026. */
    private static final long T0 = Instant.parse("2026-03-10T18:00:00Z").toEpochMilli();

    static void ver(String nome, Object lido, Object certo) {
        if (String.valueOf(lido).equals(String.valueOf(certo))) certos++;
        else {
            falhas++;
            System.out.println("FALHA " + nome + ": " + lido + "\n    em vez de " + certo);
        }
    }

    static JSONObject serie(String exercicio, Object peso, Object reps, Object rir, Object segundos) throws JSONException {
        return new JSONObject().put("exercicio", exercicio).put("peso", peso).put("reps", reps).put("rir", rir).put("quando", segundos instanceof Integer s ? (Object) (T0 + s * 1000L) : JSONObject.NULL);
    }

    static JSONObject treino(String id, long inicio, long fim, JSONObject... series) throws JSONException {
        return new JSONObject().put("id", id).put("titulo", "Peito").put("inicio", inicio).put("fim", fim).put("series", new JSONArray(List.of(series)));
    }

    /** Four sets, at 18:05, 18:08, 18:11 and 18:14. */
    static JSONObject exemplo() throws JSONException {
        return treino("a1", T0, T0 + 3_000_000, serie("Supino", 60, 10, 2, 300), serie("Supino", 60, 9, 1, 480), serie("Supino", 60, 8, 0, 660), serie("Flexões", 0, 20, JSONObject.NULL, 840));
    }

    static String linhas(Object v) throws JSONException {
        return ProvaContas.escrito(v, 9);
    }

    private static final List<File> PASTAS = new ArrayList<>();

    static File pasta() throws IOException {
        File p = Files.createTempDirectory("meus").toFile();
        PASTAS.add(p);
        return p;
    }

    static void apagarPastas() {
        PASTAS.forEach(ProvaMeus::apagar);
    }

    private static void apagar(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) apagar(x);
        f.delete();
    }

    static String bytes(File f) throws IOException {
        return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "(não há)";
    }

    private static InputStream entrada(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    private static JSONArray noEcra(File p) throws JSONException {
        return Meus.paraEcra(p, true).getJSONArray("treinos");
    }

    // ---------- Saving ----------

    private static void guardar() throws Exception {
        File p = pasta(), f = new File(p, Meus.TREINOS);
        ver("sem nada", linhas(Meus.paraEcra(p, false)), "{\"atual\":null,\"ligado\":false,\"treinos\":[]}");
        ver("guardar", Meus.guardar(p, exemplo().toString()), "");
        JSONObject t = noEcra(p).getJSONObject(0);
        ver("no ecrã", linhas(new JSONArray().put(t.get("data")).put(t.get("titulo")).put(t.get("volume")).put(t.get("series"))),
                "[\"2026-03-10 18:00\",\"Peito\",1620,[[\"Supino\",60,10,80,2],[\"Supino\",60,9,78,1],[\"Supino\",60,8,76,0],[\"Flexões\",0,20,null]]]");
        JSONObject certo = exemplo().put("fuso", "UTC");
        ver("o original volta igual", linhas(t.get("meu")), linhas(certo));

        // Replacing: the same number, other sets. And another workout, from the day before, which goes first.
        ver("trocar", Meus.guardar(p, treino("a1", T0, T0 + 600_000, serie("Remo", 42.5, 12, 1.5, 60)).toString()), "");
        ver("um de véspera", Meus.guardar(p, treino("b2", T0 - 86_400_000, T0 - 86_000_000, serie("Agachamento", 100, 1, JSONObject.NULL, JSONObject.NULL)).put("fuso", "America/Sao_Paulo").toString()), "");
        String dois = "";
        for (int i = 0; i < noEcra(p).length(); i++) dois += noEcra(p).getJSONObject(i).getString("data") + " " + noEcra(p).getJSONObject(i).getInt("volume") + " " + linhas(noEcra(p).getJSONObject(i).get("series")) + "; ";
        ver("por ordem, sem repetir", dois, "2026-03-09 15:00 100 [[\"Agachamento\",100,1,103.3]]; 2026-03-10 18:00 510 [[\"Remo\",42.5,12,59.5,1.5]]; ");
        ver("trocar mantém o fuso", Meus.guardar(p, treino("b2", T0 - 86_400_000, T0 - 86_000_000, serie("Agachamento", 100, 2, JSONObject.NULL, JSONObject.NULL)).toString()) + noEcra(p).getJSONObject(0).getString("data"), "2026-03-09 15:00");
        Meus.apagar(p, "não existe");
        ver("apagar o que não há", noEcra(p).length(), 2);
        Meus.apagar(p, "b2");
        ver("apagar", noEcra(p).length() + " " + noEcra(p).getJSONObject(0).getJSONObject("meu").getString("id"), "1 a1");
        ver("não sobram ficheiros", String.join(" ", p.list()), Meus.TREINOS);

        // What is refused, and nothing changes.
        String antes = bytes(f), ilegivel = "Não consegui ler este treino.", data = "A data do treino não está certa. Vê a data e a hora do telemóvel.", longe = "x".repeat(121);
        long agora = System.currentTimeMillis();
        JSONObject certa = serie("Supino", 60, 10, 2, 300);
        Object[][] maus = {
            {null, ilegivel}, {"", ilegivel}, {"{", ilegivel}, {"[]", ilegivel}, {"null", ilegivel}, {"olá", ilegivel}, {"[".repeat(150_000), ilegivel},
            {" ".repeat(200_001), "Este treino é grande demais."},
            {exemplo().put("series", 3), ilegivel}, {exemplo().put("series", new JSONArray().put(1)), ilegivel}, {exemplo().put("series", new JSONArray()), "Não há séries para guardar."},
            {exemplo().put("id", ""), ilegivel}, {exemplo().put("id", "x".repeat(41)), ilegivel}, {exemplo().put("id", 7), ilegivel},
            {exemplo().put("titulo", "x".repeat(101)), "O nome do treino é comprido demais."},
            {exemplo().put("inicio", 0), data}, {exemplo().put("inicio", "ontem"), data}, {exemplo().put("inicio", agora + 2 * 86_400_000L), data},
            {treino("c", T0, T0, serie(" ", 60, 10, 2, 300)), "Falta o nome de um exercício."}, {treino("c", T0, T0, serie(longe, 60, 10, 2, 300)), "Há um exercício com o nome comprido demais."},
            {treino("c", T0, T0, certa, serie("Remo", JSONObject.NULL, 10, 2, 300)), "O peso em «Remo» não está certo."}, {treino("c", T0, T0, serie("Remo", -1, 10, 2, 300)), "O peso em «Remo» não está certo."},
            {treino("c", T0, T0, serie("Remo", 1501, 10, 2, 300)), "O peso em «Remo» não está certo."}, {treino("c", T0, T0, serie("Remo", "60", 10, 2, 300)), "O peso em «Remo» não está certo."},
            {treino("c", T0, T0, serie("Remo", 60, 0, 2, 300)), "As repetições em «Remo» não estão certas."}, {treino("c", T0, T0, serie("Remo", 60, 7.5, 2, 300)), "As repetições em «Remo» não estão certas."},
            {treino("c", T0, T0, serie("Remo", 60, 1001, 2, 300)), "As repetições em «Remo» não estão certas."},
            {treino("c", T0, T0, serie("Remo", 60, 10, 11, 300)), "As repetições que ainda fazias em «Remo» têm de ser de 0 a 10."}, {treino("c", T0, T0, serie("Remo", 60, 10, "2", 300)), "As repetições que ainda fazias em «Remo» têm de ser de 0 a 10."}};
        for (Object[] m : maus) ver("recusa " + (m[0] == null ? "null" : m[0].toString().substring(0, Math.min(60, m[0].toString().length()))), Meus.guardar(p, m[0] == null ? null : m[0].toString()), m[1]);
        JSONObject muitas = exemplo();
        for (int i = 0; i < 297; i++) muitas.getJSONArray("series").put(certa);
        ver("séries a mais", Meus.guardar(p, muitas.toString()), "Este treino tem séries a mais.");
        ver("recusar não muda nada", bytes(f).equals(antes) && p.list().length == 1, true);

        // It was left open: it ends at the last set, at 18:14. The same if the end comes before the start or is missing.
        for (Object fim : new Object[] {T0 + 30 * 3_600_000L, T0 - 1, JSONObject.NULL}) ver("fim " + fim, Meus.guardar(p, exemplo().put("fim", fim).toString()) + (noEcra(p).getJSONObject(0).getJSONObject("meu").getLong("fim") - T0) / 1000, "840");

        // A broken file does not bring anything down and is set aside.
        Dados.escrever(f, "[{\"id\":\"a1\",\"ser");
        ver("ficheiro estragado", noEcra(p).length(), 0);
        ver("guardar por cima dele", Meus.guardar(p, exemplo().toString()) + noEcra(p).length(), "1");
        String deLado = "";
        for (File x : p.listFiles()) if (x.getName().startsWith("meus-estragado-")) deLado += bytes(x);
        ver("o estragado fica de lado", deLado, "[{\"id\":\"a1\",\"ser");
    }

    private static void aMeio() throws Exception {
        File p = pasta();
        Meus.guardarAtual(p, "{\"que\":[1,{\"seja\":\"é da página\"}]}");
        ver("treino a meio", linhas(Meus.paraEcra(p, true).get("atual")), "{\"que\":[1,{\"seja\":\"é da página\"}]}");
        Meus.guardarAtual(p, "{\"b\":2}");
        ver("fica o último", linhas(Meus.paraEcra(p, true).get("atual")), "{\"b\":2}");
        Meus.guardarAtual(p, "");
        ver("apagar o treino a meio", Meus.paraEcra(p, true).get("atual") + " " + p.list().length, "null 0");
        for (String mau : new String[] {"{", "[1]", "texto", " ", "[".repeat(150_000)}) {
            Dados.escrever(new File(p, Meus.ATUAL), mau);
            ver("treino a meio estragado", Meus.paraEcra(p, true).get("atual"), "null");
        }
    }

    // ---------- Backup ----------

    private static void copia() throws Exception {
        File a = pasta(), b = pasta(), f = new File(b, Meus.TREINOS);
        Meus.guardar(a, exemplo().toString());
        Meus.guardar(a, treino("b2", T0 - 86_400_000, T0 - 86_000_000, serie("Agachamento", 100, 5, 3, JSONObject.NULL)).toString());
        String copia = Meus.copia(a, "Upryse");
        ver("o que a cópia leva", new JSONObject(copia).getString("app") + " " + new JSONObject(copia).getInt("formato") + " " + new JSONObject(copia).getJSONArray("treinos").length(), "Upryse 1 2");
        ver("repor num telemóvel novo", Meus.repor(b, entrada(copia)), "Entraram 2 treinos.");
        ver("ida e volta", linhas(noEcra(b)), linhas(noEcra(a)));
        ver("repor outra vez", Meus.repor(b, entrada(copia)), "Estes treinos já cá estavam.");
        Meus.apagar(b, "b2");
        Meus.guardar(b, exemplo().put("titulo", "Mudei-o depois").toString());
        ver("repor só o que falta", Meus.repor(b, entrada("\ufeff" + copia)), "Entrou 1 treino.");
        ver("o que cá está fica", noEcra(b).getJSONObject(0).getString("titulo") + ", " + noEcra(b).getJSONObject(1).getString("titulo"), "Peito, Mudei-o depois");

        String antes = bytes(f), nao = "Este ficheiro não é uma cópia dos teus treinos.", grande = "Este ficheiro é grande demais para ser uma cópia dos teus treinos.";
        ver("cópia cortada", Meus.repor(b, entrada(copia.substring(0, copia.length() / 2))), nao);
        ver("vazio", Meus.repor(b, entrada("")), nao);
        ver("outra coisa", Meus.repor(b, entrada("<html><body>Olá</body></html>")), nao);
        ver("outro JSON", Meus.repor(b, entrada("{\"treinos\":{\"a\":1}}")), nao);
        ver("bytes ao calhas", Meus.repor(b, new ByteArrayInputStream(new byte[] {80, 75, 3, 4, 0, -1, -2, 7})), nao);
        ver("só parênteses", Meus.repor(b, entrada("[".repeat(4_000_000))), nao);
        ver("grande demais", Meus.repor(b, entrada(" ".repeat(Meus.MAX_COPIA + 1))), grande);
        ver("sem fim", Meus.repor(b, new InputStream() {
            @Override
            public int read() {
                return ' ';
            }
        }), grande);
        ver("sem treinos", Meus.repor(b, entrada("{\"treinos\":[]}")), "Esta cópia não tem treinos.");
        ver("só estragados", Meus.repor(b, entrada("{\"treinos\":[1,{},{\"id\":\"z\"}]}")), "Não consegui ler 3 treinos.");
        ver("nada mudou", bytes(f).equals(antes) && b.list().length == 1, true);
        JSONArray l = new JSONArray().put(exemplo().put("id", "novo")).put(exemplo().put("series", new JSONArray()));
        ver("um bom e um mau", Meus.repor(b, entrada(l.toString())) + " " + noEcra(b).length(), "Entrou 1 treino. Não consegui ler 1 treino. 3");
        ver("e se o que cá está não se ler", falhaAoLer(copia), "erro, e fica tudo como estava");
    }

    /** If the workout file cannot be read, it must not be written over. Here it is a folder with the same name. */
    private static String falhaAoLer(String copia) throws IOException {
        File p = pasta(), f = new File(p, Meus.TREINOS);
        f.mkdir();
        try {
            return Meus.repor(p, entrada(copia));
        } catch (IOException erro) {
            return Meus.guardar(p, "{}").isEmpty() || !f.isDirectory() ? "perdeu-se" : "erro, e fica tudo como estava";
        }
    }

    // ---------- RIR from Lyfta ----------

    private static void rir() throws Exception {
        JSONArray sets = new JSONArray();
        Object[] valores = {JSONObject.NULL, "", "3", 2, "2,5", "11", -1, "abc", 0, "NaN"};
        for (Object v : valores) sets.put(new JSONObject().put("weight", "50").put("reps", "10").put("rir", v));
        sets.put(new JSONObject().put("weight", "50").put("reps", "10"));
        JSONObject r = new JSONObject().put("total_pages", 1).put("workouts", new JSONArray().put(new JSONObject().put("title", "Costas").put("workout_perform_date", "2026-03-10 18:02:00")
                .put("exercises", new JSONArray().put(new JSONObject().put("excercise_name", "Remo").put("sets", sets)))));
        JSONArray series = Forca.resumo(Lyfta.ler((m, u, a) -> r.toString().getBytes(StandardCharsets.UTF_8), "L"), ZoneId.of("UTC")).getJSONObject(0).getJSONArray("series");
        String lidos = "";
        for (int i = 0; i < series.length(); i++) lidos += series.getJSONArray(i).length() == 4 ? "- " : linhas(series.getJSONArray(i).get(4)) + " ";
        ver("RIR do Lyfta", lidos, "- - 3 2 2.5 - - - 0 - - ");
    }

    // ---------- Watch ----------

    /** One value every 10 seconds, for 15 minutes: 100, except around the sets. */
    static JSONObject atividade(long inicio, int[]... marcas) throws JSONException {
        int[] v = new int[91];
        java.util.Arrays.fill(v, 100);
        int[][] zonas = {{270, 130, 130, 130, 130, 150, 150, 150}, {360, 110}, {460, 120, 130, 140, 160, 160, 160}, {540, 120}, {640, 140, 150, 160, 155, 155, 155}, {720, 130}, {780, 120, 125, 130, 135, 140, 145, 150, 148, 148, 148}, {900, 115}};
        for (int[] z : zonas) System.arraycopy(z, 1, v, z[0] / 10, z.length - 1);
        JSONArray fc = new JSONArray(), series = new JSONArray();
        for (int i = 0; i < v.length; i++) fc.put(inicio + i * 10_000L).put(v[i]);
        for (int[] m : marcas) series.put(new JSONObject().put("inicio", inicio + m[0] * 1000L).put("fim", inicio + m[1] * 1000L).put("reps", 10).put("categorias", new JSONArray()));
        return new JSONObject().put("inicio", inicio).put("fc", fc).put("series", series);
    }

    /** One line per set: start, end, average, peak, rest and drop. */
    static String sessao(JSONObject s) throws JSONException {
        StringBuilder b = new StringBuilder(s.getString("modo") + " " + s.getInt("n_garmin"));
        for (JSONObject x : J.lista(s.get("series"))) {
            b.append(" | ").append(x.getString("exercicio"), 0, 1).append(x.getInt("reps"));
            if (x.has("inicio_s")) for (String c : new String[] {"inicio_s", "fim_s", "fc_media", "fc_pico", "descanso_s", "descida_60s"}) b.append(' ').append(x.isNull(c) ? "-" : linhas(x.get(c)));
        }
        return b.toString();
    }

    static String com(JSONObject treino, JSONObject atividade) throws JSONException {
        return sessao(Forca.analisar(Meus.treinos(List.of(treino)).get(0), Forca.deJson(atividade), ZoneId.of("UTC")));
    }

    private static void relogio() throws Exception {
        // 10 reps are 30 s, 9 are 27, 8 are 24 and 20 are 60. The taps were at 300, 480, 660 and 840 seconds.
        String pelosToques = " | S10 270 300 130 150 153 40 | S9 453 480 130 160 156 40 | S8 636 660 150 160 120 30 | F20 780 840 135 150 - 35";
        ver("sem Auto Set", com(exemplo(), atividade(T0)), "app 0" + pelosToques);
        ver("só início e fim", com(exemplo(), atividade(T0, new int[] {0, 900})), "app 1" + pelosToques);
        ver("o relógio contou três", com(exemplo(), atividade(T0, new int[] {265, 298}, new int[] {450, 478}, new int[] {778, 838})), "app 3" + pelosToques);
        // With the same sets, the watch counts. The last one goes from 775 to 835: 120, 125, 130, 135, 140 and 145 give 132.5, which rounds to even.
        int[][] quatro = {{265, 295}, {455, 475}, {635, 655}, {775, 835}};
        String peloRelogio = "igual 4 | S10 265 295 130 150 160 50 | S9 455 475 125 160 160 60 | S8 635 655 145 160 120 60 | F20 775 835 132 150 - 50";
        ver("com Auto Set", com(exemplo(), atividade(T0, quatro)), peloRelogio);
        // Without the taps, everything as with Lyfta.
        JSONObject semToques = exemplo();
        for (JSONObject s : J.lista(semToques.get("series"))) s.put("quando", JSONObject.NULL);
        ver("sem toques e com Auto Set", com(semToques, atividade(T0, quatro)), peloRelogio);
        ver("sem toques nem Auto Set", com(semToques, atividade(T0)), "treino 0 | S10 | S9 | S8 | F20");
        ver("toques fora da atividade", com(exemplo(), atividade(T0 - 5_400_000)), "treino 0 | S10 | S9 | S8 | F20");
        ver("o relógio só gravou o princípio", com(exemplo(), atividade(T0 - 540_000)), "treino 0 | S10 | S9 | S8 | F20"); // ends at 360 s: one in four fits

        // Three reps count as 15 s and forty as 75. The third ends 20 s after the second: it starts where that one ended. The fourth was tapped right after: there is no telling.
        JSONObject x = treino("x", T0, T0 + 900_000, serie("A", 10, 3, JSONObject.NULL, 100), serie("B", 10, 40, JSONObject.NULL, 300), serie("C", 10, 12, JSONObject.NULL, 320), serie("D", 10, 12, JSONObject.NULL, 325));
        ver("duração das séries", com(x, atividade(T0)), "app 0 | A3 85 100 100 100 125 0 | B40 225 300 115 130 0 - | C12 300 320 143 150 - 50 | D12");
        // The last one ticked 40 s after stopping the watch, at 900: it counts up to where the watch recorded.
        x = treino("x", T0, T0 + 940_000, serie("A", 10, 5, JSONObject.NULL, 300), serie("B", 10, 5, JSONObject.NULL, 940));
        ver("relógio parado antes do toque", com(x, atividade(T0)), "app 0 | A5 285 300 130 150 585 40 | B5 885 900 108 115 - -");
        // Two alternating exercises, written one after the other: the watch counts them in the order they were done.
        x = treino("x", T0, T0 + 900_000, serie("A", 10, 10, JSONObject.NULL, 300), serie("A", 10, 9, JSONObject.NULL, 665), serie("B", 10, 8, JSONObject.NULL, 485), serie("B", 10, 7, JSONObject.NULL, 845));
        String[] partes = com(x, atividade(T0, quatro)).split(" \\| ");
        ver("exercícios alternados", inicioFim(partes), "A10 265-295, A9 635-655, B8 455-475, B7 775-835, ");
        // The same without Auto Set and with a set added later, whose time is not known: the other three are still right.
        x = treino("x", T0, T0 + 900_000, serie("A", 10, 10, JSONObject.NULL, 300), serie("A", 10, 9, JSONObject.NULL, 660), serie("A", 10, 9, JSONObject.NULL, JSONObject.NULL), serie("B", 10, 8, JSONObject.NULL, 480));
        ver("alternados, um sem hora", com(x, atividade(T0)), "app 0 | A10 270 300 130 150 156 40 | A9 633 660 150 160 - 30 | A9 | B8 456 480 130 160 153 40");
        // Went back and ticked the second set again, near the end: the others must not move.
        x = treino("x", T0, T0 + 900_000, serie("A", 10, 10, JSONObject.NULL, 300), serie("A", 10, 9, JSONObject.NULL, 870), serie("B", 10, 8, JSONObject.NULL, 660), serie("B", 10, 7, JSONObject.NULL, 840));
        ver("série marcada outra vez", inicioFim(com(x, atividade(T0, quatro)).split(" \\| ")), "A10 265-295, A9 455-475, B8 635-655, B7 775-835, ");
    }

    private static String inicioFim(String[] partes) {
        StringBuilder b = new StringBuilder();
        for (int i = 1; i < partes.length; i++) {
            String[] c = partes[i].split(" ");
            b.append(c[0]).append(' ').append(c[1]).append('-').append(c[2]).append(", ");
        }
        return b.toString();
    }

    /** As it is on the phone: Garmin's list of activities, the file of each one and, if there are any, the Lyfta workouts. */
    private static File telemovel(JSONObject treino, String lyfta, JSONObject... atividades) throws Exception {
        File p = pasta();
        Files.createDirectory(Path.of(p.getPath(), Dados.FORCA));
        JSONObject todas = new JSONObject();
        for (int i = 0; i < atividades.length; i++) {
            String id = String.valueOf(11 + i);
            todas.put(id, new JSONObject().put("grupo", "forca").put("inicio", Instant.ofEpochMilli(atividades[i].getLong("inicio")).toString().substring(0, 16).replace('T', ' ')));
            Dados.escrever(new File(p, Dados.FORCA + "/" + id + ".json"), atividades[i].toString());
        }
        Dados.escrever(new File(p, Dados.GARMIN), new JSONObject().put("atividades", todas).toString());
        if (lyfta != null) Dados.escrever(new File(p, Dados.LYFTA), new JSONArray().put(new JSONObject().put("data", lyfta)).toString());
        if (treino != null) ver("guardar para juntar", Meus.guardar(p, treino.toString()), "");
        return p;
    }

    private static String juntos(File p) throws Exception {
        boolean mudou = Meus.juntar(p);
        StringBuilder b = new StringBuilder(mudou ? "mudou:" : "igual:");
        for (JSONObject s : J.lista(new JSONArray(Dados.ler(new File(p, Meus.SESSOES), "[]")))) b.append(' ').append(s.getString("meu")).append(' ').append(s.getString("data")).append(' ').append(s.getString("modo"));
        return b.toString();
    }

    private static void juntar() throws Exception {
        File p = telemovel(null, null, atividade(T0));
        ver("sem treinos da app", juntos(p) + " " + new File(p, Meus.SESSOES).exists(), "igual: false");
        p = telemovel(exemplo(), null, atividade(T0 - 7_200_000), atividade(T0));
        ver("sem o Lyfta", juntos(p), "mudou: a1 2026-03-10 18:00 app");
        ver("outra vez dá o mesmo", juntos(p), "igual: a1 2026-03-10 18:00 app");
        // The workout changed: the old session goes right away, so as not to show the old sets.
        Meus.guardar(p, exemplo().put("titulo", "Outro").toString());
        ver("ao trocar, a sessão sai", bytes(new File(p, Meus.SESSOES)), "[]");
        ver("e volta a fazer-se", juntos(p), "mudou: a1 2026-03-10 18:00 app");
        Meus.apagar(p, "a1");
        ver("ao apagar, também", bytes(new File(p, Meus.SESSOES)) + " " + juntos(p), "[] igual:");

        // The same workout in both apps: each one has its own heart rate.
        ver("com o Lyfta à mesma hora", juntos(telemovel(exemplo(), "2026-03-10 18:02", atividade(T0))), "mudou: a1 2026-03-10 18:00 app");
        // Logged 30 minutes after finishing: the closest activity counts, if Lyfta does not use it.
        JSONObject depois = treino("d", T0 + 2_700_000, T0 + 2_760_000, serie("Supino", 60, 10, 2, 2710), serie("Supino", 60, 10, 2, 2715));
        ver("registado depois", juntos(telemovel(depois, null, atividade(T0))), "mudou: d 2026-03-10 18:45 treino");
        ver("essa é do Lyfta", juntos(telemovel(depois, "2026-03-10 18:02", atividade(T0))), "igual:");
        ver("outro treino a seguir, sem relógio", juntos(telemovel(exemplo(), null, atividade(T0 - 5_400_000))), "igual:");
        ver("marcado antes de treinar", juntos(telemovel(depois, null, atividade(T0 + 3_600_000))), "igual:");
        ver("quatro horas depois não", juntos(telemovel(treino("d", T0 + 14_400_000, T0 + 14_460_000, serie("Supino", 60, 10, 2, 14_410), serie("Supino", 60, 10, 2, 14_415)), null, atividade(T0))), "igual:");
        // Two activities: it takes the one that happened at the same time, not the one that started closer.
        ver("a que coincide mais", com2(telemovel(exemplo(), null, atividade(T0 - 860_000), atividade(T0 + 200_000))), "200");
        ver("dias à volta", new java.util.TreeSet<>(Meus.dias(Meus.treinos(List.of(exemplo())))), "[2026-03-09, 2026-03-10, 2026-03-11]");
        String[][] listas = {{"[]", "[]", "[]"}, {"[{\"a\":1}]", "[]", "[{\"a\":1}]"}, {"[]", "[{\"b\":2}]", "[{\"b\":2}]"}, {"[{\"a\":1}]", "[{\"b\":2}]", "[{\"a\":1},{\"b\":2}]"}, {"[{\"a\":1}]", "", "[{\"a\":1}]"}, {"[{\"a\":1}]", "[{\"b\"", "[{\"a\":1}]"}};
        for (String[] l : listas) ver("listas seguidas", Dados.seguidas(l[0], l[1]), l[2]);
    }

    /** How many seconds after the start of the workout the chosen activity began, going by the first set. */
    private static String com2(File p) throws Exception {
        Meus.juntar(p);
        JSONObject s = new JSONArray(Dados.ler(new File(p, Meus.SESSOES), "[]")).getJSONObject(0).getJSONArray("series").getJSONObject(1);
        return linhas(480 - s.getInt("fim_s"));
    }

    // ---------- Report ----------

    private static void relatorio() throws IOException {
        File p = pasta();
        Dados.escrever(new File(p, Meus.TREINOS), "[{\"exercicio\":\"Supino\",\"peso\":60");
        Registo.esquecer();
        Registo.daPagina("Uncaught TypeError: Cannot read properties of undefined (reading 'Supino')", 12);
        Registo.daPagina("Uncaught SyntaxError: Unexpected token 'S', \"Supino 60\" is not valid JSON", 13);
        Registo.daPagina("Uncaught Error: `Supino\n60", 14);
        Meus.ler(p);
        ver("o relatório não leva exercícios nem pesos", Registo.texto().contains("Supino") || Registo.texto().contains("60"), false);
        ver("mas diz onde foi", Registo.texto().replaceAll("(?m)^\\S+ ", ""), "! página, linha 12: Uncaught TypeError: Cannot read properties of undefined (reading '…')\n! página, linha 13: Uncaught SyntaxError: Unexpected token '…', \"…\" is not valid JSON\n! página, linha 14: Uncaught Error: `…`\n! treinos da app ilegíveis\n");
        Registo.esquecer();
    }

    public static void main(String[] args) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        guardar();
        aMeio();
        copia();
        rir();
        relogio();
        juntar();
        relatorio();
        apagarPastas();
        System.out.println(certos + " certos, " + falhas + " falhas");
    }
}
