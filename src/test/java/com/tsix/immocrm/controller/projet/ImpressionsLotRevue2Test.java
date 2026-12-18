package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.A_PAYER;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Revue 2 d'IMP-6a (FEATURE-imp6-impression-lots.md, « 6a — COMPARATIF : formules lues » et test d'acceptation 3) :
 * {@code QuantityLess = min(Exec − Prev, 0)} est imprimé tel quel, négatif. Fixture : L1 prévu 10 × 37, exécuté
 * 6 (D1) → quantité Moins −4,00 ; aucune autre valeur négative n'est imprimée (dépenses Moins en valeur absolue).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotRevue2Test {

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;

    private String jeton;
    private UUID lot;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        jeton = FixtureProjetLots.jeton();
        UUID projet = lots.projet("PR2-" + jeton);
        UUID fournisseur = lots.fournisseur("FR2-" + jeton);
        lot = lots.lot(projet, "LR2-" + jeton, fournisseur);
        complet = decomptes.compte(projet, jeton + "P", DROIT_IMPRESSION);
    }

    @Test
    void comparatif_quantiteMoins_imprimeeNegativeTelleQuelle() throws Exception {
        UUID l1 = decomptes.ligneMarche(lot, 1, "10", "37", "0");
        UUID d1 = lots.decompte(lot, "26/R1-" + jeton, 1,
                Map.of(TTC, new BigDecimal("100"), A_PAYER, new BigDecimal("100")));
        decomptes.ligne(d1, l1, 1, "6", "0", "37", "0");
        decomptes.flush();

        MockHttpServletResponse r = executer(mockMvc,
                get("/api/projet/lots/{id}/impressions/{code}.pdf", lot, "comparatif").with(complet)).getResponse();

        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(compact(textePdf(r.getContentAsByteArray()))).contains("222,00", "148,00", "-4,00");
    }
}
