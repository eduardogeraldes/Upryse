package app.treinos;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The connection to Health Connect, where the apps of the other brands (Samsung, Xiaomi, Amazfit, Fitbit...) leave their data. It has been part of Android since version 14.
 * This class only knows whether it is there and what the app may read, so it works on any phone; the reading is in Leitura.
 */
final class Saude {
    private static final String LIGADA = "saude", LER = "android.permission.health.READ_";
    /** What the app shows, and nothing else. */
    static final String[] PARTES = {"SLEEP", "HEART_RATE", "RESTING_HEART_RATE", "HEART_RATE_VARIABILITY", "STEPS", "EXERCISE", "DISTANCE", "ELEVATION_GAINED", "FLOORS_CLIMBED",
            "TOTAL_CALORIES_BURNED", "ACTIVE_CALORIES_BURNED", "WEIGHT", "VO2_MAX", "OXYGEN_SATURATION", "RESPIRATORY_RATE"};
    /** Reading further back than 30 days and reading with the app closed. Phones without the latest Android updates do not have these two. */
    static final String HISTORICO = "HEALTH_DATA_HISTORY", FUNDO = "HEALTH_DATA_IN_BACKGROUND";

    private static volatile int saidas; // how many times the person has left the app

    private Saude() {}

    static int saidas() {
        return saidas;
    }

    static void saiu() {
        saidas++;
    }

    /** Whether the app stopped being in front since then, even if it is back already. With permission to read while closed, that does not matter. */
    static boolean saiu(Context c, int desde) {
        return !podeLer(c) || saidas != desde && !pode(c, FUNDO);
    }

    static boolean existe(Context c) {
        return Build.VERSION.SDK_INT >= 34 && c.getSystemService(Context.HEALTHCONNECT_SERVICE) != null;
    }

    static boolean ligada(Context c) {
        return Dados.opcoes(c).getBoolean(LIGADA, false) && existe(c);
    }

    static void ligar(Context c) {
        Dados.opcoes(c).edit().putBoolean(LIGADA, true).commit();
    }

    /** The permission itself is taken back in the Android settings. What was already read is deleted by Dados.esquecerRelogio. */
    static void desligar(Context c) {
        Dados.opcoes(c).edit().remove(LIGADA).commit();
    }

    /** Android's screens where the person changes what this app may read, the best one first. Newer versions refuse to open the first one from an app; the second is the start of Health Connect. */
    static Intent[] ecras(Context c) {
        return new Intent[] {
                new Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").putExtra(Intent.EXTRA_PACKAGE_NAME, c.getPackageName()),
                new Intent("android.health.connect.action.HEALTH_HOME_SETTINGS"),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.getPackageName(), null))};
    }

    static String[] pedirFundo() {
        return new String[] {LER + FUNDO};
    }

    static String[] pedir() {
        List<String> l = new ArrayList<>();
        for (String p : PARTES) l.add(LER + p);
        l.add(LER + HISTORICO);
        l.add(LER + FUNDO);
        return l.toArray(new String[0]);
    }

    static boolean pode(Context c, String parte) {
        return c.checkSelfPermission(LER + parte) == PackageManager.PERMISSION_GRANTED;
    }

    static List<String> permitidas(Context c) {
        List<String> l = new ArrayList<>();
        for (String p : PARTES) if (pode(c, p)) l.add(p);
        return l;
    }

    /** Android refuses to read with the app closed, unless it has a permission just for that. */
    static boolean podeLer(Context c) {
        return ligada(c) && (pode(c, FUNDO) || aVista());
    }

    private static boolean aVista() {
        ActivityManager.RunningAppProcessInfo i = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(i);
        return i.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
    }

    private static boolean conhece(Context c, String parte) {
        try {
            c.getPackageManager().getPermissionInfo(LER + parte, 0);
            return true;
        } catch (PackageManager.NameNotFoundException erro) {
            return false;
        }
    }

    /** What the screen needs to know about this connection. */
    static JSONObject estado(Context c, JSONObject dados) {
        if (!existe(c)) return J.obj("existe", false, "ligada", false);
        JSONArray apps = new JSONArray(), guardadas = dados.optJSONArray("apps");
        for (int i = 0; guardadas != null && i < guardadas.length(); i++) {
            String nome = nome(c, guardadas.optString(i));
            if (nome != null) apps.put(nome);
        }
        return J.obj("existe", true, "ligada", ligada(c), "apps", apps, "fundo", conhece(c, FUNDO) ? (Object) pode(c, FUNDO) : null,
                "partes", J.obj("sono", pode(c, "SLEEP"), "fc", pode(c, "HEART_RATE"), "passos", pode(c, "STEPS"), "treinos", pode(c, "EXERCISE"), "peso", pode(c, "WEIGHT")));
    }

    /** What people call that app, or null if it is no longer on the phone. */
    private static String nome(Context c, String pacote) {
        PackageManager p = c.getPackageManager();
        try {
            return p.getApplicationLabel(p.getApplicationInfo(pacote, 0)).toString();
        } catch (PackageManager.NameNotFoundException erro) {
            return null;
        }
    }
}
