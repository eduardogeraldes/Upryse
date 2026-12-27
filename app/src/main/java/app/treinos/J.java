package app.treinos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Atalhos para ler e escrever JSON sem rebentar quando falta um campo. */
final class J {
    private J() {}

    static JSONObject obj(Object... pares) {
        JSONObject o = new JSONObject();
        for (int i = 0; i < pares.length; i += 2) por(o, (String) pares[i], pares[i + 1]);
        return o;
    }

    /** Guarda o valor; se for null, não guarda nada. */
    static void por(JSONObject o, String chave, Object valor) {
        try {
            o.put(chave, valor);
        } catch (JSONException erro) {
            throw new IllegalArgumentException(erro);
        }
    }

    static Object campo(Object o, String caminho) {
        for (String parte : caminho.split("\\.")) {
            o = o instanceof JSONObject ? ((JSONObject) o).opt(parte) : null;
        }
        return o == JSONObject.NULL ? null : o;
    }

    static String texto(Object o, String caminho) {
        return campo(o, caminho) instanceof String s ? s : null;
    }

    /** O primeiro destes campos que seja um número, arredondado. */
    static Double num(Object o, int casas, String... caminhos) {
        for (String caminho : caminhos) {
            if (campo(o, caminho) instanceof Number n && Double.isFinite(n.doubleValue())) return arredondar(n.doubleValue(), casas);
        }
        return null;
    }

    static double ou0(Double v) {
        return v == null ? 0 : v;
    }

    static double arredondar(double v, int casas) {
        return new BigDecimal(v).setScale(casas, RoundingMode.HALF_EVEN).doubleValue();
    }

    /** Os objetos de uma lista, que pode vir sozinha ou dentro de um destes campos. */
    static List<JSONObject> lista(Object resposta, String... chaves) {
        if (resposta instanceof JSONObject o) {
            resposta = null;
            for (String c : chaves) {
                if (o.opt(c) instanceof JSONArray a) {
                    resposta = a;
                    break;
                }
            }
        }
        List<JSONObject> saida = new ArrayList<>();
        if (resposta instanceof JSONArray a) {
            for (int i = 0; i < a.length(); i++) if (a.opt(i) instanceof JSONObject o) saida.add(o);
        }
        return saida;
    }
}
