package app.treinos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Runs all the tests with "./gradlew test". Each one can also be run on its own and prints what failed. */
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

    @Test
    public void outrasMarcas() throws Exception {
        ProvaPulseira.main(new String[0]);
        assertEquals(0, ProvaPulseira.falhas);
        assertTrue(ProvaPulseira.certos > 0);
    }

    @Test
    public void linguas() throws Exception {
        ProvaLingua.main(new String[0]);
        assertEquals(0, ProvaLingua.falhas);
        assertTrue(ProvaLingua.certos > 0);
    }

    @Test
    public void treinosDaApp() throws Exception {
        ProvaMeus.main(new String[0]);
        assertEquals(0, ProvaMeus.falhas);
        assertTrue(ProvaMeus.certos > 0);
    }
}
