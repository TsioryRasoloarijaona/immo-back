package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureBilansProjet;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsBilans.PROJETS;
import static com.tsix.immocrm.controller.projet.AppelsBilans.TTC;
import static com.tsix.immocrm.controller.projet.AppelsBilans.valeur;
import static com.tsix.immocrm.fixtures.FixtureBilansProjet.COUT_PREVISIONNEL;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Revue FEATURE-bilan-cout-total : dans PrjMarketMonitoringView, CostTotal* est calculé sur FF.* bruts (sans CancelRatio,
 * contrairement aux Estimated*) et PrjBalanceSheetView ne le multiplie que par VentilationRate.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BilansCoutTotalAnnuleRevueTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureBilansProjet f;

    private AppelsBilans appels;

    @BeforeEach
    void setUp() {
        appels = new AppelsBilans(mockMvc);
        f.preparer();
    }

    /** Lot annulé (terminé, CancelRatio 400 / 1000 = 0,4), facture 400 HT : CostTotal OMRAN = 400 HT / 480 TTC, pas × 0,4. */
    @Test
    void lotAnnule_coutPrevisionnel_egalFactures_sansCancelRatio() throws Exception {
        UUID p = f.projet("RCA", false);
        UUID categorie = f.categorie("Bilan revue annule", null, 1);
        UUID lot = f.lotTermine("RA", p, true);
        f.ventiler(lot, categorie, "1");
        f.ligneDefinitive(lot, "RA1", "2", "500");
        f.decompte(lot, "DRA", "400");
        f.piece(lot, p, "FRA", FixtureAchat.FACTURE, "480", LocalDate.of(2026, 4, 1), null);

        Reponse ht = lire(p);
        Reponse ttc = lire(p, TTC, "true");

        SoftAssertions s = new SoftAssertions();
        s.assertThat(valeur(ht, categorie, COUT_PREVISIONNEL)).as("HT").isCloseTo(new BigDecimal("400"), within(new BigDecimal("0.01")));
        s.assertThat(valeur(ttc, categorie, COUT_PREVISIONNEL)).as("TTC").isCloseTo(new BigDecimal("480"), within(new BigDecimal("0.01")));
        s.assertAll();
    }

    private Reponse lire(UUID p, String... autres) throws Exception {
        String[] params = new String[autres.length + 2];
        params[0] = PROJETS;
        params[1] = p.toString();
        System.arraycopy(autres, 0, params, 2, autres.length);
        Reponse r = appels.lire(connecte(f.compte("rca." + UUID.randomUUID().toString().substring(0, 6), true, p), "Commercial"),
                params);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }
}
