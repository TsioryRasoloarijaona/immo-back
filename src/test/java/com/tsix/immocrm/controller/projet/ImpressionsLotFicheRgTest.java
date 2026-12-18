package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotFiche;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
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
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Fiche lot, bloc « Retenue de garantie » : sous « Factures », la RG retenue sur les factures, pas la RG prévue. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotFicheRgTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureLotFiche fiche;

    @Test
    void factures_rgRetenueSurFactures_etNonRgPrevue() throws Exception {
        String jeton = FixtureProjetLots.jeton();
        fiche.entitesPiecesLot();
        UUID projet = lots.projet("PRG-" + jeton);
        UUID lot = lots.lot(projet, "LRG-" + jeton, lots.fournisseur("FRG-" + jeton));
        RequestPostProcessor compte = decomptes.compte(projet, jeton + "P", DROIT_IMPRESSION);
        decomptes.ligneMarche(lot, 1, "10", "123.45", "0.2");
        fiche.devisRetenu(lot, "DV-" + jeton, "1200", "1440");
        UUID facture = fiche.factureLot(lot, "FRG-" + jeton, "740.7", "888.84");
        decomptes.poser("BuyDocument", facture, "WarrantyAmount", new BigDecimal("33.33"));
        decomptes.poser("PrjMarket", lot, "WarrantyRatio", new BigDecimal("0.05"));
        decomptes.flush();

        Reponse suivi = new AppelsProjet(mockMvc).lire(compte, AppelsProjet.LOTS + "/" + lot + "/suivi");
        MockHttpServletResponse pdf = executer(mockMvc,
                get("/api/projet/lots/{id}/impressions/{code}.pdf", lot, "fiche").with(compte)).getResponse();
        assertThat(pdf.getStatus()).as(pdf.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        String texte = compact(textePdf(pdf.getContentAsByteArray()));

        assertAll(
                () -> assertThat(suivi.nombre("$.retenueGarantie.retenueFactures")).isEqualByComparingTo("33.33"),
                () -> assertThat(suivi.nombre("$.retenueGarantie.retenueAvenantsFactures")).isEqualByComparingTo("0"),
                () -> assertThat(suivi.nombre("$.retenueGarantie.factures")).isEqualByComparingTo("72"),
                () -> assertThat(texte).contains("Factures33,33").doesNotContain("Factures72,00")
                        .contains(compact("Gestionnaire du compte prorata")));
    }
}
