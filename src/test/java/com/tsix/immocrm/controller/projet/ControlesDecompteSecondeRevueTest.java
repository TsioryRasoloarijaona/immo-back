package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureControlesDecompte.TABLE_BORDEREAU;
import static org.assertj.core.api.Assertions.assertThat;

/** Revue 2 des contrôles des décomptes (FEATURE-mcp-decomptes.md, lot A). */
class ControlesDecompteSecondeRevueTest extends SocleControlesDecompte {

    /** Marché à 0, 4 exécutés : tout est en dépassement, comme « Dépassement » de la liste (AvancementDecomptes). */
    @Test
    void depassementMarche_quantiteDuMarcheNulle_toutEstEnDepassement() throws Exception {
        controles.nombres(TABLE_BORDEREAU, c.bordereau(), "Quantity", "0");
        UUID d = controles.decompte(c, 1, "4", "0");

        Reponse r = seulCode(d, "DEPASSEMENT_MARCHE", A_VERIFIER);

        assertThat(r.nombre("$.anomalies[0].impactHT")).isEqualByComparingTo("4000");
    }
}
