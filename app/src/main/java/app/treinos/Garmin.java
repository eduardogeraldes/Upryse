package app.treinos;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import org.json.JSONArray;
import org.json.JSONObject;

/** Sleep, HRV, recovery and activities, from Garmin's personal API (read only). */
final class Garmin {
    static final String API = "https://personal.connectapi.garmin.com";
    static final int DIAS_INICIAIS = 365;
    static final int DIAS_A_REPETIR = 7; // Garmin corrects recent data, for example when the watch syncs late
    static final int FORMATO = 2; // goes up when new fields are stored: reads the whole year again once
    static final int PAGINA = 20; // the API answers 500 to larger pages

    private interface Area {
        void ler() throws IOException;
    }

    private final Rede rede;
    private final String autorizacao;
    private final JSONObject dados;
    private final JSONObject dias;
    private final JSONObject atividades;
    private final LocalDate hoje;
    private final LocalDate inicio;

    Garmin(Rede rede, String token, JSONObject dados, LocalDate hoje) {
        this.rede = rede;
        this.autorizacao = "Bearer " + token;
        this.dados = dados;
        this.hoje = hoje;
        for (String c : new String[] {"dias", "atividades"}) if (dados.optJSONObject(c) == null) J.por(dados, c, new JSONObject());
        this.dias = dados.optJSONObject("dias");
        this.atividades = dados.optJSONObject("atividades");
        LocalDate primeiro = hoje.minusDays(DIAS_INICIAIS);
        String ate = J.texto(dados, "ate");
        if (ate != null && dados.optInt("formato") >= FORMATO) {
            LocalDate recente = LocalDate.parse(ate).minusDays(DIAS_A_REPETIR);
            if (recente.isAfter(primeiro)) primeiro = recente;
        }
        this.inicio = primeiro;
    }

    /** Exchanges the key for a token that is valid for one day. */
    static String entrar(Rede rede, String chave) throws IOException {
        return new String(Rede.insistir(rede, "POST", API + "/personalapitoken-service/personal-api/personal-api-key/token",
                "ApiKey " + chave), "UTF-8").trim();
    }

    /** Adds the new data to what is already there. An area that fails does not spoil the others. Returns what to tell the person, for Lingua.ler. */
    List<JSONArray> atualizar(Consumer<String> progresso) throws IOException {
        JSONArray falhas = new JSONArray();
        String[] nomes = {Lingua.n("o resumo diário"), Lingua.n("o sono"), Lingua.n("a HRV"), Lingua.n("as atividades"), Lingua.n("o peso"), Lingua.n("o VO2 máx."), Lingua.n("as zonas")};
        Area[] areas = {this::resumos, this::sono, this::hrv, this::atividades, this::peso, this::vo2, this::zonas};
        boolean completo = true;
        for (int i = 0; i < areas.length; i++) {
            progresso.accept(Lingua.t("A ler {0}…", Lingua.t(nomes[i])));
            try {
                areas[i].ler();
            } catch (IOException | RuntimeException erro) {
                int codigo = erro instanceof Rede.ErroHttp e ? e.codigo : 0;
                if (codigo == 401 || codigo == 403 || erro instanceof UnknownHostException || erro instanceof ConnectException || erro instanceof SSLHandshakeException || erro instanceof SSLPeerUnverifiedException) throw erro; // key refused or no network: the other areas would fail too
                if (i < 4) completo = false;
                if (codigo != 404) falhas.put(nomes[i]); // 404: does not offer this data
            }
        }
        if (completo) { // if something failed, next time it asks for the same period again
            J.por(dados, "ate", hoje.toString());
            J.por(dados, "formato", FORMATO);
        }
        if (falhas.length() == 0) return List.of();
        return List.of(falhas.length() == areas.length ? Lingua.guardada("Não consegui ler os dados do Garmin. Tenta mais tarde.") : Lingua.guardada("Não consegui ler {0} do Garmin.", falhas));
    }

    private Object pedir(String caminho) throws IOException {
        return Rede.json(Rede.insistir(rede, "GET", API + caminho, autorizacao));
    }

    byte[] ficheiro(String id) throws IOException {
        return Rede.insistir(rede, "GET", API + "/download-service/files/activity/" + id, autorizacao);
    }

    private void juntar(String dia, JSONObject valores) {
        if (dia == null || dia.length() < 10 || valores.length() == 0) return;
        dia = dia.substring(0, 10);
        JSONObject d = dias.optJSONObject(dia);
        if (d == null) J.por(dias, dia, d = new JSONObject());
        for (Iterator<String> i = valores.keys(); i.hasNext(); ) {
            String c = i.next();
            J.por(d, c, valores.opt(c));
        }
    }

    private interface Janela {
        void ler(LocalDate a, LocalDate b) throws IOException;
    }

    private void janelas(int tamanho, Janela f) throws IOException {
        for (LocalDate a = inicio; !a.isAfter(hoje); a = a.plusDays(tamanho)) {
            LocalDate b = a.plusDays(tamanho - 1);
            f.ler(a, b.isAfter(hoje) ? hoje : b);
        }
    }

    private void resumos() throws IOException {
        janelas(28, (a, b) -> {
            for (JSONObject r : J.lista(pedir("/usersummary-service/v2/dailysummaries?startDate=" + a + "&endDate=" + b), "data"))
                juntar(J.texto(r, "calendarDate"), J.obj(
                        "passos", J.num(r, 0, "movement.steps.value", "movement.steps", "totalSteps"),
                        "passos_meta", J.num(r, 0, "movement.steps.goal", "dailyStepGoal"),
                        "fc_repouso", J.num(r, 0, "heartRate.restingValue", "restingHeartRate"),
                        "stress", J.num(r, 0, "stress.avgLevel", "averageStressLevel"),
                        "bateria_max", J.num(r, 0, "bodyBattery.maxValue", "bodyBatteryHighestValue"),
                        "bateria_min", J.num(r, 0, "bodyBattery.minValue", "bodyBatteryLowestValue"),
                        "bateria_carga", J.num(r, 0, "bodyBattery.chargedValue", "bodyBatteryChargedValue"),
                        "bateria_gasto", J.num(r, 0, "bodyBattery.drainedValue", "bodyBatteryDrainedValue"),
                        "fc_min", J.num(r, 0, "heartRate.minValue", "minHeartRate"), "fc_max", J.num(r, 0, "heartRate.maxValue", "maxHeartRate"),
                        "st_repouso", minutos(r, "stress.restDurationInMillis", "restStressDuration"),
                        "st_baixo", minutos(r, "stress.lowStressDurationInMillis", "lowStressDuration"),
                        "st_medio", minutos(r, "stress.mediumStressDurationInMillis", "mediumStressDuration"),
                        "st_alto", minutos(r, "stress.highStressDurationInMillis", "highStressDuration"),
                        "int_moderada", J.num(r, 0, "intensityMinutes.moderate", "intensityMinutes.moderateValue", "moderateIntensityMinutes"),
                        "int_vigorosa", J.num(r, 0, "intensityMinutes.vigorous", "intensityMinutes.vigorousValue", "vigorousIntensityMinutes"),
                        "calorias", J.num(r, 0, "calories.burnedTotal", "calories.total", "calories.totalValue", "totalKilocalories"),
                        "calorias_ativas", J.num(r, 0, "calories.burnedActive", "calories.active", "calories.activeValue", "activeKilocalories"),
                        "andares", J.num(r, 0, "movement.floorsAscended.value", "floors.ascended", "floorsAscended"),
                        "metros", J.num(r, 0, "movement.distance.value", "movement.distanceMeters", "movement.distanceInMeters", "totalDistanceMeters")));
        });
    }

    /** Stress comes in milliseconds in the list of days and in seconds in the old single-day summary. */
    private static Double minutos(JSONObject r, String emMillis, String emSegundos) {
        Double ms = J.num(r, 0, emMillis), s = J.num(r, 0, emSegundos);
        if (ms == null && s == null) return null;
        return J.arredondar(ms != null ? ms / 60_000 : s / 60, 0);
    }

    private static Double horas(JSONObject r, String campo) {
        Double s = J.num(r, 0, campo);
        return s == null || s == 0 ? null : J.arredondar(s / 3600, 2);
    }

    private void sono() throws IOException {
        janelas(14, (a, b) -> {
            for (JSONObject r : J.lista(pedir("/sleep-service/sleep/dailySleepSummariesByDate?startDate=" + a + "&endDate=" + b), "data"))
                juntar(J.texto(r, "calendarDate"), J.obj(
                        "sono", horas(r, "sleepTimeSeconds"), "profundo", horas(r, "deepSleepSeconds"),
                        "leve", horas(r, "lightSleepSeconds"), "rem", horas(r, "remSleepSeconds"),
                        "acordado", horas(r, "awakeSleepSeconds"),
                        "sono_nota", J.num(r, 0, "sleepScores.overall.value", "overallSleepScore", "sleepScore"),
                        "deitou", horaDoDia(r, "sleepStartTimestampLocal"), "levantou", horaDoDia(r, "sleepEndTimestampLocal"),
                        "sono_preciso", J.num(r, 0, "sleepNeed.actual"), "sono_fc", J.num(r, 0, "avgHeartRate"),
                        "sono_resp", J.num(r, 1, "averageRespirationValue"), "sono_spo2", J.num(r, 0, "averageSpO2Value"),
                        "sono_stress", J.num(r, 0, "avgSleepStress"), "sono_acordou", J.num(r, 0, "awakeCount")));
        });
    }

    /** Minutes since midnight of that day; negative if it was the day before. */
    private static Double horaDoDia(JSONObject r, String campo) {
        String dia = J.texto(r, "calendarDate");
        Long t = instanteLocal(J.campo(r, campo));
        if (dia == null || dia.length() < 10 || t == null) return null;
        double m = (t - LocalDate.parse(dia.substring(0, 10)).toEpochDay() * 86_400_000L) / 60_000.0;
        return Math.abs(m) > 2880 ? null : J.arredondar(m, 0);
    }

    /** A clock time, as a number or as text, in milliseconds with no time zone. */
    static Long instanteLocal(Object v) {
        if (v instanceof Number n) return n.longValue();
        if (!(v instanceof String s) || s.length() < 16) return null;
        try {
            return LocalDateTime.parse(s.replace(' ', 'T').replaceAll("(Z|[+-]\\d\\d:?\\d\\d)$", "")).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException erro) {
            return null;
        }
    }

    /** For data that only enriches the screen: without insisting, and without spoiling the rest if Garmin does not give it. */
    private Object tentar(String caminho) throws IOException {
        try {
            return Rede.json(rede.pedir("GET", API + caminho, autorizacao));
        } catch (Rede.ErroHttp erro) {
            if (erro.codigo == 401 || erro.codigo == 429 || erro.codigo >= 500) throw erro;
            return null; // 403 or 404: this watch or this account does not have this data
        }
    }

    /** Fitness age, once a day. The first time it also reads one value per month for the last half year. If it comes empty one day, the last one stays. */
    void idade() throws IOException {
        if (hoje.toString().equals(J.texto(dados, "idade.dia"))) return;
        JSONObject antes = dados.optJSONObject("idade");
        Object r = tentar("/fitnessage-service/fitnessage/v2/" + hoje);
        JSONArray partes = new JSONArray();
        if (J.campo(r, "components") instanceof JSONObject c) for (Iterator<String> i = c.keys(); i.hasNext(); ) {
            String nome = i.next();
            Object p = c.opt(nome);
            if (J.num(p, 1, "value") != null) partes.put(J.obj("nome", nome, "valor", J.num(p, 1, "value"), "alvo", J.num(p, 1, "targetValue"), "idade", J.num(p, 1, "potentialAge")));
        }
        Double fisica = J.num(r, 1, "fitnessAge");
        if (fisica == null && J.num(antes, 1, "fisica") != null) {
            J.por(antes, "dia", hoje.toString());
            return;
        }
        J.por(dados, "idade", J.obj("dia", hoje.toString(), "fisica", fisica, "real", J.num(r, 0, "chronologicalAge"), "possivel", J.num(r, 1, "achievableFitnessAge"), "partes", partes, "historico", fisica == null ? null : (Object) true));
        juntar(hoje.toString(), J.obj("idade_fisica", fisica));
        if (fisica != null && (antes == null || !antes.optBoolean("historico"))) for (int k = 1; k <= 6; k++) {
            LocalDate d = hoje.minusDays(30L * k);
            if (J.campo(dados, "dias." + d) == null) continue; // there was no watch yet
            juntar(d.toString(), J.obj("idade_fisica", J.num(tentar("/fitnessage-service/fitnessage/v2/" + d), 1, "fitnessAge")));
        }
    }

    /** The day in detail: heart rate, HRV for the night and Body Battery, as [minute of the day, value] pairs. */
    JSONObject curvas(LocalDate dia) throws IOException {
        Object fc = tentar("/wellness-service/wellness/dailyHeartRate?date=" + dia);
        Object hrv = tentar("/hrv-service/hrv/" + dia);
        Object bateria = tentar("/wellness-service/wellness/bodyBattery/reports/daily?startDate=" + dia + "&endDate=" + dia);
        return curvas(dia, fc, hrv, bateria, System.currentTimeMillis());
    }

    static JSONObject curvas(LocalDate dia, Object fc, Object hrv, Object bateria, long agora) {
        JSONArray listaHrv = new JSONArray(), eventos = new JSONArray();
        for (JSONObject x : J.lista(hrv, "hrvReadings")) {
            Double v = J.num(x, 0, "hrvValue"), m = x.has("readingTimeLocal") ? minuto(x.opt("readingTimeLocal"), dia, 0L) : minuto(x.opt("readingTimeGMT"), dia, null);
            if (v != null && v > 0 && m != null) listaHrv.put(new JSONArray().put(m).put(v));
        }
        JSONObject b = null;
        for (JSONObject x : bateria instanceof JSONObject o && !o.has("data") ? List.of(o) : J.lista(bateria, "data")) if (b == null || dia.toString().equals(J.texto(x, "date"))) b = x;
        for (JSONObject x : J.lista(b, "bodyBatteryActivityEvent")) {
            Double impacto = J.num(x, 0, "bodyBatteryImpact"), ms = J.num(x, 0, "durationInMilliseconds"), desvio = J.num(x, 0, "timezoneOffset"), m = minuto(x.opt("eventStartTimeGmt"), dia, desvio == null ? desvio(b) : (Long) desvio.longValue());
            if (impacto != null && m != null) eventos.put(J.obj("tipo", J.texto(x, "eventType"), "inicio", m, "dura", ms == null ? null : J.arredondar(ms / 60_000, 0), "impacto", impacto));
        }
        return J.obj("dia", dia.toString(), "lida", agora, "fc", pares(fc, "heartRateValues", dia), "hrv", listaHrv, "bateria", pares(b, "bodyBatteryValuesArray", dia), "eventos", eventos);
    }

    /** Difference between the watch's time and universal time, if the response has both. */
    static Long desvio(Object r) {
        Long local = instanteLocal(J.campo(r, "startTimestampLocal")), geral = instanteLocal(J.campo(r, "startTimestampGMT"));
        return local == null || geral == null ? null : (Long) (local - geral);
    }

    static Double minuto(Object quando, LocalDate dia, Long desvio) {
        Long t = instanteLocal(quando);
        if (t == null) return null;
        long d = desvio != null ? desvio : ZoneId.systemDefault().getRules().getOffset(Instant.ofEpochMilli(t)).getTotalSeconds() * 1000L;
        double m = (t + d - dia.toEpochDay() * 86_400_000L) / 60_000.0;
        return m < -1440 || m > 2880 ? null : J.arredondar(m, 0);
    }

    /** Each row is [time, ..., value]; the value is the first number between 1 and 250. */
    private static JSONArray pares(Object r, String campo, LocalDate dia) {
        return pares(r, campo, dia, 1, desvio(r));
    }

    static JSONArray pares(Object r, String campo, LocalDate dia, int minimo, Long desvio) {
        JSONArray saida = new JSONArray();
        if (!(J.campo(r, campo) instanceof JSONArray linhas)) return saida;
        for (int i = 0; i < linhas.length(); i++) {
            if (!(linhas.opt(i) instanceof JSONArray l) || l.length() < 2) continue;
            Double m = minuto(l.opt(0), dia, desvio);
            for (int k = 1; k < l.length() && m != null; k++) if (l.opt(k) instanceof Number n && n.doubleValue() >= minimo && n.doubleValue() <= 250) {
                saida.put(new JSONArray().put(m).put((Object) J.arredondar(n.doubleValue(), 0)));
                break;
            }
        }
        return saida;
    }

    private void hrv() throws IOException {
        janelas(90, (a, b) -> {
            for (JSONObject r : J.lista(pedir("/hrv-service/hrv/daily/" + a + "/" + b), "hrvSummaries"))
                juntar(J.texto(r, "calendarDate"), J.obj("hrv", J.num(r, 0, "lastNightAvg"), "hrv_semana", J.num(r, 0, "weeklyAvg"),
                        "hrv_min", J.num(r, 0, "baseline.balancedLow"), "hrv_max", J.num(r, 0, "baseline.balancedUpper"),
                        "hrv_estado", J.texto(r, "status")));
        });
    }

    private void peso() throws IOException {
        for (JSONObject r : J.lista(pedir("/weight-service/weight/range/" + inicio + "/" + hoje + "?includeAll=true"), "dailyWeightSummaries")) {
            Double peso = J.num(r, 1, "latestWeight.weight", "weight");
            if (peso != null && peso > 1000) peso = J.arredondar(peso / 1000, 1); // comes in grams
            String dia = J.texto(r, "summaryDate");
            juntar(dia != null ? dia : J.texto(r, "calendarDate"), J.obj("peso", peso));
        }
    }

    private void vo2() throws IOException {
        for (JSONObject r : J.lista(pedir("/metrics-service/metrics/maxmet/daily/" + inicio + "/" + hoje), "maxMetrics"))
            juntar(J.texto(r, "generic.calendarDate"), J.obj("vo2", J.num(r, 1, "generic.vo2MaxPreciseValue", "generic.vo2MaxValue")));
    }

    private void zonas() throws IOException {
        Object resposta = pedir("/biometric-service/heartRateZones/v2");
        JSONArray escolhidos = null;
        List<JSONObject> itens = resposta instanceof JSONObject o ? List.of(o) : J.lista(resposta);
        for (JSONObject z : itens) {
            JSONArray limites = new JSONArray();
            for (int i = 1; i <= 5; i++) {
                Double l = J.num(z, 0, "zone" + i + "Floor");
                if (l != null && l > 0) limites.put(l);
            }
            boolean corrida = "RUNNING".equals(J.texto(z, "sport"));
            if (limites.length() == 5 && (escolhidos == null || corrida)) escolhidos = limites;
            if (escolhidos == limites && corrida) break;
        }
        if (escolhidos != null) J.por(dados, "limites", escolhidos);
    }

    private void atividades() throws IOException {
        for (int posicao = 0; ; posicao += PAGINA) {
            List<JSONObject> lote = J.lista(pedir("/activitylist-service/activities/search/activities?start=" + posicao
                    + "&limit=" + PAGINA + "&startDate=" + inicio + "&endDate=" + hoje), "activityList", "activities", "data");
            for (JSONObject a : lote) if (a.opt("activityId") instanceof Number id) J.por(atividades, String.valueOf(id.longValue()), atividade(a));
            if (lote.size() < PAGINA) return;
        }
    }

    static JSONObject atividade(JSONObject a) {
        String tipo = J.texto(a, "activityType.typeKey");
        if (tipo == null) tipo = "other";
        String nome = J.texto(a, "activityName"), inicio = J.texto(a, "startTimeLocal");
        inicio = inicio == null ? "" : inicio.substring(0, Math.min(16, inicio.length())).replace('T', ' ');
        double duracao = J.ou0(J.num(a, 0, "duration"));
        Double movimento = J.num(a, 0, "movingDuration");
        JSONArray zonas = new JSONArray();
        double soma = 0;
        for (int z = 1; z <= 5; z++) {
            double s = J.ou0(J.num(a, 0, "hrTimeInZone_" + z));
            zonas.put((long) s);
            soma += s;
        }
        return J.obj("id", ((Number) a.opt("activityId")).longValue(), "nome", nome == null || nome.isEmpty() ? tipo : nome, "tipo", tipo,
                "grupo", tipo.equals("strength_training") ? "forca" : tipo.contains("running") ? "corrida" : "outro",
                "inicio", inicio, "km", J.arredondar(J.ou0(J.num(a, 0, "distance")) / 1000, 2), "duracao_s", duracao,
                "movimento_s", movimento == null || movimento == 0 ? duracao : movimento,
                "fc_media", J.num(a, 0, "averageHR"), "fc_max", J.num(a, 0, "maxHR"),
                "cadencia", J.num(a, 0, "averageRunningCadenceInStepsPerMinute"), "subida", J.num(a, 0, "elevationGain"),
                "calorias", J.num(a, 0, "calories"), "vo2", J.num(a, 0, "vO2MaxValue"), "zonas_s", soma > 0 ? zonas : null);
    }
}
