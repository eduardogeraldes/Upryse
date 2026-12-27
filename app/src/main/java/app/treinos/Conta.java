package app.treinos;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * A ligação opcional à conta Garmin: guarda o acesso cifrado, renova-o e vai buscar os extras. A palavra-passe nunca passa por aqui.
 * Se a Garmin deixar de aceitar esta ligação, perdem-se estes gráficos e mais nada.
 */
final class Conta {
    static final String EXTRAS = "extras", PREVISOES = "previsoes.json";
    private static final String PAUSA = "conta_pausa", RECUSADA = "conta_recusada";
    private static final long ANTES_DO_FIM = 15 * 60_000L, HORAS_6 = 6 * 3_600_000L;
    private static final Object RENOVAR = new Object();
    private static int vez; // sobe sempre que se entra ou sai: o que vier de um pedido anterior já não se grava

    private Conta() {}

    static boolean ligada(Context c) {
        return Chaves.existe(c, Chaves.CONTA);
    }

    private static File pasta(Context c) {
        return new File(c.getFilesDir(), EXTRAS);
    }

    private static File ficheiro(Context c, LocalDate dia) {
        return new File(pasta(c), dia + ".json");
    }

    private static long pausa(Context c) {
        long ate = Dados.opcoes(c).getLong(PAUSA, 0), falta = ate - System.currentTimeMillis();
        return falta > 0 && falta <= HORAS_6 ? ate : 0;
    }

    private static String fimDaPausa(Context c) {
        return Instant.ofEpochMilli(pausa(c)).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
    }

    /** O que o ecrã precisa de saber sobre esta ligação. */
    static JSONObject estado(Context c) {
        return J.obj("ligada", ligada(c), "recusada", !ligada(c) && Dados.opcoes(c).getBoolean(RECUSADA, false), "pausa", pausa(c) == 0 ? null : fimDaPausa(c));
    }

    private static JSONObject guardado(Context c) {
        String texto = Chaves.ler(c, Chaves.CONTA);
        try {
            return texto == null ? null : new JSONObject(texto);
        } catch (JSONException erro) {
            return null;
        }
    }

    private static synchronized int agora() {
        return vez;
    }

    private static synchronized void guardar(Context c, int minha, JSONObject acesso) throws GeneralSecurityException {
        if (minha == vez) Chaves.guardar(c, Chaves.CONTA, acesso.toString());
    }

    /** Troca o bilhete da página da Garmin por um acesso. Devolve null se ficou ligada, ou a explicação, com o passo e o erro. */
    static String entrar(Context c, Rede rede, String bilhete, String servico) {
        int minha;
        synchronized (Conta.class) {
            minha = ++vez;
        }
        int passo = 1;
        try {
            JSONObject acesso = Extras.entrar(rede, bilhete, servico);
            passo = 2;
            J.por(acesso, "nome", new Extras(rede, acesso.optString("acesso")).nome());
            guardar(c, minha, acesso);
            if (!ligada(c)) return "A ligação foi cancelada.";
            Dados.opcoes(c).edit().remove(PAUSA).remove(RECUSADA).commit();
            return null;
        } catch (Rede.ErroHttp erro) {
            String codigo = "Passo " + passo + ", erro " + erro.codigo + (erro.motivo == null ? "" : " (" + erro.motivo + ")") + ".";
            if (erro.codigo == 429) return "O Garmin está a limitar as entradas. Tenta daqui a umas horas. " + codigo;
            if (erro.codigo >= 500) return "O Garmin está com problemas. Tenta mais tarde. " + codigo;
            return "O Garmin não deixou ligar a conta. " + codigo;
        } catch (IOException | GeneralSecurityException | RuntimeException erro) {
            Registo.erro("conta, passo " + passo, erro);
            return semRede(erro) ? "Sem ligação ao Garmin. Tenta outra vez." : "Não consegui ligar a conta. Passo " + passo + ", " + erro.getClass().getSimpleName() + ".";
        }
    }

    /** Esquece o acesso. O que ainda vier de um pedido a meio já não se guarda. */
    static synchronized void esquecer(Context c) {
        vez++;
        Chaves.apagar(c, Chaves.CONTA);
    }

    /** Esquece o acesso e apaga tudo o que veio com ele. */
    static synchronized void sair(Context c) {
        esquecer(c);
        Dados.opcoes(c).edit().remove(PAUSA).remove(RECUSADA).commit();
        File[] l = pasta(c).listFiles();
        if (l != null) for (File f : l) if (!f.delete()) android.util.Log.w("Treinos", "não apaguei " + f.getName());
        File p = new File(c.getFilesDir(), PREVISOES);
        if (p.exists() && !p.delete()) android.util.Log.w("Treinos", "não apaguei as previsões");
    }

    private static boolean semRede(Exception erro) {
        return erro instanceof java.net.UnknownHostException || erro instanceof java.net.SocketException || erro instanceof java.net.SocketTimeoutException;
    }

    /** O acesso que está a valer, renovado quando está a acabar ou quando o Garmin acabou de recusar este. Só um pedido o renova de cada vez. */
    private static JSONObject acesso(Context c, Rede rede, String recusado) throws IOException, GeneralSecurityException {
        synchronized (RENOVAR) {
            int minha = agora();
            JSONObject a = guardado(c);
            if (a == null) throw new Rede.ErroHttp(401);
            long falta = a.optLong("ate") - System.currentTimeMillis();
            boolean serve = !a.optString("acesso").equals(recusado) && falta > 0;
            if (serve && falta > ANTES_DO_FIM) return a;
            try {
                JSONObject novo = Extras.renovar(rede, a);
                guardar(c, minha, novo);
                return novo;
            } catch (IOException erro) {
                if (serve) return a; // ainda dura uns minutos; volta a tentar no próximo pedido
                if (erro instanceof Rede.ErroHttp e && (e.codigo == 400 || e.codigo == 401)) perder(c, minha);
                throw erro;
            }
        }
    }

    /** O Garmin já não renova este acesso: só entrando outra vez. O que já se leu fica. */
    private static synchronized void perder(Context c, int minha) {
        if (minha != vez) return;
        esquecer(c);
        Dados.opcoes(c).edit().putBoolean(RECUSADA, true).commit();
    }

    private interface Leitura<T> {
        T ler(Extras e, String nome) throws IOException;
    }

    private static <T> T com(Context c, Rede rede, Leitura<T> leitura) throws IOException, GeneralSecurityException {
        for (String recusado = null; ; ) {
            JSONObject a = acesso(c, rede, recusado);
            try {
                return leitura.ler(new Extras(rede, a.optString("acesso")), a.optString("nome"));
            } catch (Rede.ErroHttp erro) {
                if (erro.codigo != 401 || recusado != null) throw erro;
                recusado = a.optString("acesso");
            }
        }
    }

    private static void lerDia(Context c, Rede rede, LocalDate dia) throws IOException, GeneralSecurityException {
        int minha = agora();
        gravar(c, minha, ficheiro(c, dia), com(c, rede, (e, nome) -> e.dia(dia, nome)));
    }

    private static synchronized void gravar(Context c, int minha, File f, JSONObject o) throws IOException {
        if (minha != vez) return; // entretanto saiu da conta ou apagou tudo
        if (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) throw new IOException("sem espaço");
        Dados.escrever(f, o.toString());
    }

    static String extras(Context c, LocalDate dia) {
        return Dados.ler(ficheiro(c, dia), "");
    }

    static boolean recente(Context c, LocalDate dia) {
        return Dados.recente(ficheiro(c, dia), dia, "stress", "passos");
    }

    /** Vai buscar os extras de um dia que se abriu no ecrã. Devolve null se correu bem ou se já cá estavam, ou a explicação. */
    static String pedir(Context c, Rede rede, LocalDate dia) {
        if (recente(c, dia)) return null;
        if (pausa(c) != 0) return emPausa(c);
        try {
            lerDia(c, rede, dia);
            return null;
        } catch (IOException | GeneralSecurityException | RuntimeException erro) {
            return explicar(c, erro);
        }
    }

    private static String emPausa(Context c) {
        return "O Garmin está a limitar os pedidos desta parte. Volto a tentar às " + fimDaPausa(c) + ".";
    }

    private static String explicar(Context c, Exception erro) {
        if (!ligada(c)) return "O Garmin pediu para entrares outra vez na conta.";
        if (erro instanceof Rede.ErroHttp e) {
            if (e.codigo == 429 || e.codigo == 403) {
                Dados.opcoes(c).edit().putLong(PAUSA, System.currentTimeMillis() + HORAS_6).commit();
                return emPausa(c);
            }
            return "O Garmin respondeu com um erro (" + e.codigo + "). Tenta mais tarde.";
        }
        if (semRede(erro)) return "Sem ligação ao Garmin.";
        Registo.erro("extras", erro);
        return "Não consegui ler esta parte (" + erro.getClass().getSimpleName() + ").";
    }

    /** No fim de cada atualização: os extras da última semana e, uma vez por dia, a previsão de tempos. Se falhar, tudo o resto já está guardado. */
    static void atualizar(Context c, Rede rede, Consumer<String> progresso) {
        if (!ligada(c) || pausa(c) != 0) return;
        try {
            progresso.accept("A ler o stress e as fases do sono…");
            LocalDate hoje = LocalDate.now();
            for (int k = 0; k < 7; k++) if (!recente(c, hoje.minusDays(k))) lerDia(c, rede, hoje.minusDays(k));
            File f = new File(c.getFilesDir(), PREVISOES);
            if (hoje.toString().equals(Dados.objeto(f).optString("dia"))) return;
            int minha = agora();
            gravar(c, minha, f, J.obj("dia", hoje.toString(), "dias", com(c, rede, (e, nome) -> e.previsoes(hoje, nome))));
        } catch (IOException | GeneralSecurityException | RuntimeException erro) {
            android.util.Log.w("Treinos", "extras por ler: " + explicar(c, erro));
        }
    }
}
