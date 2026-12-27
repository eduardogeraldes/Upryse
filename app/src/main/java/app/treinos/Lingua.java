package app.treinos;

import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The app's two languages. The code carries the Portuguese sentences, and en.json, which the page also uses, has each one in English. */
final class Lingua {
    static final String PT = "pt", EN = "en";
    private static final String OPCAO = "lingua";
    private static final Pattern BURACO = Pattern.compile("\\{(\\d)\\}");
    private static volatile JSONObject ingles; // null while the app is in Portuguese

    private Lingua() {}

    static String atual() {
        return ingles == null ? PT : EN;
    }

    /** The sentence in the app's language, with the values in place of {0}, {1}… What comes after | only tells apart two uses of the same words. */
    static String t(String frase, Object... valores) {
        JSONObject en = ingles;
        String s = en == null ? null : en.optString(frase, null);
        if (s == null) s = frase.split("\\|")[0];
        if (valores.length == 0) return s;
        StringBuffer r = new StringBuffer();
        Matcher m = BURACO.matcher(s);
        while (m.find()) m.appendReplacement(r, Matcher.quoteReplacement(String.valueOf(valores[m.group(1).charAt(0) - '0'])));
        return m.appendTail(r).toString();
    }

    /** Marks a sentence to be translated only when it is shown. */
    static String n(String frase) {
        return frase;
    }

    /** A sentence to be stored: it is translated when it is read, because the language may change in the meantime. A list among the values is "a, b and c". */
    static JSONArray guardada(String frase, Object... valores) {
        JSONArray a = new JSONArray().put(frase);
        for (Object v : valores) a.put(v);
        return a;
    }

    /** Older versions of the app stored the sentence itself. */
    static String ler(Object o) {
        if (!(o instanceof JSONArray a)) return String.valueOf(o);
        Object[] v = new Object[Math.max(0, a.length() - 1)];
        for (int i = 0; i < v.length; i++) v[i] = a.opt(i + 1) instanceof JSONArray l ? juntar(l) : a.opt(i + 1);
        return t(a.optString(0), v);
    }

    private static String juntar(JSONArray l) {
        List<String> s = new ArrayList<>();
        for (int i = 0; i < l.length(); i++) s.add(t(l.optString(i)));
        int n = s.size();
        return n < 2 ? String.join("", s) : t("{0} e {1}", String.join(", ", s.subList(0, n - 1)), s.get(n - 1));
    }

    /** Every sentence in English, as text. */
    static String textos(Context c) {
        try (InputStream e = c.getAssets().open("en.json")) {
            return new String(Rede.ler(e), StandardCharsets.UTF_8);
        } catch (IOException erro) {
            Registo.erro("inglês por ler", erro);
            return "{}";
        }
    }

    static void usar(JSONObject en) {
        ingles = en;
    }

    private static void usar(Context c, String lingua) {
        try {
            usar(EN.equals(lingua) ? new JSONObject(textos(c)) : null);
        } catch (JSONException erro) {
            Registo.erro("inglês por ler", erro);
        }
    }

    /** Runs when the app starts. The first time, it settles on a language, which stays until the person changes it in the settings. */
    static void abrir(Context c) {
        String l = Dados.opcoes(c).getString(OPCAO, null);
        if (l == null) {
            l = jaTinha(c) || PT.equals(Locale.getDefault().getLanguage()) ? PT : EN;
            Dados.opcoes(c).edit().putString(OPCAO, l).apply();
        }
        usar(c, l);
    }

    /** Up to version 1.6 there was only Portuguese: someone who already used the app keeps it as it was. */
    private static boolean jaTinha(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return p.firstInstallTime != p.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException erro) {
            return false;
        }
    }

    static void mudar(Context c, String lingua) {
        String l = EN.equals(lingua) ? EN : PT;
        Dados.opcoes(c).edit().putString(OPCAO, l).commit();
        usar(c, l);
        // The names of the notifications in the Android settings, only for the ones that are already there.
        NotificationManager n = c.getSystemService(NotificationManager.class);
        if (n.getNotificationChannel(Trabalho.CANAL) != null) Trabalho.criarCanal(c);
        if (n.getNotificationChannel(Descanso.FIM) != null) Descanso.criarCanais(c);
        Widget.atualizar(c);
    }

    /** Deletes every option except this one. */
    static void esquecerOResto(Context c) {
        Dados.opcoes(c).edit().clear().putString(OPCAO, atual()).commit();
    }
}
