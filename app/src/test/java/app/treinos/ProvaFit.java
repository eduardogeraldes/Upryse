package app.treinos;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The reader of the watch's files, against files made here byte by byte. Runs on a computer. */
public class ProvaFit {
    static int certos, falhas;
    static final int T = 1_100_000_000; // watch seconds, since 31/12/1989
    static final long MS = (T + 631_065_600L) * 1000;
    // Field types: the type's number also says how many bytes it has.
    static final int U8 = 0x02, ENUM = 0x00, U16 = 0x84, U32 = 0x86, TEXTO = 0x07;

    static void ver(String nome, Object lido, Object certo) {
        if (String.valueOf(lido).equals(String.valueOf(certo))) certos++;
        else {
            falhas++;
            System.out.println("FALHA " + nome + ": " + lido + " em vez de " + certo);
        }
    }

    /** Writes a file the way the watch does. */
    static final class Escritor {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();
        final boolean grandePrimeiro;
        final int[][][] definicoes = new int[16][][];

        Escritor(boolean grandePrimeiro) {
            this.grandePrimeiro = grandePrimeiro;
        }

        void numero(long v, int bytes, boolean grande) {
            for (int i = 0; i < bytes; i++) b.write((int) (v >> 8 * (grande ? bytes - 1 - i : i)));
        }

        /** Each field is number, type and how many values it has. */
        Escritor definir(int local, int mensagem, int deOutros, int[]... campos) {
            b.write(0x40 | (deOutros > 0 ? 0x20 : 0) | local);
            b.write(0);
            b.write(grandePrimeiro ? 1 : 0);
            numero(mensagem, 2, grandePrimeiro);
            b.write(campos.length);
            for (int[] c : campos) {
                b.write(c[0]);
                b.write(tamanho(c[1]) * c[2]);
                b.write(c[1]);
            }
            if (deOutros > 0) {
                b.write(1);
                b.write(0);
                b.write(deOutros);
                b.write(0);
            }
            definicoes[local] = campos;
            return this;
        }

        static int tamanho(int tipo) {
            return tipo == U16 ? 2 : tipo == U32 ? 4 : 1;
        }

        Escritor dados(int marca, int local, long... valores) {
            b.write(marca);
            int i = 0;
            for (int[] c : definicoes[local]) for (int k = 0; k < c[2]; k++) numero(valores[i++], tamanho(c[1]), grandePrimeiro);
            return this;
        }

        Escritor outros(int n) {
            for (int i = 0; i < n; i++) b.write(0xAB);
            return this;
        }

        byte[] fim(int cabeca) {
            ByteArrayOutputStream corpo = new ByteArrayOutputStream(), f = new ByteArrayOutputStream();
            corpo.writeBytes(b.toByteArray());
            f.write(cabeca);
            f.write(0x20);
            f.write(0);
            f.write(0);
            for (int i = 0; i < 4; i++) f.write(corpo.size() >> 8 * i);
            f.writeBytes(".FIT".getBytes());
            for (int i = 12; i < cabeca; i++) f.write(0);
            f.writeBytes(corpo.toByteArray());
            f.write(0);
            f.write(0);
            return f.toByteArray();
        }
    }

    /** A workout with three sets and one rest; some values are missing on purpose. */
    static Escritor treino(boolean grande, int modalidade) {
        Escritor e = new Escritor(grande);
        e.definir(0, 0, 0, new int[] {0, ENUM, 1}, new int[] {8, TEXTO, 6}).dados(0, 0, 4, 'R', 'e', 'l', 'o', 'g', 0);
        e.definir(1, 20, 0, new int[] {253, U32, 1}, new int[] {3, U8, 1});
        e.dados(1, 1, T + 5, 90).dados(1, 1, T + 1, 80).dados(1, 1, T + 9, 255).dados(1, 1, T + 10, 0).dados(1, 1, T + 20, 120);
        e.definir(2, 225, 3, new int[] {254, U32, 1}, new int[] {0, U32, 1}, new int[] {3, U16, 1}, new int[] {5, U8, 1}, new int[] {6, U32, 1}, new int[] {7, U16, 3});
        e.dados(2, 2, T, 30_000, 10, 1, T + 40, 28, 0xFFFF, 0xFFFF).outros(3);
        e.dados(2, 2, T, 60_000, 0xFFFF, 0, T + 70, 0xFFFF, 0xFFFF, 0xFFFF).outros(3); // the rest does not count
        e.dados(2, 2, T, 25_500, 0xFFFF, 1, T + 130, 65534, 7, 0xFFFF).outros(3);
        e.dados(2, 2, T, 0xFFFFFFFFL, 8, 1, T + 200, 0, 0, 0).outros(3); // without a duration, it is no use
        return e.definir(3, 18, 0, new int[] {253, U32, 1}, new int[] {2, U32, 1}, new int[] {5, ENUM, 1}, new int[] {6, ENUM, 1}).dados(3, 3, T + 300, T, 10, modalidade);
    }

    static String ler(byte[] f) {
        try {
            Forca.Atividade a = Forca.lerFit(f);
            return a == null ? "não é de força" : a.inicio - MS + " " + Arrays.stream(a.fc).map(p -> p[0] - MS + "=" + p[1]).toList() + " " + a.series.stream().map(m -> m.inicio - MS + "+" + (m.fim - m.inicio) + "×" + m.reps + m.categorias).toList();
        } catch (IOException erro) {
            return erro.getMessage();
        }
    }

    public static void main(String[] args) throws Exception {
        String certo = "0 [1000=80, 5000=90, 20000=120] [40000+30000×10[28], 130000+25500×0[65534, 7]]";
        byte[] pequeno = treino(false, 20).fim(14), grande = treino(true, 20).fim(12);
        ver("bytes pequenos primeiro", ler(pequeno), certo);
        ver("bytes grandes primeiro, cabeçalho curto", ler(grande), certo);
        ver("outra modalidade", ler(treino(false, 1).fim(14)), "não é de força");

        // Several files in a row in a single one: the first workout counts, and the records are joined.
        ByteArrayOutputStream dois = new ByteArrayOutputStream();
        dois.writeBytes(new Escritor(false).definir(0, 0, 0, new int[] {0, ENUM, 1}).dados(0, 0, 4).fim(14));
        dois.writeBytes(grande);
        ver("dois ficheiros seguidos", ler(dois.toByteArray()), certo);

        // The short timestamp carries only the last 5 bits: the count goes past zero once.
        Escritor curto = new Escritor(false).definir(0, 20, 0, new int[] {253, U32, 1}, new int[] {3, U8, 1}).definir(1, 20, 0, new int[] {3, U8, 1});
        int base = T - T % 32 + 30;
        curto.dados(0, 0, base, 100).dados(0x80 | 1 << 5 | 31, 1, 101).dados(0x80 | 1 << 5 | 2, 1, 102).dados(0x80 | 1 << 5 | 2, 1, 103);
        List<String> l = new ArrayList<>();
        for (Fit.Mensagem m : Fit.ler(curto.fim(14), Fit.REGISTO)) l.add(m.um(Fit.INSTANTE) - base + "=" + m.um(3));
        ver("instantes abreviados", l, "[0=100, 1=101, 4=102, 4=103]");

        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try (ZipOutputStream s = new ZipOutputStream(z)) {
            s.putNextEntry(new ZipEntry("LEIA.txt"));
            s.write(1);
            s.putNextEntry(new ZipEntry("123_ACTIVITY.FIT"));
            s.write(pequeno);
        }
        ver("dentro de um zip", Forca.lerZip(z.toByteArray()).series.size(), 2);
        ver("zip sem ficheiro do relógio", Forca.lerZip(new byte[] {1, 2, 3}), null);

        ver("não é um ficheiro do relógio", ler("isto é texto e não um ficheiro".getBytes()), "não é um ficheiro do relógio");
        ver("vazio", ler(new byte[0]), "não é um ficheiro do relógio");
        ver("cortado", ler(Arrays.copyOf(pequeno, pequeno.length / 2)), "ficheiro do relógio incompleto");
        byte[] estragado = pequeno.clone();
        estragado[14] = 9; // data of a message that has not been defined yet
        ver("estragado", ler(estragado), "ficheiro do relógio estragado");
        int rebentou = 0;
        for (int i = 0; i < pequeno.length; i++) for (int v : new int[] {0, 1, 0x7F, 0x80, 0xFF}) {
            byte[] f = pequeno.clone();
            f[i] = (byte) v;
            try {
                Forca.lerFit(f);
            } catch (IOException erro) {
                // this is the only answer accepted for a broken file
            } catch (RuntimeException erro) {
                rebentou++;
            }
        }
        ver("nunca rebenta com um byte trocado", rebentou, 0);

        // The report that can be sent to someone carries nothing personal.
        String[][] enderecos = {
            {"https://connectapi.garmin.com/wellness-service/wellness/dailySleepData/fulano.tal?date=2026-12-26&nonSleepBufferMinutes=60", "connectapi.garmin.com/wellness-service/wellness/dailySleepData/(conta)"},
            {"https://connectapi.garmin.com/wellness-service/wellness/dailySummaryChart/fulano?date=2026-12-26", "connectapi.garmin.com/wellness-service/wellness/dailySummaryChart/(conta)"},
            {"https://connectapi.garmin.com/metrics-service/metrics/racepredictions/daily/f-u-l?fromCalendarDate=2026-01-01", "connectapi.garmin.com/metrics-service/metrics/racepredictions/daily/(conta)"},
            {"https://personal.connectapi.garmin.com/download-service/files/activity/21159045593", "personal.connectapi.garmin.com/download-service/files/activity/(número)"},
            {"https://personal.connectapi.garmin.com/hrv-service/hrv/daily/2026-12-01/2026-12-26", "personal.connectapi.garmin.com/hrv-service/hrv/daily/(dia)/(dia)"},
            {"https://sso.garmin.com/mobile/sso/pt-PT/sign-in?clientId=X&service=Y&ticket=ST-1#z", "sso.garmin.com/mobile/sso/pt-PT/sign-in"},
        };
        for (String[] e : enderecos) ver("endereço sem dados pessoais", Registo.endereco(e[0]), e[1]);
        Rede r = Registo.anotar((metodo, url, autorizacao) -> {
            if (url.endsWith("a")) throw new Rede.ErroHttp(404);
            return new byte[url.endsWith("b") ? 0 : 3000];
        });
        for (String u : new String[] {"a", "b", "c", "c"}) try {
            r.pedir("GET", "https://x.pt/" + u, "Bearer segredo");
        } catch (Rede.ErroHttp erro) {
            ver("o erro passa", erro.codigo, 404);
        }
        ver("o que fica anotado", Registo.texto().replaceAll("(?m)^\\S+ ", ""), "x.pt/a → erro 404\nx.pt/b → vazio\nx.pt/c → certo, 2 KB ×2\n");
        for (String v : new String[] {"96.0.4664.45", "74.0.3729.185", "9.1"}) ver("motor antigo " + v, MainActivity.motorAntigo(v), true);
        for (String v : new String[] {"97.0.4692.70", "143.0.7499.34", "", "teste", null}) ver("motor que serve " + v, MainActivity.motorAntigo(v), false);
        System.out.println(certos + " certos, " + falhas + " falhas");
    }
}
