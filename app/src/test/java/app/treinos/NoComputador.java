package app.treinos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Corre as provas todas com «./gradlew test». Cada uma também se pode correr sozinha e escreve o que falhou. */
public class NoComputador {
    @Test
    public void ficheirosDoRelogio() throws Exception {
        ProvaFit.main(new String[0]);
        assertEquals(0, ProvaFit.falhas);
        assertTrue(ProvaFit.certos > 0);
    }

    @Test
    public void contaGarmin() throws Exception {
        ProvaExtras.main(new String[0]);
        assertEquals(0, ProvaExtras.falhas);
        assertTrue(ProvaExtras.certos > 0);
    }

    @Test
    public void contas() throws Exception {
        ProvaContas.main(new String[0]);
        assertEquals(0, ProvaContas.falhas);
        assertTrue(ProvaContas.certos > 0);
    }
}
