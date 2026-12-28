package app.treinos;

import android.app.Activity;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** What the app does with the health data. Android opens it from its own permission screen, and does not give the permissions to an app without it. */
public final class Privacidade extends Activity {
    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int margem = Math.round(24 * getResources().getDisplayMetrics().density);
        l.setPadding(margem, margem, margem, margem);
        texto(l, Lingua.t("O que a app faz com estes dados"), 24, R.color.texto);
        for (String t : new String[] {
                Lingua.t("Lê o sono, o coração, os passos, os treinos e o peso para te mostrar como recuperas e se estás pronto para treinar."),
                Lingua.t("Só lê. Nunca escreve nem apaga nada na Saúde Connect."),
                Lingua.t("Fica tudo neste telemóvel. Não é enviado a ninguém, nem a quem fez a app."),
                Lingua.t("Podes tirar a permissão quando quiseres, na Saúde Connect, e apagar tudo nas Definições da app.")}) texto(l, t, 17, R.color.texto2);
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(getColor(R.color.fundo));
        s.addView(l);
        setContentView(s);
    }

    private void texto(ViewGroup pai, String texto, int tamanho, int cor) {
        TextView t = new TextView(this);
        t.setText(texto);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, tamanho);
        t.setTextColor(getColor(cor));
        t.setPadding(0, 0, 0, Math.round(16 * getResources().getDisplayMetrics().density));
        pai.addView(t);
    }
}
