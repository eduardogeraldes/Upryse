package app.treinos;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** What comes from the other brands, turned into the app's days, activities and curves. The data is invented and the right values were worked out by hand. Runs on a computer. */
public class ProvaPulseira {
    static int certos, falhas;
    private static final ZoneId UTC = ZoneId.of("UTC"), LISBOA = ZoneId.of("Europe/Lisbon"), TOQUIO = ZoneId.of("Asia/Tokyo");
    private static final String D = "2026-03-11"; // the day most of the nights below end on
    private static final int DESPERTO = 1, A_DORMIR = 2, FORA = 3, LEVE = 4, PROFUNDO = 5, REM = 6, NA_CAMA = 7;

    static void ver(String nome, Object lido, Object certo) {
        if (String.valueOf(lido).equals(String.valueOf(certo))) certos++;
        else {
            falhas++;
            System.out.println("FALHA " + nome + ": " + lido + "\n    em vez de " + certo);
        }
    }

    /** For the values that only have to be inside some limits. */
    static void entre(String nome, double lido, double minimo, double maximo) {
        ver(nome + " (" + lido + ")", lido >= minimo && lido <= maximo, true);
    }

    static String linhas(Object v) throws JSONException {
        return ProvaContas.escrito(v, 9);
    }

    /** "2026-03-10T23:00", in universal time. */
    static long t(String quando) {
        return Instant.parse(quando + (quando.length() == 16 ? ":00Z" : "Z")).toEpochMilli();
    }

    static LocalDate d(String dia) {
        return LocalDate.parse(dia);
    }

    /** Each stage is {start, end, type}, in minutes after the session starts. */
    static Pulseira.Sono sono(String app, String de, String ate, double fuso, int[]... fases) {
        Pulseira.Sono s = new Pulseira.Sono(app, t(de), t(ate), (int) (fuso * 3600));
        for (int[] f : fases) s.fases.add(new long[] {s.de + f[0] * 60_000L, s.de + f[1] * 60_000L, f[2]});
        return s;
    }

    static int[] f(int de, int ate, int tipo) {
        return new int[] {de, ate, tipo};
    }

    static TreeMap<LocalDate, Pulseira.Noite> noites(Pulseira.Sono... s) {
        return Pulseira.noites(new ArrayList<>(List.of(s)));
    }

    static JSONObject dormir(Pulseira.Sono... s) {
        JSONObject dias = new JSONObject();
        Pulseira.dormir(dias, noites(s));
        return dias;
    }

    /** One field of one day, or null. */
    static Double campo(JSONObject dias, String dia, String campo) {
        return J.num(dias.optJSONObject(dia), 4, campo);
    }

    static double ou0(JSONObject o, String campo) {
        return J.ou0(J.num(o, 4, campo));
    }

    static String fases(String dia, Pulseira.Sono... s) throws JSONException {
        return linhas(Pulseira.fases(noites(s).get(d(dia))));
    }

    // ---------- Nights ----------

    /** Eight hours in bed, 12 minutes of them awake: 258 light, 90 deep and 120 REM. */
    static Pulseira.Sono completa(String app) {
        return sono(app, "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 60, LEVE), f(60, 150, PROFUNDO), f(150, 240, LEVE), f(240, 300, REM), f(300, 312, DESPERTO), f(312, 420, LEVE), f(420, 480, REM));
    }

    private static void noites() throws JSONException {
        String certa = "{\"2026-03-11\":{\"acordado\":0.2,\"deitou\":-60,\"levantou\":420,\"leve\":4.3,\"profundo\":1.5,\"rem\":2,\"sono\":7.8,\"sono_acordou\":1}}";
        ver("uma sessão", linhas(dormir(completa("a"))), certa);
        ver("as fases dela", fases(D, completa("a")), "[[-60,0,1],[0,90,0],[90,180,1],[180,240,2],[240,252,3],[252,360,1],[360,420,2]]");
        ver("começa depois da meia-noite", linhas(dormir(sono("a", "2026-03-11T00:30", "2026-03-11T08:00", 0))), "{\"2026-03-11\":{\"deitou\":30,\"levantou\":480,\"sono\":7.5}}");
        ver("trabalha de noite", linhas(dormir(sono("a", "2026-03-11T08:15", "2026-03-11T15:45", 0))), "{\"2026-03-11\":{\"deitou\":495,\"levantou\":945,\"sono\":7.5}}");
        ver("duas noites seguidas", linhas(dormir(sono("a", "2026-03-11T23:00", "2026-03-12T06:00", 0), sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0))),
                "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":420,\"sono\":8},\"2026-03-12\":{\"deitou\":-60,\"levantou\":360,\"sono\":7}}");

        // Up from 02:00 to 02:30: that time is neither sleep nor a new night.
        Pulseira.Sono[] duas = {sono("a", "2026-03-10T23:00", "2026-03-11T02:00", 0, f(0, 180, LEVE)), sono("a", "2026-03-11T02:30", "2026-03-11T07:00", 0, f(0, 60, PROFUNDO), f(60, 270, LEVE))};
        ver("duas sessões com pouco no meio", linhas(dormir(duas)), "{\"2026-03-11\":{\"acordado\":0.5,\"deitou\":-60,\"levantou\":420,\"leve\":6.5,\"profundo\":1,\"sono\":7.5,\"sono_acordou\":1}}");
        ver("as fases das duas", fases(D, duas), "[[-60,120,1],[120,150,3],[150,210,0],[210,420,1]]");
        ver("89 minutos a pé: a mesma noite", campo(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T03:00", 0), sono("a", "2026-03-11T04:29", "2026-03-11T07:29", 0)), D, "sono"), 7.0);
        ver("91: fica a parte maior", campo(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T03:00", 0), sono("a", "2026-03-11T04:31", "2026-03-11T07:31", 0)), D, "sono"), 4.0);

        // The same night from two apps: never added up.
        Pulseira.Sono sem = sono("b", "2026-03-10T23:00", "2026-03-11T07:15", 0);
        ver("duas apps, ganha a que tem fases", linhas(dormir(completa("a"), sem)), certa);
        ver("e pela outra ordem", linhas(dormir(sem, completa("c"))), certa);
        Pulseira.Sono curta = sono("a", "2026-03-11T04:00", "2026-03-11T07:00", 0, f(0, 90, LEVE), f(90, 180, REM));
        ver("só com três horas de fases, ganha a outra", linhas(dormir(curta, sem)), "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":435,\"sono\":8.25}}");
        ver("e as fases vão com ela", fases(D, curta, sem), "[]");
        ver("as duas sem fases: a que dormiu mais", campo(dormir(sono("a", "2026-03-10T23:30", "2026-03-11T06:30", 0), sem), D, "sono"), 8.25);

        // The same session written twice by the same app.
        ver("escrita duas vezes", linhas(dormir(completa("a"), completa("a"))), certa);
        ver("escrita duas vezes, acertada depois", campo(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0), sono("a", "2026-03-10T23:05", "2026-03-11T07:10", 0)), D, "sono"), 8.08);
        ver("inteira e aos bocados", campo(dormir(sono("a", "2026-03-11T03:00", "2026-03-11T07:00", 0), sono("a", "2026-03-10T23:00", "2026-03-11T01:00", 0), sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0)), D, "sono"), 8.0);
        Pulseira.Sono nua = sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0);
        ver("escrita sem fases e outra vez com elas", linhas(dormir(nua, completa("a"))), certa);
        ver("escrita com fases e outra vez sem elas", linhas(dormir(completa("a"), nua)), certa);
        // In bed from 23:00 to 07:00 is eight hours, however the app cuts it: the hour both have in common counts once.
        ver("duas sessões com uma hora em comum", linhas(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T03:00", 0), sono("a", "2026-03-11T02:00", "2026-03-11T07:00", 0))), "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":420,\"sono\":8}}");

        // Naps.
        ver("uma sesta não é uma noite", linhas(dormir(sono("a", "2026-03-11T14:00", "2026-03-11T15:30", 0))), "{}");
        ver("a sesta não mexe na noite", linhas(dormir(completa("a"), sono("a", "2026-03-11T14:00", "2026-03-11T15:30", 0, f(0, 90, LEVE)))), certa);
        ver("nem uma sesta de três horas", linhas(dormir(sono("a", "2026-03-11T14:00", "2026-03-11T17:00", 0, f(0, 180, LEVE)), completa("a"))), certa);
        ver("duas horas na cama, quase todas acordado", linhas(dormir(sono("a", "2026-03-11T00:00", "2026-03-11T03:00", 0, f(0, 90, DESPERTO), f(90, 180, LEVE)))), "{}");

        // Without stages, or only with "asleep" and "awake".
        ver("sem fases", linhas(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 480, A_DORMIR)))), "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":420,\"sono\":8}}");
        Pulseira.Sono simples = sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 200, A_DORMIR), f(200, 220, NA_CAMA), f(220, 480, A_DORMIR));
        ver("só a dormir e acordado", linhas(dormir(simples)), "{\"2026-03-11\":{\"acordado\":0.33,\"deitou\":-60,\"levantou\":420,\"sono\":7.67}}");
        ver("e não inventa fases", fases(D, simples), "[]");
        ver("a dormir sem dizer como conta como leve", campo(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 60, 0), f(60, 120, A_DORMIR), f(120, 420, LEVE), f(420, 480, REM))), D, "leve"), 7.0);

        // What the other app had left there yesterday does not get mixed with today's.
        JSONObject dias = dormir(completa("a"));
        J.por(dias.optJSONObject(D), "hrv", 50.0);
        Pulseira.dormir(dias, noites(sono("b", "2026-03-10T23:00", "2026-03-11T07:00", 0)));
        ver("outra app no mesmo dia", linhas(dias), "{\"2026-03-11\":{\"deitou\":-60,\"hrv\":50,\"levantou\":420,\"sono\":8}}");
        Pulseira.dormir(dias, noites(completa("a")));
        ver("ler outra vez dá o mesmo", linhas(dias), certa.replace("\"levantou\"", "\"hrv\":50,\"levantou\""));

        ver("sem sessões", linhas(dormir()), "{}");
        ver("sem noite não há fases", linhas(Pulseira.fases(null)), "[]");
        ver("sessões sem duração", linhas(dormir(sono("a", "2026-03-11T07:00", "2026-03-11T07:00", 0), sono("a", "2026-03-11T07:00", "2026-03-10T23:00", 0))), "{}");
    }

    /** Overlapping stages or outside the session: the time is counted once, and only inside. */
    private static void fasesTortas() throws JSONException {
        Pulseira.Sono fora = sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(-30, 120, LEVE), f(120, 240, PROFUNDO), f(240, 510, REM));
        ver("fases que saem da sessão", linhas(dormir(fora)), "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":420,\"leve\":2,\"profundo\":2,\"rem\":4,\"sono\":8,\"sono_acordou\":0}}");
        ver("a lista delas", fases(D, fora), "[[-60,60,1],[60,180,0],[180,420,2]]");
        Pulseira.Sono longe = sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(-90, -10, PROFUNDO), f(0, 480, LEVE), f(490, 600, DESPERTO));
        ver("fases fora da sessão não contam", linhas(dormir(longe)), "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":420,\"leve\":8,\"sono\":8,\"sono_acordou\":0}}");
        ver("nem na lista", fases(D, longe), "[[-60,420,1]]");

        // Light until minute 120 and deep from 100 on: those 20 minutes were one thing or the other.
        Pulseira.Sono uma = sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 120, LEVE), f(100, 200, PROFUNDO), f(200, 480, LEVE));
        JSONObject o = dormir(uma).optJSONObject(D);
        ver("fases sobrepostas: o sono", o.optDouble("sono"), 8.0);
        entre("fases sobrepostas: juntas não passam do sono", ou0(o, "leve") + ou0(o, "profundo") + ou0(o, "rem"), 7.9, 8.02);
        ver("fases sobrepostas: a lista", fases(D, uma), "[[-60,60,1],[60,140,0],[140,420,1]]");
        // Awake from 100 to 140, told twice.
        Pulseira.Sono acordado = sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 100, LEVE), f(100, 130, DESPERTO), f(110, 140, DESPERTO), f(140, 480, LEVE));
        ver("acordado duas vezes ao mesmo tempo", campo(dormir(acordado), D, "acordado"), 0.67);
        ver("e o sono que sobra", campo(dormir(acordado), D, "sono"), 7.33);
        ver("fases por ordem trocada", fases(D, sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(240, 480, REM), f(0, 240, LEVE))), "[[-60,180,1],[180,420,2]]");
        ver("tipos que não existem", linhas(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 100, -1), f(100, 200, 8), f(200, 300, 99)))), "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":420,\"sono\":8}}");
    }

    private static void acordou() throws JSONException {
        // Awake while falling asleep and before getting up are not times one woke up; nor are two minutes.
        ver("vezes que acordou", campo(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 10, DESPERTO), f(10, 100, LEVE), f(100, 102, DESPERTO), f(102, 200, PROFUNDO), f(200, 203, DESPERTO), f(203, 300, REM), f(300, 320, FORA), f(320, 470, LEVE), f(470, 480, NA_CAMA))), D, "sono_acordou"), 2.0);
        // Five minutes awake in bed, ten in the kitchen and five more in bed: woke up once.
        Pulseira.Sono cozinha = sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 200, LEVE), f(200, 205, NA_CAMA), f(205, 215, FORA), f(215, 220, NA_CAMA), f(220, 480, LEVE));
        ver("acordou uma vez, na lista", fases(D, cozinha), "[[-60,140,1],[140,160,3],[160,420,1]]");
        ver("acordou uma vez, na conta", campo(dormir(cozinha), D, "sono_acordou"), 1.0);
        ver("acordou e o relógio começou outra sessão", campo(dormir(sono("a", "2026-03-10T23:00", "2026-03-11T02:00", 0, f(0, 170, LEVE), f(170, 180, DESPERTO)), sono("a", "2026-03-11T02:20", "2026-03-11T07:00", 0, f(0, 280, LEVE))), D, "sono_acordou"), 1.0);
        // The watch split the night in two, one right after the other or twenty seconds apart: nobody got up.
        for (String de : new String[] {"2026-03-11T02:00", "2026-03-11T02:00:20"}) {
            Pulseira.Sono[] coladas = {sono("a", "2026-03-10T23:00", "2026-03-11T02:00", 0, f(0, 180, LEVE)), sono("a", de, "2026-03-11T07:00", 0, f(0, 300, LEVE))};
            ver("duas sessões coladas", campo(dormir(coladas), D, "sono_acordou"), 0.0);
            ver("a lista delas", fases(D, coladas), "[[-60,420,1]]");
        }
        ver("fases de segundos não partem a lista", fases(D, sono("a", "2026-03-10T23:00", "2026-03-11T07:00", 0, f(0, 200, LEVE), f(200, 200, DESPERTO), f(200, 480, LEVE))), "[[-60,420,1]]");
    }

    /** The day and the minutes are those of the place where they slept. */
    private static void fusos() throws JSONException {
        String certa = "{\"2026-03-11\":{\"deitou\":-60,\"levantou\":420,\"sono\":8}}";
        ver("em Tóquio", linhas(dormir(sono("a", "2026-03-10T14:00", "2026-03-10T22:00", 9))), certa);
        ver("em São Paulo", linhas(dormir(sono("a", "2026-03-11T02:00", "2026-03-11T10:00", -3))), certa);
        ver("na Índia", linhas(dormir(sono("a", "2026-03-10T17:30", "2026-03-11T01:30", 5.5))), certa);
        ver("em Kiribati", linhas(dormir(sono("a", "2026-03-10T09:00", "2026-03-10T17:00", 14))), certa);
        ver("as fases em Tóquio", fases(D, sono("a", "2026-03-10T14:00", "2026-03-10T22:00", 9, f(0, 60, LEVE), f(60, 480, REM))), "[[-60,0,1],[0,420,2]]");

        // On 25 October 2026 the clocks in Lisbon go back from 02:00 to 01:00: from 23:00 to 07:00 there are nine hours.
        // A session carries a single time zone, the one on waking up: the length and the time of getting up are right, and the bar starts one hour before what the clock showed.
        Pulseira.Sono outono = sono("a", "2026-10-24T22:00", "2026-10-25T07:00", 0, f(0, 240, LEVE), f(240, 540, REM));
        JSONObject o = dormir(outono).optJSONObject("2026-10-25");
        ver("a noite de 25 horas", o.optDouble("sono") + " " + o.optDouble("levantou") + " " + (o.optDouble("levantou") - o.optDouble("deitou")), "9.0 420.0 540.0");
        ver("as fases dela", fases("2026-10-25", outono), "[[-120,120,1],[120,420,2]]");
        // On 29 March 2026 they go forward from 01:00 to 02:00: the same night has seven.
        Pulseira.Sono primavera = sono("a", "2026-03-28T23:00", "2026-03-29T06:00", 1, f(0, 240, LEVE), f(240, 420, REM));
        o = dormir(primavera).optJSONObject("2026-03-29");
        ver("a noite de 23 horas", o.optDouble("sono") + " " + o.optDouble("levantou") + " " + (o.optDouble("levantou") - o.optDouble("deitou")), "7.0 420.0 420.0");
        ver("as fases da outra", fases("2026-03-29", primavera), "[[0,240,1],[240,420,2]]");
    }

    // ---------- Averages while asleep ----------

    static List<double[]> leituras(Object... pares) {
        List<double[]> l = new ArrayList<>();
        for (int i = 0; i < pares.length; i += 2) l.add(new double[] {t((String) pares[i]), ((Number) pares[i + 1]).doubleValue()});
        return l;
    }

    static String media(boolean manha, ZoneId zona, TreeMap<LocalDate, Pulseira.Noite> noites, List<double[]> l) throws JSONException {
        JSONObject dias = new JSONObject();
        Pulseira.aDormir(dias, "hrv", l, 1, 300, 0, manha, noites, zona);
        return linhas(dias);
    }

    private static void medias() throws JSONException {
        TreeMap<LocalDate, Pulseira.Noite> n = noites(completa("a"), sono("a", "2026-03-11T23:30", "2026-03-12T06:30", 0)), nenhuma = new TreeMap<>();
        ver("a média da noite", media(true, UTC, n, leituras("2026-03-10T20:00", 100, "2026-03-10T23:30", 40, "2026-03-11T03:00", 50, "2026-03-11T06:30", 60, "2026-03-11T12:30", 90)), "{\"2026-03-11\":{\"hrv\":50}}");
        ver("cada noite com as suas", media(true, UTC, n, leituras("2026-03-12T01:00", 70, "2026-03-10T23:59", 40, "2026-03-11T23:45", 60, "2026-03-11T00:01", 44)), "{\"2026-03-11\":{\"hrv\":42},\"2026-03-12\":{\"hrv\":65}}");
        ver("um só valor ao acordar", media(true, UTC, n, leituras("2026-03-11T07:50", 55)), "{\"2026-03-11\":{\"hrv\":55}}");
        ver("se só contam as da noite, não", media(false, UTC, n, leituras("2026-03-11T07:50", 55)), "{}");
        ver("o da manhã não estraga a média da noite", media(true, UTC, n, leituras("2026-03-11T09:00", 200, "2026-03-11T02:00", 40, "2026-03-11T04:00", 50)), "{\"2026-03-11\":{\"hrv\":45}}");
        ver("de manhã, sem noite nenhuma", media(true, UTC, nenhuma, leituras("2026-03-11T08:00", 47)), "{\"2026-03-11\":{\"hrv\":47}}");
        ver("à tarde, sem noite nenhuma", media(true, UTC, nenhuma, leituras("2026-03-11T13:00", 47)), "{}");
        ver("valores impossíveis", media(true, UTC, n, leituras("2026-03-11T01:00", 0, "2026-03-11T02:00", -5, "2026-03-11T03:00", 1000, "2026-03-11T04:00", Double.NaN, "2026-03-11T05:00", Double.POSITIVE_INFINITY, "2026-03-11T06:00", 48)), "{\"2026-03-11\":{\"hrv\":48}}");
        ver("só valores impossíveis", media(true, UTC, n, leituras("2026-03-11T01:00", 0, "2026-03-11T08:00", 1000)), "{}");
        ver("sem leituras", media(true, UTC, n, leituras()), "{}");
        ver("quem dorme de dia", media(false, UTC, noites(sono("a", "2026-03-11T09:00", "2026-03-11T16:00", 0)), leituras("2026-03-11T02:00", 90, "2026-03-11T10:00", 40, "2026-03-11T15:00", 44)), "{\"2026-03-11\":{\"hrv\":42}}");

        JSONObject dias = new JSONObject();
        Pulseira.aDormir(dias, "sono_resp", leituras("2026-03-11T01:00", 14.2, "2026-03-11T02:00", 14.5, "2026-03-11T03:00", 14.6, "2026-03-11T04:00", 2), 4, 60, 1, false, n, UTC); // 43.3 / 3
        Pulseira.aDormir(dias, "sono_spo2", leituras("2026-03-11T01:00", 97, "2026-03-11T02:00", 94, "2026-03-11T03:00", 0.96, "2026-03-11T04:00", 98), 50, 100, 0, false, n, UTC); // 289 / 3
        ver("respiração e oxigénio", linhas(dias), "{\"2026-03-11\":{\"sono_resp\":14.4,\"sono_spo2\":96}}");
        Pulseira.aDormir(dias, "sono_resp", leituras(), 4, 60, 1, false, n, UTC);
        ver("se não vier nada, fica o que estava", campo(dias, D, "sono_resp"), 14.4);

        TreeMap<LocalDate, Pulseira.Noite> toquio = noites(sono("a", "2026-03-10T14:00", "2026-03-10T22:00", 9));
        ver("em Tóquio", media(true, TOQUIO, toquio, leituras("2026-03-10T14:30", 40, "2026-03-10T21:30", 50, "2026-03-10T23:30", 90)), "{\"2026-03-11\":{\"hrv\":45}}");
        ver("de manhã em Tóquio é na véspera cá", media(true, TOQUIO, nenhuma, leituras("2026-03-10T23:30", 52)), "{\"2026-03-11\":{\"hrv\":52}}");
        // Both 01:30 of that night count, and so does what comes before the clock changes.
        ver("a noite de 25 horas", media(true, LISBOA, noites(sono("a", "2026-10-24T22:00", "2026-10-25T07:00", 0)), leituras("2026-10-24T22:10", 40, "2026-10-25T00:30", 50, "2026-10-25T01:30", 60, "2026-10-25T06:50", 70)), "{\"2026-10-25\":{\"hrv\":55}}");
        ver("a noite de 23 horas", media(true, LISBOA, noites(sono("a", "2026-03-28T23:00", "2026-03-29T06:00", 1)), leituras("2026-03-28T23:10", 40, "2026-03-29T00:59", 50, "2026-03-29T01:01", 60, "2026-03-29T05:50", 70)), "{\"2026-03-29\":{\"hrv\":55}}");
    }

    // ---------- Heart ----------

    /** Half an hour of the day (0 to 47), in universal time, with the lowest 5 below the average and the highest 20 above. */
    static Pulseira.Meia meia(String dia, int i, double media, long quantas) {
        return new Pulseira.Meia(t(dia + "T00:00") + i * 1_800_000L, media, media - 5, media + 20, quantas);
    }

    static JSONObject coracao(List<Pulseira.Meia> l, TreeMap<LocalDate, Pulseira.Noite> noites, ZoneId zona) {
        JSONObject dias = new JSONObject();
        Pulseira.coracao(dias, l, noites, zona);
        return dias;
    }

    private static void coracao() throws JSONException {
        TreeMap<LocalDate, Pulseira.Noite> nenhuma = new TreeMap<>();
        List<Pulseira.Meia> dia = new ArrayList<>();
        for (int i = 0; i < 48; i++) dia.add(meia(D, i, i == 6 ? 48 : i == 36 ? 140 : i == 0 ? 80 : 70, i == 0 ? 120 : 30));
        // From 00:00 to 07:00: (120 x 80 + 12 x 30 x 70 + 30 x 48) / 510 = 71.06. Without counting the readings it would be 69.
        ver("a meia hora mais calma", linhas(coracao(dia, noites(sono("a", "2026-03-11T00:00", "2026-03-11T07:00", 0)), UTC)), "{\"2026-03-11\":{\"fc_max\":160,\"fc_min\":43,\"fcr_contas\":48,\"sono_fc\":71}}");
        List<Pulseira.Meia> trocada = new ArrayList<>(dia);
        Collections.shuffle(trocada, new Random(1));
        ver("por qualquer ordem", linhas(coracao(trocada, nenhuma, UTC)), "{\"2026-03-11\":{\"fc_max\":160,\"fc_min\":43,\"fcr_contas\":48}}");

        // One reading every half hour: the calmest three in a row, and not the 40 that shows up alone in the afternoon.
        List<Pulseira.Meia> poucas = new ArrayList<>();
        for (int i = 0; i < 48; i++) poucas.add(meia(D, i, i == 4 ? 50 : i == 5 ? 52 : i == 6 ? 54 : i == 30 ? 40 : 80, 1));
        ver("uma leitura de meia em meia hora", campo(coracao(poucas, nenhuma, UTC), D, "fcr_contas"), 52.0);
        List<Pulseira.Meia> raras = new ArrayList<>();
        for (int i = 0; i < 48; i += 4) raras.add(meia(D, i, 60, 1));
        ver("uma leitura de duas em duas horas não chega", linhas(coracao(raras, nenhuma, UTC)), "{\"2026-03-11\":{\"fc_max\":80,\"fc_min\":55}}");

        // The band was put on only to train.
        ver("só um treino", linhas(coracao(List.of(meia(D, 36, 120, 300), meia(D, 37, 150, 300), meia(D, 38, 110, 300)), nenhuma, UTC)), "{\"2026-03-11\":{\"fc_max\":170,\"fc_min\":105}}");
        ver("cinco horas de pulseira não chegam", campo(coracao(dia.subList(10, 20), nenhuma, UTC), D, "fcr_contas"), null);
        ver("meias horas vazias", linhas(coracao(List.of(meia(D, 3, 0, 0)), nenhuma, UTC)), "{}");
        ver("sem leituras", linhas(coracao(List.of(), noites(completa("a")), UTC)), "{}");

        // The hour before midnight belongs to the night, but is kept in the day before: (2 x 82 + 14 x 60) / 16 = 62.75.
        List<Pulseira.Meia> duas = new ArrayList<>();
        for (int i = 0; i < 48; i++) duas.add(meia("2026-03-10", i, i >= 46 ? 82 : 100, 30));
        for (int i = 0; i < 48; i++) duas.add(meia(D, i, i < 14 ? 60 : 100, 30));
        ver("a noite apanha dois dias", campo(coracao(duas, noites(completa("a")), UTC), D, "sono_fc"), 63.0);
        // In Tokyo, 15:00 universal time is midnight: these 48 half hours are all of the 11th.
        List<Pulseira.Meia> la = new ArrayList<>();
        for (int i = 0; i < 48; i++) la.add(new Pulseira.Meia(t("2026-03-10T15:00") + i * 1_800_000L, i == 2 ? 50 : 65, 45, 130, 30));
        ver("em Tóquio", linhas(coracao(la, noites(sono("a", "2026-03-10T14:00", "2026-03-10T22:00", 9)), TOQUIO)), "{\"2026-03-11\":{\"fc_max\":130,\"fc_min\":45,\"fcr_contas\":50,\"sono_fc\":64}}"); // (13 x 65 + 50) / 14
        // The day with 25 hours has 50 half hours, and the one with 23 has 46.
        for (String[] x : new String[][] {{"2026-10-25", "2026-10-24T23:00", "50"}, {"2026-03-29", "2026-03-29T00:00", "46"}}) {
            List<Pulseira.Meia> l = new ArrayList<>();
            for (int i = 0; i < Integer.parseInt(x[2]); i++) l.add(new Pulseira.Meia(t(x[1]) + i * 1_800_000L, 60, 55, 80, 30));
            ver("o dia em que muda a hora", linhas(coracao(l, nenhuma, LISBOA)), "{\"" + x[0] + "\":{\"fc_max\":80,\"fc_min\":55,\"fcr_contas\":60}}");
        }
    }

    /** Ten days of ours, with 60, and some of theirs, with 50. */
    private static String repouso(int deles) {
        JSONObject dias = new JSONObject();
        for (int i = 1; i <= 10; i++) J.por(dias, "2026-03-" + (i < 10 ? "0" : "") + i, J.obj("fcr_contas", 60.0, "fcr_marca", i <= deles ? 50.0 : null, "fc_repouso", 99.0));
        Pulseira.repouso(dias);
        int daMarca = 0, nossos = 0, antigos = 0;
        for (Iterator<?> i = dias.keys(); i.hasNext(); ) {
            Double v = campo(dias, (String) i.next(), "fc_repouso");
            if (v == null) continue;
            if (v == 50) daMarca++;
            else if (v == 60) nossos++;
            else antigos++;
        }
        return daMarca + " deles, " + nossos + " nossos, " + antigos + " antigos";
    }

    private static void repouso() throws JSONException {
        ver("a marca não escreve", repouso(0), "0 deles, 10 nossos, 0 antigos");
        ver("a marca escreve poucos dias", repouso(4), "0 deles, 10 nossos, 0 antigos");
        ver("a marca escreve quase sempre", repouso(6), "6 deles, 0 nossos, 0 antigos");
        ver("a marca escreve sempre", repouso(10), "10 deles, 0 nossos, 0 antigos");
        JSONObject so = J.obj("2026-03-10", J.obj("fcr_marca", 55.0), D, J.obj("passos", 1000.0));
        Pulseira.repouso(so);
        ver("só a marca", linhas(so), "{\"2026-03-10\":{\"fc_repouso\":55,\"fcr_marca\":55},\"2026-03-11\":{\"passos\":1000}}");
        JSONObject nada = new JSONObject();
        Pulseira.repouso(nada);
        ver("sem dias", linhas(nada), "{}");
    }

    // ---------- What Android makes up or cuts ----------

    private static void inventadas() throws JSONException {
        JSONObject dias = J.obj("2026-03-01", J.obj("calorias", 1700.0, "peso", 74.0), "2026-03-02", J.obj("calorias", 1700.0), "2026-03-03", J.obj("calorias", 2400.0, "passos", 8000.0),
                "2026-03-04", J.obj("calorias", 2300.0, "peso", 74.0, "sono", 7.5), "2026-03-05", J.obj("peso", 73.0), "2026-03-06", J.obj("calorias", 2100.0, "fc_min", 50.0));
        Pulseira.semInventadas(dias);
        ver("só contam as calorias dos dias com pulseira", linhas(dias), "{\"2026-03-01\":{\"peso\":74},\"2026-03-02\":{},\"2026-03-03\":{\"calorias\":2400,\"passos\":8000},"
                + "\"2026-03-04\":{\"calorias\":2300,\"peso\":74,\"sono\":7.5},\"2026-03-05\":{\"peso\":73},\"2026-03-06\":{\"calorias\":2100,\"fc_min\":50}}");
        ver("um dia só com o peso e as calorias", Pulseira.semPulseira(J.obj("peso", 74.0, "calorias", 1700.0)), true);
        ver("um dia com passos", Pulseira.semPulseira(J.obj("peso", 74.0, "calorias", 1700.0, "passos", 10.0)), false);
    }

    /** The days left after reading from "pedido" to 2026-03-31, when the ones in "lidos" have data. */
    private static String restam(String pedido, String... lidos) throws JSONException {
        JSONObject dias = new JSONObject();
        for (String d : lidos) J.por(dias, d, J.obj("passos", 900.0));
        Pulseira.semMeioDia(dias, LocalDate.parse(pedido), LocalDate.parse("2026-03-31"));
        return new java.util.TreeSet<>(chaves(dias)).toString();
    }

    private static List<String> chaves(JSONObject o) {
        List<String> l = new ArrayList<>();
        o.keys().forEachRemaining(l::add);
        return l;
    }

    private static void meioDia() throws JSONException {
        ver("o dia em que o Android começa sai", restam("2026-02-14", "2026-03-01", "2026-03-02", "2026-03-31"), "[2026-03-02, 2026-03-31]");
        ver("também se a leitura for uns dias depois", restam("2026-02-14", "2026-02-24", "2026-02-25", "2026-03-31"), "[2026-02-25, 2026-03-31]");
        ver("quem tem a pulseira há menos tempo não perde nada", restam("2026-02-14", "2026-03-02", "2026-03-03"), "[2026-03-02, 2026-03-03]");
        ver("se o Android deu tudo o que se pediu, fica tudo", restam("2026-02-14", "2026-02-14", "2026-02-15"), "[2026-02-14, 2026-02-15]");
        ver("os dias de antes do que se pediu não contam", restam("2026-02-14", "2025-12-01", "2026-03-01", "2026-03-02"), "[2025-12-01, 2026-03-02]");
        ver("sem dias não faz nada", restam("2026-02-14"), "[]");
    }

    // ---------- Curves ----------

    static List<double[]> cada(String de, int segundos, int quantas, double... valores) {
        List<double[]> l = new ArrayList<>();
        for (int i = 0; i < quantas; i++) l.add(new double[] {t(de) + i * segundos * 1000L, valores[i % valores.length]});
        return l;
    }

    /** How many points, the first, the last, and whether they are in order inside the day. */
    static String resumo(JSONArray curva) throws JSONException {
        double antes = -1;
        boolean ordem = true;
        for (int i = 0; i < curva.length(); i++) {
            double m = curva.getJSONArray(i).getDouble(0);
            ordem &= m > antes && m < 1440;
            antes = m;
        }
        return curva.length() + " " + linhas(curva.get(0)) + " " + linhas(curva.get(curva.length() - 1)) + " " + ordem;
    }

    private static void curvas() throws JSONException {
        double[] minuto = new double[120]; // one minute at 60 and one at 70
        for (int i = 0; i < 120; i++) minuto[i] = i < 60 ? 60 : 70;
        List<double[]> segundos = cada("2026-03-11T00:00", 1, 86_400, minuto), dez = cada("2026-03-11T00:00", 600, 144, 55, 65);
        ver("uma leitura por segundo", resumo(Pulseira.curva(segundos, d(D), 2, 20, 250, UTC)), "720 [0,65] [1438,65] true");
        ver("uma de dez em dez minutos", resumo(Pulseira.curva(dez, d(D), 2, 20, 250, UTC)), "144 [0,55] [1430,65] true");
        // A workout with one reading per second for an hour has more readings, but the other app has the whole day.
        Map<String, List<double[]>> apps = new TreeMap<>();
        apps.put("a", cada("2026-03-11T18:00", 1, 3600, 140));
        apps.put("b", dez);
        ver("duas apps ao mesmo tempo", Pulseira.principal(apps) == dez, true);
        Map<String, List<double[]>> aoContrario = new TreeMap<>(Map.of("a", dez, "b", apps.get("a")));
        ver("por qualquer ordem", Pulseira.principal(aoContrario) == dez, true);
        ver("e a linha é só de uma", resumo(Pulseira.curva(Pulseira.principal(apps), d(D), 2, 20, 250, UTC)), "144 [0,55] [1430,65] true");
        ver("nenhuma app", Pulseira.principal(new TreeMap<>()).size(), 0);
        ver("sem leituras", linhas(Pulseira.curva(List.of(), d(D), 2, 20, 250, UTC)), "[]");
        ver("valores impossíveis", linhas(Pulseira.curva(leituras("2026-03-11T10:00", 0, "2026-03-11T10:01", 300, "2026-03-11T10:02", 80, "2026-03-11T10:03", Double.NaN, "2026-03-11T10:04", 1), d(D), 2, 20, 250, UTC)), "[[602,80]]");
        ver("por ordem trocada", linhas(Pulseira.curva(leituras("2026-03-11T10:03", 80, "2026-03-11T09:00", 60, "2026-03-11T10:02:30", 90), d(D), 2, 20, 250, UTC)), "[[540,60],[602,85]]");
        ver("a HRV da noite começa na véspera", linhas(Pulseira.curva(leituras("2026-03-10T23:00", 40, "2026-03-10T23:59", 42, "2026-03-11T00:00", 44, "2026-03-11T06:58", 46), d(D), 5, 1, 300, UTC)), "[[-60,40],[-5,42],[0,44],[415,46]]");
        ver("meia-noite no verão", linhas(Pulseira.curva(leituras("2026-07-10T23:00", 60, "2026-07-11T22:59", 70), d("2026-07-11"), 2, 20, 250, LISBOA)), "[[0,60],[1438,70]]");
        // 01:30 happens twice on that night: it is a single point, with the average of both.
        ver("25 horas: a hora que se repete", linhas(Pulseira.curva(leituras("2026-10-25T00:30", 60, "2026-10-25T01:30", 80), d("2026-10-25"), 2, 20, 250, LISBOA)), "[[90,70]]");
        ver("25 horas: o dia todo", resumo(Pulseira.curva(cada("2026-10-24T23:00", 60, 25 * 60, 60), d("2026-10-25"), 2, 20, 250, LISBOA)), "720 [0,60] [1438,60] true");
        JSONArray curto = Pulseira.curva(cada("2026-03-29T00:00", 60, 23 * 60, 60), d("2026-03-29"), 2, 20, 250, LISBOA);
        ver("23 horas: o dia todo", resumo(curto), "690 [0,60] [1438,60] true");
        ver("23 horas: a hora que não existe", linhas(curto.get(29)) + linhas(curto.get(30)), "[58,60][120,60]");
    }

    // ---------- Activities ----------

    static Pulseira.Treino treino(String app, String de, String ate, int tipo) {
        return new Pulseira.Treino(app, null, t(de), t(ate), 0, tipo);
    }

    static String quais(Pulseira.Treino... l) {
        StringBuilder b = new StringBuilder();
        for (Pulseira.Treino x : Pulseira.semRepetidos(List.of(l))) b.append(b.length() > 0 ? " " : "").append(x.app).append((x.de - t("2026-03-10T00:00")) / 60_000);
        return b.toString();
    }

    private static void repetidos() {
        Pulseira.Treino pulseira = treino("p", "2026-03-10T18:00", "2026-03-10T19:00", 33), strava = treino("s", "2026-03-10T18:01", "2026-03-10T18:58", 33);
        ver("na pulseira e no Strava", quais(pulseira, strava), "p1080");
        ver("e pela outra ordem", quais(strava, pulseira), "p1080");
        ver("a mais comprida é a do Strava", quais(strava, treino("p", "2026-03-10T18:10", "2026-03-10T18:50", 33)), "s1081");
        ver("escrito três vezes", quais(pulseira, treino("p", "2026-03-10T18:00", "2026-03-10T19:00", 33), treino("p", "2026-03-10T18:00", "2026-03-10T19:00", 33)), "p1080");
        ver("um a seguir ao outro", quais(treino("p", "2026-03-10T19:00", "2026-03-10T19:30", 45), pulseira), "p1080 p1140");
        ver("com cinco minutos em comum", quais(pulseira, treino("p", "2026-03-10T18:55", "2026-03-10T19:55", 45)), "p1080 p1135");
        ver("sem duração", quais(treino("p", "2026-03-10T19:00", "2026-03-10T19:00", 45), treino("p", "2026-03-10T19:00", "2026-03-10T18:00", 45)), "");
        ver("sem treinos", quais(), "");
    }

    static long[][] fc(String de, int segundos, int... bpm) {
        long[][] l = new long[bpm.length][];
        for (int i = 0; i < l.length; i++) l[i] = new long[] {t(de) + i * segundos * 1000L, bpm[i]};
        return l;
    }

    /** One hour with a reading per minute: ten at 90, 100, 120, 140 and 160, and the last eleven at 180. */
    static Pulseira.Treino hora(String de, String ate, int tipo) {
        Pulseira.Treino x = treino("p", de, ate, tipo);
        int[] bpm = new int[61];
        for (int i = 0; i < 61; i++) bpm[i] = new int[] {90, 100, 120, 140, 160, 180, 180}[i / 10];
        x.fc = fc(de, 60, bpm);
        return x;
    }

    private static void atividades() throws JSONException {
        JSONArray limites = Pulseira.limites(190);
        ver("onde começa cada zona", linhas(limites), "[95,114,133,152,171]");
        ver("com outra máxima", linhas(Pulseira.limites(200)), "[100,120,140,160,180]");

        // Each reading is worth the half minute on either side. The last one has nothing after it: 180 takes 10 minutes and a half.
        Pulseira.Treino x = hora("2026-03-10T18:00", "2026-03-10T19:00", 33);
        x.metros = 10_004.0;
        x.subida = 123.4;
        x.calorias = 650.2;
        x.pausa = 300_000;
        JSONObject a = Pulseira.atividade(x, limites);
        ver("uma corrida", linhas(a), "{\"calorias\":650,\"duracao_s\":3600,\"fc_max\":180,\"fc_media\":132,\"grupo\":\"corrida\",\"id\":1773165600,\"inicio\":\"2026-03-10 18:00\",\"km\":10,\"movimento_s\":3300,\"subida\":123,\"tipo\":\"running\",\"zonas_s\":[600,600,600,600,630]}");
        ver("a carga dela", Contas.esforco(a, limites), 152.0); // 10 x (1 + 2 + 3 + 4) + 10.5 x 5 = 152.5
        ver("o número dela", x.id(), "1773165600");

        ver("sem frequência cardíaca", linhas(Pulseira.atividade(treino("p", "2026-03-10T18:00", "2026-03-10T18:45", 57), limites)), "{\"duracao_s\":2700,\"grupo\":\"outro\",\"id\":1773165600,\"inicio\":\"2026-03-10 18:00\",\"km\":0,\"movimento_s\":2700,\"tipo\":\"yoga\"}");
        // Readings at 18:10, 18:30 and 18:50: each one is worth five minutes to each side.
        Pulseira.Treino raras = treino("p", "2026-03-10T18:00", "2026-03-10T19:00", 45);
        raras.fc = fc("2026-03-10T18:10", 1200, 120, 120, 140);
        ver("poucas leituras não enchem o treino", linhas(Pulseira.atividade(raras, limites).opt("zonas_s")), "[0,1200,600,0,0]");
        raras.fc = fc("2026-03-10T18:10", 1200, 113, 114, 171);
        ver("mesmo no começo da zona", linhas(Pulseira.atividade(raras, limites).opt("zonas_s")), "[600,600,0,0,600]");
        raras.fc = fc("2026-03-10T18:58", 60, 120);
        ver("uma só, perto do fim", linhas(Pulseira.atividade(raras, limites).opt("zonas_s")), "[0,420,0,0,0]");
        raras.fc = fc("2026-03-10T18:00", 60, 70, 80, 90);
        ver("sempre abaixo da primeira zona", Pulseira.atividade(raras, limites).has("zonas_s") + " " + Pulseira.atividade(raras, limites).opt("fc_media"), "false 80.0");

        for (long pausa : new long[] {0, 60_000, 3_599_000, 3_600_000, 9_999_000, -60_000}) {
            x.pausa = pausa;
            double movimento = Pulseira.atividade(x, limites).optDouble("movimento_s");
            ver("pausa de " + pausa / 1000 + " s", movimento, pausa > 0 && pausa < 3_600_000 ? 3600 - pausa / 1000.0 : 3600.0);
        }
        for (String[] nome : new String[][] {{" Corrida leve ", "Corrida leve"}, {"  ", "null"}, {"", "null"}, {null, "null"}})
            ver("o título", Pulseira.atividade(new Pulseira.Treino("p", nome[0], t("2026-03-10T18:00"), t("2026-03-10T19:00"), 0, 33), limites).opt("nome"), nome[1]);
        ver("a hora é a de lá", Pulseira.atividade(new Pulseira.Treino("p", null, t("2026-03-10T23:30"), t("2026-03-11T00:30"), 9 * 3600, 33), limites).opt("inicio"), "2026-03-11 08:30");
        ver("a hora antes de mudar", Pulseira.atividade(new Pulseira.Treino("p", null, t("2026-10-25T00:30"), t("2026-10-25T02:30"), 3600, 33), limites).opt("inicio"), "2026-10-25 01:30");
        ver("e a duração quando ela muda", Pulseira.atividade(new Pulseira.Treino("p", null, t("2026-10-25T00:30"), t("2026-10-25T02:30"), 3600, 33), limites).opt("duracao_s"), "7200.0");
    }

    /** The highest minute decides the zones of every workout from then on, so a mistake of the sensor must not get in. */
    private static void minutoMaisAlto() {
        ver("sem leituras", Pulseira.maisAlta(new long[0][]), 0.0);
        int[] bpm = new int[241]; // twenty minutes, one reading every five seconds, with one minute at 185
        for (int i = 0; i < bpm.length; i++) bpm[i] = i >= 120 && i <= 132 ? 185 : 140;
        ver("um minuto a 185", Pulseira.maisAlta(fc("2026-03-10T18:00", 5, bpm)), 185.0);
        ver("uma leitura por minuto", Pulseira.maisAlta(fc("2026-03-10T18:00", 60, 150, 150, 170, 170, 150)), 170.0);
        // One wrong reading of 240 in a workout at 120. A minute has twelve, so it should move the minute by 10; up to 20 is left for shorter pieces.
        double noMeio = 0, naPonta = 0;
        for (int i = 0; i <= 240; i++) {
            for (int k = 0; k < bpm.length; k++) bpm[k] = k == i ? 240 : 120;
            double v = Pulseira.maisAlta(fc("2026-03-10T18:00", 5, bpm));
            if (i > 12) noMeio = Math.max(noMeio, v);
            else naPonta = Math.max(naPonta, v);
        }
        entre("uma leitura errada a meio", noMeio, 120, 140);
        entre("uma leitura errada logo no início", naPonta, 120, 140);
        // The same when the band goes back to reading after a break.
        long[][] pausa = new long[40][];
        for (int i = 0; i < 40; i++) pausa[i] = new long[] {t("2026-03-10T18:00") + (i * 5 + (i >= 20 ? 300 : 0)) * 1000L, i == 20 ? 240 : 120};
        entre("uma leitura errada depois de uma pausa", Pulseira.maisAlta(pausa), 120, 140);
        entre("duas leituras afastadas, uma delas errada", Pulseira.maisAlta(fc("2026-03-10T18:00", 600, 110, 235)), 0, 200);
    }

    /** Android's numbers (ExerciseSessionType), read from its own list and not from the class being tested. */
    private static final String[] DO_ANDROID = {"other", "badminton", "other", "basketball", "cycling", "indoor_cycling", "hiit", "boxing", "strength_training", "other",
        "dance", "other", "other", "other", "other", "other", "other", "other", "other", "handball",
        "hiit", "hiking", "other", "other", "martial_arts", "other", "other", "pilates", "other", "rock_climbing",
        "other", "rowing", "other", "running", "treadmill_running", "other", "other", "other", "skiing", "snowboarding",
        "other", "soccer", "other", "other", "stair_climbing", "strength_training", "stretching", "surfing", "open_water_swimming", "lap_swimming",
        "table_tennis", "tennis", "volleyball", "walking", "other", "strength_training", "other", "yoga", "other", "stair_climbing",
        "elliptical", "indoor_rowing"};
    private static final List<String> DA_PAGINA = List.of("running treadmill_running walking hiking cycling indoor_cycling lap_swimming open_water_swimming strength_training hiit yoga pilates stretching rowing indoor_rowing elliptical stair_climbing soccer basketball tennis table_tennis badminton volleyball handball dance martial_arts boxing surfing rock_climbing skiing snowboarding other".split(" "));

    private static void tipos() {
        ver("tipos do Android", DO_ANDROID.length, 62);
        for (int i = -1; i <= 62; i++) {
            Pulseira.Treino x = treino("p", "2026-03-10T18:00", "2026-03-10T19:00", i);
            JSONObject a = Pulseira.atividade(x, Pulseira.limites(190));
            String tipo = i < 0 || i > 61 ? "other" : DO_ANDROID[i];
            ver("tipo " + i, a.opt("tipo") + " " + a.opt("grupo"), tipo + " " + (tipo.equals("strength_training") ? "forca" : tipo.endsWith("running") ? "corrida" : "outro"));
            ver("a página conhece o tipo " + i, DA_PAGINA.contains(a.optString("tipo")), true);
            ver("força " + i, x.forca(), i == 45 || i == 55 || i == 8);
            if (tipo.matches("running|treadmill_running|walking|hiking|cycling|indoor_cycling|lap_swimming|open_water_swimming|rowing")) ver("anda " + i, x.anda(), true);
            if (tipo.matches("strength_training|yoga|pilates|stretching|hiit|boxing|martial_arts|dance|rock_climbing|table_tennis")) ver("não anda " + i, x.anda(), false);
        }
    }

    // ---------- Everything together ----------

    /** The first number that is not a number, or null. */
    static String estragado(Object v, String onde) {
        if (v instanceof Number n && !Double.isFinite(n.doubleValue())) return onde + " = " + n;
        if (v instanceof JSONObject o) for (Iterator<?> i = o.keys(); i.hasNext(); ) {
            String k = (String) i.next(), e = estragado(o.opt(k), onde + "." + k);
            if (e != null) return e;
        }
        if (v instanceof JSONArray l) for (int i = 0; i < l.length(); i++) {
            String e = estragado(l.opt(i), onde + "[" + i + "]");
            if (e != null) return e;
        }
        return null;
    }

    /** What the app keeps after reading some nights, half hours, HRV readings and workouts. */
    static JSONObject guardar(List<Pulseira.Sono> sonos, List<Pulseira.Meia> meias, List<double[]> hrv, List<Pulseira.Treino> treinos, ZoneId zona) {
        JSONObject dias = new JSONObject(), atividades = new JSONObject();
        TreeMap<LocalDate, Pulseira.Noite> noites = Pulseira.noites(sonos);
        Pulseira.dormir(dias, noites);
        Pulseira.coracao(dias, meias, noites, zona);
        Pulseira.aDormir(dias, "hrv", hrv, 1, 300, 0, true, noites, zona);
        double maxima = Pulseira.FC_MAXIMA;
        List<Pulseira.Treino> l = Pulseira.semRepetidos(treinos);
        for (Pulseira.Treino x : l) maxima = Math.max(maxima, Pulseira.maisAlta(x.fc));
        JSONArray limites = Pulseira.limites(maxima);
        for (Pulseira.Treino x : l) J.por(atividades, x.id(), Pulseira.atividade(x, limites));
        Pulseira.repouso(dias);
        return J.obj("dias", dias, "atividades", atividades, "limites", limites);
    }

    /** Sixty days that are all the same: 7 h 30 of sleep, an HRV of 50, 52 at rest and an hour of training. On the last one the night may be a bad one: 5 h, 30 and 62. */
    private static JSONObject iguais(LocalDate hoje, boolean ma) throws JSONException {
        List<Pulseira.Sono> sonos = new ArrayList<>();
        List<Pulseira.Meia> meias = new ArrayList<>();
        List<double[]> hrv = new ArrayList<>();
        List<Pulseira.Treino> treinos = new ArrayList<>();
        for (int k = 59; k >= 0; k--) {
            String dia = hoje.minusDays(k).toString(), antes = hoje.minusDays(k + 1).toString();
            boolean pior = ma && k == 0;
            sonos.add(pior ? sono("p", dia + "T02:00", dia + "T07:00", 0, f(0, 300, LEVE))
                    : sono("p", antes + "T23:00", dia + "T07:00", 0, f(0, 120, LEVE), f(120, 210, PROFUNDO), f(210, 240, DESPERTO), f(240, 330, REM), f(330, 480, LEVE)));
            for (int i = 0; i < 48; i++) meias.add(meia(dia, i, i >= 6 && i < 10 ? pior ? 62 : 52 : i == 36 || i == 37 ? 140 : 70, 30));
            for (int i = 2; i < 7; i++) hrv.add(new double[] {t(dia + "T0" + i + ":10"), pior ? 30 : 46 + 2 * (i - 2)});
            treinos.add(hora(dia + "T18:00", dia + "T19:00", 45));
        }
        return Contas.resumo(new JSONObject(guardar(sonos, meias, hrv, treinos, UTC).toString()), hoje);
    }

    private static JSONObject ultimo(JSONObject resumo, String lista) {
        JSONArray l = resumo.optJSONArray(lista);
        return l.optJSONObject(l.length() - 1);
    }

    private static String sinais(JSONObject resumo) {
        StringBuilder b = new StringBuilder();
        for (JSONObject s : J.lista(resumo.opt("sinais"))) b.append(s.optString("nome")).append(' ').append(s.optBoolean("bom")).append("; ");
        return b.toString();
    }

    private static void doisMeses() throws JSONException {
        LocalDate hoje = d("2026-03-31");
        JSONObject r = iguais(hoje, false);
        ver("60 dias", r.optJSONArray("dias").length() + " " + r.optJSONArray("atividades").length() + " " + r.optJSONArray("carga").length(), "60 60 60");
        // Asleep: 12 half hours at 70 and 4 at 52 make 65.5, which rounds to the even number.
        ver("um dia", linhas(ultimo(r, "dias")), "{\"acordado\":0.5,\"deitou\":-60,\"dia\":\"2026-03-31\",\"fc_max\":160,\"fc_min\":47,\"fc_repouso\":52,\"fcr_contas\":52,\"hrv\":50,\"levantou\":420,\"leve\":4.5,\"profundo\":1.5,\"rem\":1.5,\"sono\":7.5,\"sono_acordou\":1,\"sono_fc\":66}");
        // With the same load every day, fitness is 152 x (1 - e^(-60/42)) and fatigue 152 x (1 - e^(-60/7)).
        ver("a carga", linhas(ultimo(r, "carga")), "{\"carga\":152,\"dia\":\"2026-03-31\",\"fadiga\":152,\"fisica\":115.6,\"frescura\":-36.4}");
        // 7.5 of 8 hours is 94; HRV and heart rate equal to the usual are worth 65; as much fatigue as fitness is worth 80: 28.2 + 16.25 + 16 + 9.75 + 9.4 = 79.6.
        ver("a prontidão", ultimo(r, "prontidao").opt("nota") + " " + linhas(ultimo(r, "prontidao").opt("partes")), "80.0 {\"carga\":80,\"fc\":65,\"historico\":94,\"hrv\":65,\"sono\":94}");
        int notas = 0;
        for (JSONObject p : J.lista(r.opt("prontidao"))) if (p.has("nota")) notas++;
        ver("há nota a partir do oitavo dia", notas, 53);
        ver("os sinais", sinais(r), "HRV true; FC em repouso true; Sono true; ");
        ver("só números a sério", estragado(r, ""), null);

        r = iguais(hoje, true);
        // 5 of 8 hours is 62; HRV and heart rate so far from the usual are worth 0: 18.6 + 16 + 9.4 = 44.
        ver("uma noite má", ultimo(r, "prontidao").opt("nota") + " " + linhas(ultimo(r, "prontidao").opt("partes")), "44.0 {\"carga\":80,\"fc\":0,\"historico\":94,\"hrv\":0,\"sono\":62}");
        ver("os sinais dela", sinais(r), "HRV false; FC em repouso false; Sono false; ");
        ver("vazio", linhas(Contas.resumo(guardar(List.of(), List.of(), List.of(), List.of(), UTC), hoje).opt("prontidao")), "[]");
    }

    /** Sixty days in Lisbon, all different and with things missing, across the day the clock changes. */
    private static void doisMesesDiferentes() throws JSONException {
        LocalDate hoje = d("2026-04-20");
        Random r = new Random(60);
        for (int vez = 0; vez < 20; vez++) {
            List<Pulseira.Sono> sonos = new ArrayList<>();
            List<Pulseira.Meia> meias = new ArrayList<>();
            List<double[]> hrv = new ArrayList<>();
            List<Pulseira.Treino> treinos = new ArrayList<>();
            boolean comHrv = vez % 3 != 0;
            int dormidas = 0;
            for (int k = 59; k >= 0; k--) {
                LocalDate dia = hoje.minusDays(k);
                long zero = dia.atStartOfDay(LISBOA).toInstant().toEpochMilli(), fim = dia.plusDays(1).atStartOfDay(LISBOA).toInstant().toEpochMilli();
                if (k == 0 || r.nextInt(8) > 0) {
                    dormidas++;
                    long de = zero + (r.nextInt(180) - 90) * 60_000L, ate = de + (300 + r.nextInt(240)) * 60_000L;
                    Pulseira.Sono s = new Pulseira.Sono("p", de, ate, LISBOA.getRules().getOffset(Instant.ofEpochMilli(ate)).getTotalSeconds());
                    if (vez % 2 == 0) fasesSeguidas(s, r, 900_000); // awake for up to a quarter of an hour at a time
                    sonos.add(s);
                    if (comHrv) for (int i = 0; i < 1 + r.nextInt(40); i++) hrv.add(new double[] {de + (long) (r.nextDouble() * (ate - de)), 20 + r.nextInt(80)});
                }
                for (long q = zero; q < fim; q += 1_800_000) if (r.nextInt(10) > 0) {
                    double m = 45 + r.nextInt(60);
                    meias.add(new Pulseira.Meia(q, m, m - r.nextInt(8), m + r.nextInt(60), 1 + r.nextInt(30)));
                }
                if (r.nextInt(3) == 0) {
                    Pulseira.Treino x = new Pulseira.Treino("p", null, zero + 64_800_000L, zero + 64_800_000L + (20 + r.nextInt(90)) * 60_000L, 0, r.nextInt(62));
                    if (r.nextInt(5) > 0) x.fc = batidas(x, r);
                    treinos.add(x);
                }
            }
            JSONObject o = Contas.resumo(new JSONObject(guardar(sonos, meias, hrv, treinos, LISBOA).toString()), hoje);
            ver("diferentes " + vez + ": só números a sério", estragado(o, ""), null);
            int comSono = 0;
            for (JSONObject x : J.lista(o.opt("dias"))) if (x.has("sono")) comSono++;
            ver("diferentes " + vez + ": as noites todas", comSono, dormidas);
            JSONObject u = ultimo(o, "prontidao");
            ver("diferentes " + vez + ": hoje", u.opt("dia") + " " + u.has("nota") + " " + u.optJSONObject("partes").has("hrv") + " " + u.optJSONObject("partes").has("fc"), "2026-04-20 true " + comHrv + " true");
            boolean dentro = true;
            for (JSONObject p : J.lista(o.opt("prontidao"))) if (p.has("nota")) dentro &= p.optDouble("nota") >= 0 && p.optDouble("nota") <= 100;
            ver("diferentes " + vez + ": notas de 0 a 100", dentro, true);
            ver("diferentes " + vez + ": a carga vai até hoje", ultimo(o, "carga").opt("dia"), "2026-04-20");
        }
    }

    /** Four sets of ten, ticked off at 5, 8, 11 and 14 minutes: with ten reps, each one lasted the 30 seconds before. */
    private static void forca() throws JSONException {
        Pulseira.Treino x = treino("p", "2026-03-10T18:00", "2026-03-10T18:20", 45);
        int[] bpm = new int[241];
        for (int i = 0; i < bpm.length; i++) {
            int s = i * 5 % 180, volta = i * 5 / 180; // the sets end at 300, 480, 660 and 840 s: 120 s into each turn of three minutes
            boolean ha = volta >= 1 && volta <= 4;
            bpm[i] = !ha ? 100 : s >= 90 && s <= 120 ? 130 : s > 120 && s <= 150 ? 140 : 100;
        }
        x.fc = fc("2026-03-10T18:00", 5, bpm);
        ver("é de força", x.forca() + " " + Pulseira.atividade(x, Pulseira.limites(190)).opt("grupo"), "true forca");
        Forca.Atividade a = new Forca.Atividade();
        a.inicio = x.de;
        a.fc = x.fc;
        a = Forca.deJson(new JSONObject(Forca.paraJson(a).toString())); // the way it is kept in the phone
        Lyfta.Treino l = new Lyfta.Treino();
        l.titulo = "Peito";
        l.inicio = Instant.ofEpochMilli(x.de + 60_000);
        l.fim = Instant.ofEpochMilli(x.de + 900_000);
        for (int fim : new int[] {300, 480, 660, 840}) {
            Lyfta.Serie s = new Lyfta.Serie("Supino", 60, 10, "");
            s.quando = x.de + fim * 1000L;
            l.series.add(s);
        }
        ver("junta-se ao treino da app", java.util.Arrays.toString(Forca.juntar(List.of(l), List.of(a))), "[0]");
        JSONObject r = Forca.analisar(l, a, UTC);
        ver("o modo", r.opt("modo") + " " + r.opt("n_garmin") + " " + r.opt("fc_max") + " " + r.optJSONArray("fc").length() + " " + r.opt("duracao_s"), "app 0 140 241 1200.0");
        String serie = "\"exercicio\":\"Supino\",\"fc_media\":130,\"fc_pico\":140,\"fim_s\":%d,\"inicio_s\":%d,\"peso\":60,\"reps\":10,\"rm1\":80}";
        String[] certas = {"{\"descanso_s\":150,\"descida_60s\":40," + serie, "{\"descanso_s\":150,\"descida_60s\":40," + serie, "{\"descanso_s\":150,\"descida_60s\":40," + serie, "{\"descida_60s\":40," + serie};
        for (int i = 0; i < 4; i++) ver("a série " + (i + 1), linhas(r.optJSONArray("series").opt(i)), String.format(certas[i], 300 + 180 * i, 270 + 180 * i));
        ver("só números a sério", estragado(r, ""), null);
        // Without the taps, as in Lyfta, only the heart rate of the whole workout is known.
        for (Lyfta.Serie s : l.series) s.quando = 0;
        r = Forca.analisar(l, a, UTC);
        ver("sem toques", r.opt("modo") + " " + r.optJSONArray("series").length() + " " + linhas(r.optJSONArray("series").opt(0)), "treino 4 {\"exercicio\":\"Supino\",\"peso\":60,\"reps\":10,\"rm1\":80}");
    }

    // ---------- Anything ----------

    /** Counts what went wrong and keeps the shortest case. */
    private static final class Contagem {
        final Map<String, String> menor = new TreeMap<>();
        final Map<String, Integer> vezes = new TreeMap<>();

        void ver(String oque, boolean certo, Supplier<String> caso) {
            vezes.merge(oque, certo ? 0 : 1, Integer::sum);
            if (!certo) menor.merge(oque, caso.get(), (a, b) -> b.length() < a.length() ? b : a);
        }

        void fim(String nome) {
            vezes.forEach((oque, n) -> ProvaPulseira.ver(nome + ": " + oque, n == 0 ? "sempre" : n + " vezes que não, por exemplo " + menor.get(oque), "sempre"));
        }
    }

    /** Stages one after the other, some with a hole in between, all inside the session, as Health Connect asks for. */
    static void fasesSeguidas(Pulseira.Sono s, Random r, int maximoAcordado) {
        for (long q = s.de; q < s.ate; ) {
            int tipo = r.nextInt(8);
            long fim = Math.min(s.ate, q + 20_000 + r.nextInt(tipo == DESPERTO || tipo == FORA || tipo == NA_CAMA ? maximoAcordado : 5_400_000));
            if (r.nextInt(10) > 0) s.fases.add(new long[] {q, fim, tipo});
            q = fim;
        }
    }

    static long[][] batidas(Pulseira.Treino x, Random r) {
        List<long[]> l = new ArrayList<>();
        int passo = new int[] {1, 5, 60, 900}[r.nextInt(4)];
        for (long q = x.de + r.nextInt(60_000); q <= x.ate; q += (1 + r.nextInt(passo)) * 1000L) l.add(new long[] {q, 40 + r.nextInt(180)});
        return l.toArray(new long[0][]);
    }

    private static String caso(List<Pulseira.Sono> l) {
        StringBuilder b = new StringBuilder();
        for (Pulseira.Sono s : l) {
            b.append("\n        ").append(s.app).append(' ').append(Instant.ofEpochMilli(s.de)).append(" a ").append(Instant.ofEpochMilli(s.ate)).append(" fuso ").append(s.fuso).append(':');
            for (long[] f : s.fases) b.append(" [").append((f[0] - s.de) / 1000).append(',').append((f[1] - s.de) / 1000).append(',').append(f[2]).append(']');
        }
        return b.toString();
    }

    /** How much of the time some session covers it, counted once. */
    private static long coberto(Pulseira.Noite n) {
        long total = 0, ate = Long.MIN_VALUE;
        for (Pulseira.Sono s : n.partes) {
            total += Math.max(0, s.ate - Math.max(ate, s.de));
            ate = Math.max(ate, s.ate);
        }
        return total;
    }

    /** How wrong the stages and the sessions may be: 0 as Health Connect accepts them, 1 with overlapping sessions, 2 with stages that make no sense. */
    private static void noitesAoAcaso(String nome, int mal, int vezes, Random r) throws JSONException {
        Contagem c = new Contagem();
        for (int vez = 0; vez < vezes; vez++) {
            List<Pulseira.Sono> l = new ArrayList<>();
            int fuso = new int[] {0, 3600, -10_800, 32_400, 19_800, -39_600, 50_400}[r.nextInt(7)];
            for (int app = 0; app <= r.nextInt(3); app++) {
                long q = t("2026-03-09T00:00") + r.nextInt(86_400_000);
                for (int i = 0; i <= r.nextInt(5); i++) {
                    long de = mal == 0 ? q + r.nextInt(14_400_000) : t("2026-03-09T12:00") + r.nextInt(100_000_000), ate = de + (mal > 0 && r.nextInt(20) == 0 ? -1000 : 60_000 + r.nextInt(r.nextBoolean() ? 7_200_000 : 36_000_000));
                    Pulseira.Sono s = new Pulseira.Sono("app" + app, de, ate, fuso);
                    if (mal < 2 && r.nextInt(4) > 0) fasesSeguidas(s, r, 5_400_000);
                    if (mal == 2) for (int k = r.nextInt(12); k > 0; k--) {
                        long a = de - 1_800_000 + r.nextInt(40_000_000);
                        s.fases.add(new long[] {a, a - 60_000 + r.nextInt(9_000_000), r.nextInt(11) - 1});
                    }
                    l.add(s);
                    q = Math.max(q, ate);
                }
            }
            Supplier<String> caso = () -> caso(l);
            JSONObject dias = new JSONObject();
            TreeMap<LocalDate, Pulseira.Noite> noites;
            try {
                noites = Pulseira.noites(new ArrayList<>(l));
                Pulseira.dormir(dias, noites);
            } catch (RuntimeException erro) {
                c.ver("não rebenta", false, () -> erro + caso.get());
                continue;
            }
            c.ver("não rebenta", true, caso);
            c.ver("só números a sério", estragado(dias, "") == null, caso);
            c.ver("um dia por noite", dias.length() == noites.size(), caso);
            for (Map.Entry<LocalDate, Pulseira.Noite> e : noites.entrySet()) {
                Pulseira.Noite n = e.getValue();
                JSONObject o = dias.optJSONObject(e.getKey().toString());
                double sono = o.optDouble("sono", 0), acordado = ou0(o, "acordado"), deitou = o.optDouble("deitou"), levantou = o.optDouble("levantou"), dura = (n.ate() - n.de()) / 3_600_000.0;
                double soma = ou0(o, "profundo") + ou0(o, "leve") + ou0(o, "rem");
                c.ver("é do dia em que acabou", Instant.ofEpochMilli(n.ate()).atOffset(ZoneOffset.ofTotalSeconds(fuso)).toLocalDate().equals(e.getKey()), caso);
                c.ver("menos de duas horas não é uma noite", sono >= 1.99, caso);
                c.ver("o sono cabe nas sessões", sono <= coberto(n) / 3_600_000.0 + 0.006, () -> sono + " h de sono em " + coberto(n) / 3_600_000.0 + caso.get());
                c.ver("sono e acordado dão a noite", Math.abs(sono + acordado - dura) < 0.011, () -> sono + " + " + acordado + " em " + dura + caso.get());
                c.ver("as fases cabem no sono", soma <= sono + 0.021, () -> soma + " h de fases em " + sono + " de sono" + caso.get());
                c.ver("minutos com sentido", levantou >= 0 && levantou <= 1440 && deitou < levantou && Math.abs(levantou - deitou - dura * 60) <= 1.01, () -> deitou + " a " + levantou + caso.get());
                c.ver("acordou um número de vezes", ou0(o, "sono_acordou") >= 0 && ou0(o, "sono_acordou") <= 200, caso);
                JSONArray f = Pulseira.fases(n);
                double antes = deitou, contadas = 0;
                boolean ordem = true, niveis = true;
                double[] porNivel = new double[4];
                for (int i = 0; i < f.length(); i++) {
                    double a = f.getJSONArray(i).getDouble(0), b = f.getJSONArray(i).getDouble(1), v = f.getJSONArray(i).getDouble(2);
                    ordem &= a >= antes && b > a && b <= levantou;
                    niveis &= v == 0 || v == 1 || v == 2 || v == 3;
                    antes = b;
                    contadas += b - a;
                    if (niveis) porNivel[(int) v] += b - a;
                }
                double total = contadas;
                int quantas = 2;
                for (Pulseira.Sono s : n.partes) quantas += s.fases.size() + 1;
                double folga = quantas; // each one may lose or gain a minute when it is rounded
                c.ver("a lista vai por ordem", ordem, () -> f + caso.get());
                c.ver("a lista só tem níveis de 0 a 3", niveis, () -> f + caso.get());
                c.ver("a lista cabe na noite", total <= levantou - deitou, () -> f + caso.get());
                if (f.length() > 0) c.ver("a lista e as horas dizem o mesmo", Math.abs(porNivel[0] - ou0(o, "profundo") * 60) <= folga && Math.abs(porNivel[1] - ou0(o, "leve") * 60) <= folga && Math.abs(porNivel[2] - ou0(o, "rem") * 60) <= folga, () -> f + " e " + o + caso.get());
            }
            if (mal == 0) {
                List<Pulseira.Sono> outra = new ArrayList<>(l);
                Collections.shuffle(outra, r);
                JSONObject dias2 = new JSONObject();
                Pulseira.dormir(dias2, Pulseira.noites(outra));
                c.ver("não depende da ordem", linhas(dias).equals(linhas(dias2)), caso);
            }
        }
        c.fim(nome);
    }

    private static void coracaoAoAcaso(int vezes, Random r) throws JSONException {
        Contagem c = new Contagem();
        for (int vez = 0; vez < vezes; vez++) {
            ZoneId zona = List.of(UTC, LISBOA, TOQUIO).get(r.nextInt(3));
            long zero = t(List.of("2026-03-10T00:00", "2026-03-28T00:00", "2026-10-24T00:00").get(r.nextInt(3)));
            List<Pulseira.Meia> meias = new ArrayList<>();
            int falta = 1 + r.nextInt(5);
            for (int i = 0; i < 120; i++) if (r.nextInt(falta) == 0) {
                double minimo = 30 + r.nextInt(100), media = minimo + r.nextInt(30), maximo = media + r.nextInt(60);
                meias.add(new Pulseira.Meia(zero + i * 1_800_000L, media, minimo, maximo, r.nextInt(r.nextBoolean() ? 3 : 200)));
            }
            Collections.shuffle(meias, r);
            long de = zero + 60_000L * r.nextInt(2000), ate = de + 60_000L * (130 + r.nextInt(500));
            TreeMap<LocalDate, Pulseira.Noite> noites = Pulseira.noites(new ArrayList<>(List.of(new Pulseira.Sono("a", de, ate, zona.getRules().getOffset(Instant.ofEpochMilli(ate)).getTotalSeconds()))));
            List<double[]> hrv = new ArrayList<>(), noDia = new ArrayList<>();
            LocalDate dia = Instant.ofEpochMilli(ate).atZone(zona).toLocalDate();
            for (int i = r.nextInt(300); i > 0; i--) hrv.add(new double[] {zero + r.nextInt(200_000_000), r.nextInt(400) - 50});
            for (double[] x : hrv) if (Instant.ofEpochMilli((long) x[0]).atZone(zona).toLocalDate().equals(dia)) noDia.add(x);
            JSONObject dias = new JSONObject();
            JSONArray curva;
            try {
                Pulseira.coracao(dias, meias, noites, zona);
                Pulseira.repouso(dias);
                Pulseira.aDormir(dias, "hrv", hrv, 1, 300, 0, r.nextBoolean(), noites, zona);
                curva = Pulseira.curva(noDia, dia, 1 + r.nextInt(10), 20, 250, zona);
            } catch (RuntimeException erro) {
                c.ver("não rebenta", false, erro::toString);
                continue;
            }
            c.ver("não rebenta", true, () -> "");
            c.ver("só números a sério", estragado(dias, "") == null && estragado(curva, "") == null, dias::toString);
            for (Iterator<?> i = dias.keys(); i.hasNext(); ) {
                JSONObject o = dias.optJSONObject((String) i.next());
                if (o.has("fc_min")) c.ver("o mais baixo não passa do mais alto", o.optDouble("fc_min") <= o.optDouble("fc_max"), o::toString);
                if (o.has("fc_repouso")) c.ver("em repouso está entre os dois", o.optDouble("fc_repouso") >= o.optDouble("fc_min") && o.optDouble("fc_repouso") <= o.optDouble("fc_max"), o::toString);
                if (o.has("sono_fc")) c.ver("a dormir tem um valor possível", o.optDouble("sono_fc") >= 30 && o.optDouble("sono_fc") <= 160, o::toString);
                if (o.has("hrv")) c.ver("a HRV está nos limites", o.optDouble("hrv") >= 1 && o.optDouble("hrv") <= 300, o::toString);
            }
            double antes = -1;
            boolean certa = true;
            for (int i = 0; i < curva.length(); i++) {
                double m = curva.getJSONArray(i).getDouble(0), v = curva.getJSONArray(i).getDouble(1);
                certa &= m > antes && m < 1440 && v >= 20 && v <= 250;
                antes = m;
            }
            c.ver("a curva vai por ordem e cabe no dia", certa, curva::toString);
        }
        c.fim("coração ao acaso");
    }

    private static void treinosAoAcaso(int vezes, Random r) {
        Contagem c = new Contagem();
        for (int vez = 0; vez < vezes; vez++) {
            List<Pulseira.Treino> l = new ArrayList<>();
            for (int i = 0; i <= r.nextInt(6); i++) {
                long de = t("2026-03-10T10:00") + r.nextInt(20_000_000);
                Pulseira.Treino x = new Pulseira.Treino("app" + r.nextInt(3), r.nextBoolean() ? "x" : null, de, de - 1000 + r.nextInt(12_000_000), 3600 * (r.nextInt(26) - 12), r.nextInt(70) - 4);
                x.pausa = r.nextInt(8_000_000) - 500_000;
                if (r.nextInt(4) > 0) x.fc = batidas(x, r);
                if (r.nextBoolean()) x.metros = r.nextDouble() * 40_000;
                if (r.nextBoolean()) x.subida = r.nextDouble() * 900;
                if (r.nextBoolean()) x.calorias = r.nextDouble() * 2000;
                l.add(x);
            }
            Supplier<String> caso = () -> {
                StringBuilder b = new StringBuilder();
                for (Pulseira.Treino x : l) b.append(' ').append(x.app).append(' ').append(Instant.ofEpochMilli(x.de)).append(" a ").append(Instant.ofEpochMilli(x.ate)).append(" com ").append(x.fc.length).append(';');
                return b.toString();
            };
            try {
                List<Pulseira.Treino> unicos = Pulseira.semRepetidos(l);
                for (Pulseira.Treino x : l) {
                    boolean igual = false;
                    for (Pulseira.Treino y : unicos) igual |= x == y || 2 * (Math.min(x.ate, y.ate) - Math.max(x.de, y.de)) > Math.min(x.ate - x.de, y.ate - y.de) && y.ate - y.de >= x.ate - x.de;
                    c.ver("só sai o que está noutro mais comprido", igual || x.ate <= x.de, caso);
                }
                java.util.Set<String> ids = new java.util.HashSet<>();
                for (int i = 0; i < unicos.size(); i++) {
                    Pulseira.Treino x = unicos.get(i);
                    ids.add(x.id());
                    c.ver("ficam por ordem", i == 0 || unicos.get(i - 1).de <= x.de, caso);
                    double alta = Pulseira.maisAlta(x.fc), maior = 0;
                    for (long[] p : x.fc) maior = Math.max(maior, p[1]);
                    double pico = maior;
                    c.ver("o minuto mais alto não passa da leitura mais alta", alta <= pico + 1e-9, () -> alta + " com " + pico + caso.get());
                    JSONArray limites = Pulseira.limites(Math.max(Pulseira.FC_MAXIMA, alta));
                    JSONObject a = Pulseira.atividade(x, limites);
                    double dura = (x.ate - x.de) / 1000.0, soma = 0;
                    JSONArray z = a.optJSONArray("zonas_s");
                    boolean positivas = true;
                    for (int k = 0; z != null && k < z.length(); k++) {
                        soma += z.optDouble(k);
                        positivas &= z.optDouble(k) >= 0;
                    }
                    double emZonas = soma;
                    c.ver("as zonas cabem no treino", positivas && emZonas <= dura + 2.5, () -> emZonas + " s em " + dura + caso.get()); // each of the five is rounded to the second
                    c.ver("o tempo a mexer cabe no treino", a.optDouble("movimento_s") > 0 && a.optDouble("movimento_s") <= dura, () -> a + caso.get());
                    if (x.fc.length > 0) c.ver("a média não passa do máximo", a.optDouble("fc_media") <= a.optDouble("fc_max") && a.optDouble("fc_max") == pico, () -> a + caso.get());
                    c.ver("a carga é um número", x.fc.length == 0 || J.num(J.obj("c", Contas.esforco(a, limites)), 0, "c") != null, () -> a + caso.get());
                    c.ver("só números a sério", estragado(a, "") == null, () -> a + caso.get());
                }
                c.ver("cada um tem o seu número", ids.size() == unicos.size(), caso);
                c.ver("não rebenta", true, caso);
            } catch (RuntimeException erro) {
                c.ver("não rebenta", false, () -> erro + caso.get());
            }
        }
        c.fim("treinos ao acaso");
    }

    public static void main(String[] args) throws Exception {
        noites();
        fasesTortas();
        acordou();
        fusos();
        medias();
        coracao();
        repouso();
        inventadas();
        meioDia();
        curvas();
        repetidos();
        atividades();
        minutoMaisAlto();
        tipos();
        doisMeses();
        doisMesesDiferentes();
        forca();
        noitesAoAcaso("noites ao acaso", 0, 4000, new Random(1));
        noitesAoAcaso("noites com sessões sobrepostas", 1, 4000, new Random(2));
        noitesAoAcaso("noites com fases sem sentido", 2, 4000, new Random(3));
        coracaoAoAcaso(4000, new Random(4));
        treinosAoAcaso(4000, new Random(5));
        System.out.println(certos + " certos, " + falhas + " falhas");
    }
}
