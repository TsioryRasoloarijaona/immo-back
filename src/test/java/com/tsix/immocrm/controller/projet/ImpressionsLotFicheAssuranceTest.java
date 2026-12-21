package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotFiche;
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
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Fiche lot, case « Confidentielle » des blocs d'assurance = {@code InsuranceXAmountEstimated} de la vue : quote-part
 * nulle → avenants + taux × (marché, dépassements et extras facturés). FEATURE-imp6-impression-lots.md, IMP-6b-2, revue 2.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotFicheAssuranceTest {

    private static final String DEC = "$.retenues.assuranceDecennale";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureLotFiche fiche;

    private UUID lot;
    private String jeton;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        jeton = FixtureProjetLots.jeton();
        fiche.entitesPiecesLot();
        UUID projet = lots.projet("PAS-" + jeton);
        lot = lots.lot(projet, "LAS-" + jeton, lots.fournisseur("FAS-" + jeton));
        complet = decomptes.compte(projet, jeton + "A", DROIT_IMPRESSION);
    }

    /**
     * Quote-part DEC 0, taux 2 % ; marché (devis retenu) 1 200 TTC ; décompte facturé dépassant le bordereau de 240 TTC
     * et portant un extra de 60 TTC (retenue sur travaux supplémentaires) ; avenant DEC 7 → 7 + 2 % × 1 500 = 37.
     */
    private void lotSansQuotePart() {
        fiche.devisRetenu(lot, "DAS-" + jeton, "1000", "1200");
        fiche.ligneEstimative(lot, "EAS-" + jeton, "8", "131.17");
        UUID ligne = decomptes.ligneMarche(lot, 1, "10", "100", "0.2");
        decomptes.poser("PrjMarket", lot, "InsuranceDECRatio", new BigDecimal("0.02"), "InsuranceDECAmount", BigDecimal.ZERO,
                "ApplyWithholdingTaxOnAdditionalWork", true);
        UUID d = lots.decompte(lot, "26/AS-" + jeton, 1, Map.of(TTC, new BigDecimal("1500")));
        decomptes.ligne(d, ligne, 1, "12", "0", "100", "0.2");
        decomptes.extra(d, "1", "50", "0.2");
        UUID facture = fiche.factureLot(lot, "FAS-" + jeton, "1250", "1500");
        decomptes.poser("PrjWorkingOut", d, "BuyDocumentId", facture.toString());
        UUID avenant = fiche.avenant(lot, "AAS-" + jeton, "100", "20", "120");
        decomptes.poser("PrjClause", avenant, "InsuranceDECAmount", new BigDecimal("7"));
        decomptes.flush();
    }

    private static String montant(BigDecimal valeur) {
        return valeur.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    @Test
    void quotePartNulle_confidentielleImprimee_sommeAvenantsMarcheDepassementsExtras() throws Exception {
        lotSansQuotePart();
        Reponse suivi = new AppelsProjet(mockMvc).lire(complet, AppelsProjet.LOTS + "/" + lot + "/suivi");
        BigDecimal tauxFoisEstimation = suivi.nombre(DEC + ".confidentielle");

        MockHttpServletResponse r = executer(mockMvc, get("/api/projet/lots/{id}/impressions/{code}.pdf", lot, "fiche")
                .with(complet)).getResponse();
        String texte = compact(textePdf(r.getContentAsByteArray()));

        assertAll(
                () -> assertThat(suivi.nombre(DEC + ".assuranceEstimee")).isEqualByComparingTo("37"),
                () -> assertThat(tauxFoisEstimation).as("fixture : taux × estimation non nul").isPositive(),
                () -> assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200),
                () -> assertThat(texte).contains("37,00").doesNotContain(montant(tauxFoisEstimation)));
    }
}
