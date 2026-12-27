package app.treinos;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lê os ficheiros do relógio. O formato FIT é uma lista de mensagens: uma definição diz que campos vêm a seguir e com que tamanho,
 * e as mensagens de dados trazem só os valores. Aqui só interessam os números inteiros sem sinal, que é o que a app usa.
 */
final class Fit {
    static final int SESSAO = 18, REGISTO = 20, SERIE = 225, INSTANTE = 253;
    private static final long INICIO = 631_065_600; // o relógio conta os segundos desde 31/12/1989
    private static final int[] BYTES = {1, 1, 1, 2, 2, 4, 4, 1, 4, 8, 1, 2, 4, 1, 8, 8, 8}; // de cada tipo de campo

    static final class Mensagem {
        final int tipo;
        private final Map<Integer, long[]> campos = new HashMap<>();

        Mensagem(int tipo) {
            this.tipo = tipo;
        }

        /** Os valores deste campo que estão mesmo preenchidos. */
        long[] todos(int campo) {
            return campos.getOrDefault(campo, new long[0]);
        }

        Long um(int campo) {
            long[] v = todos(campo);
            return v.length == 0 ? null : v[0];
        }

        /** Em milissegundos, como no resto da app. */
        Long instante(int campo) {
            Long s = um(campo);
            return s == null ? null : (s + INICIO) * 1000;
        }
    }

    private static final class Definicao {
        int tipo;
        boolean grandePrimeiro; // a ordem dos bytes de cada número
        int[][] campos; // número, tamanho e tipo
        int resto; // bytes dos campos inventados por outras apps
    }

    private final byte[] f;
    private int p;

    private Fit(byte[] f) {
        this.f = f;
    }

    /** As mensagens destes tipos, pela ordem em que estão no ficheiro. */
    static List<Mensagem> ler(byte[] ficheiro, Integer... tipos) throws IOException {
        List<Mensagem> l = new ArrayList<>();
        Fit x = new Fit(ficheiro);
        try {
            do x.parte(Arrays.asList(tipos), l); while (x.cabecalho()); // pode trazer vários ficheiros seguidos
        } catch (ArrayIndexOutOfBoundsException erro) {
            throw new IOException("ficheiro do relógio incompleto", erro);
        }
        return l;
    }

    private long numero(int onde, int bytes, boolean grandePrimeiro) {
        long v = 0;
        for (int i = 0; i < bytes; i++) v = v << 8 | f[onde + (grandePrimeiro ? i : bytes - 1 - i)] & 0xff;
        return v;
    }

    private boolean cabecalho() {
        return p + 12 <= f.length && (f[p] & 0xff) >= 12 && numero(p + 8, 4, true) == 0x2E464954; // ".FIT"
    }

    private void parte(List<Integer> tipos, List<Mensagem> saida) throws IOException {
        if (!cabecalho()) throw new IOException("não é um ficheiro do relógio");
        int cabeca = f[p] & 0xff;
        long acaba = p + cabeca + numero(p + 4, 4, false);
        if (acaba > f.length) throw new IOException("ficheiro do relógio incompleto");
        int fim = (int) acaba;
        p += cabeca;
        Definicao[] definicoes = new Definicao[16];
        long ultimo = 0;
        while (p < fim) {
            int c = f[p++] & 0xff;
            boolean curta = (c & 0x80) != 0; // traz só os últimos 5 bits do instante, na própria marca
            if (!curta && (c & 0x40) != 0) {
                definicoes[c & 15] = definicao((c & 0x20) != 0);
                continue;
            }
            Definicao d = definicoes[curta ? c >> 5 & 3 : c & 15];
            if (d == null) throw new IOException("ficheiro do relógio estragado");
            Mensagem m = new Mensagem(d.tipo);
            boolean interessa = tipos.contains(d.tipo);
            for (int[] q : d.campos) {
                if (!interessa && q[0] != INSTANTE) {
                    p += q[1];
                    continue;
                }
                int bytes = BYTES[q[2]];
                if (q[1] % bytes != 0) bytes = 1;
                long vazio = q[2] >= 10 && q[2] <= 12 || q[2] == 16 ? 0 : bytes == 8 ? -1 : (1L << 8 * bytes) - 1;
                long[] v = new long[q[1] / bytes];
                int n = 0;
                for (int i = 0; i < v.length; i++) {
                    long x = numero(p + i * bytes, bytes, d.grandePrimeiro);
                    if (x != vazio) v[n++] = x;
                }
                if (n > 0) m.campos.put(q[0], Arrays.copyOf(v, n));
                p += q[1];
            }
            p += d.resto;
            if (curta) m.campos.put(INSTANTE, new long[] {ultimo += (c & 31) - ultimo & 31});
            else if (m.um(INSTANTE) != null) ultimo = m.um(INSTANTE);
            if (interessa) saida.add(m);
        }
        p = fim + 2; // e os dois bytes de conferência
    }

    private Definicao definicao(boolean comOutros) {
        Definicao d = new Definicao();
        d.grandePrimeiro = f[p + 1] != 0;
        d.tipo = (int) numero(p + 2, 2, d.grandePrimeiro);
        d.campos = new int[f[p + 4] & 0xff][];
        p += 5;
        for (int i = 0; i < d.campos.length; i++, p += 3) d.campos[i] = new int[] {f[p] & 0xff, f[p + 1] & 0xff, Math.min(f[p + 2] & 31, BYTES.length - 1)};
        if (comOutros) for (int n = f[p++] & 0xff; n > 0; n--, p += 3) d.resto += f[p + 1] & 0xff;
        return d;
    }
}
