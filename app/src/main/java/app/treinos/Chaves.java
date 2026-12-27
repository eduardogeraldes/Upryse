package app.treinos;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores the keys encrypted. The key that decrypts them stays in the Android Keystore and never leaves the phone. */
final class Chaves {
    static final String GARMIN = "garmin", LYFTA = "lyfta", ACESSO = "acesso", CONTA = "conta";
    private static final String COFRE = "AndroidKeyStore", NOME = "treinos", CIFRA = "AES/GCM/NoPadding";

    private Chaves() {}

    private static SharedPreferences ficheiro(Context c) {
        return c.getSharedPreferences("chaves", Context.MODE_PRIVATE);
    }

    private static synchronized SecretKey segredo() throws GeneralSecurityException {
        try {
            KeyStore k = KeyStore.getInstance(COFRE);
            k.load(null);
            if (k.getKey(NOME, null) instanceof SecretKey s) return s;
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, COFRE);
            g.init(new KeyGenParameterSpec.Builder(NOME, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            return g.generateKey();
        } catch (java.io.IOException erro) {
            throw new GeneralSecurityException(erro);
        }
    }

    static void guardar(Context c, String nome, String valor) throws GeneralSecurityException {
        Cipher cifra = Cipher.getInstance(CIFRA);
        cifra.init(Cipher.ENCRYPT_MODE, segredo());
        byte[] iv = cifra.getIV(), texto = cifra.doFinal(valor.getBytes(StandardCharsets.UTF_8));
        byte[] tudo = Arrays.copyOf(iv, iv.length + texto.length);
        System.arraycopy(texto, 0, tudo, iv.length, texto.length);
        ficheiro(c).edit().putString(nome, iv.length + ":" + Base64.encodeToString(tudo, Base64.NO_WRAP)).commit();
    }

    /** Returns null if there is none or if it can no longer be decrypted. */
    static String ler(Context c, String nome) {
        String guardado = ficheiro(c).getString(nome, null);
        if (guardado == null) return null;
        try {
            int n = Integer.parseInt(guardado.substring(0, guardado.indexOf(':')));
            byte[] tudo = Base64.decode(guardado.substring(guardado.indexOf(':') + 1), Base64.NO_WRAP);
            Cipher cifra = Cipher.getInstance(CIFRA);
            cifra.init(Cipher.DECRYPT_MODE, segredo(), new GCMParameterSpec(128, tudo, 0, n));
            return new String(cifra.doFinal(tudo, n, tudo.length - n), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | RuntimeException erro) {
            return null;
        }
    }

    static boolean existe(Context c, String nome) {
        return ficheiro(c).contains(nome);
    }

    static void apagar(Context c, String nome) {
        ficheiro(c).edit().remove(nome).commit();
    }
}
