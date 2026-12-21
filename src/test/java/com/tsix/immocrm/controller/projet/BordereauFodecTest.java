package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.Ligne;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.tsix.immocrm.controller.projet.BordereauxEcritureSupport.DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * FEATURE-ld2-bordereau-fodec.md R1 : total HT de ligne = PU HT × (1 + FODEC) × quantité, à l'écran et au PDF.
 * Ligne qté 10, PU 100, TVA 20 %, FODEC 0,01 → 1 010 / 202 / 1 212 ; jumeau sans FODEC → 1 000 / 200 / 1 200.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BordereauFodecTest {

    private static final String TOTAL_HT_LIGNE = "$.lignes[0].totalHT";
    private static final String TOTAL_HT = "$.totaux.totalHT";
    private static final String TOTAL_TVA = "$.totaux.totalTVA";
    private static final String TOTAL_TTC = "$.totaux.totalTTC";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureBordereauxEcriture b;

    private BordereauxEcritureSupport appels;
    private String jeton;
    private UUID projet;
    private UUID statut;
    private UUID categorie;
    private RequestPostProcessor admin;
    private RequestPostProcessor imprimeur;

    @BeforeEach
    void setUp() {
        appels = new BordereauxEcritureSupport(mockMvc);
        jeton = FixtureProjetLots.jeton();
        parite.genresDeLot();
        b.tableVentilation();
        projet = lots.projet("PBF-" + jeton);
        statut = parite.statut(ENTREPRENEURS, "BDF-" + jeton);
        categorie = b.categorie("BCF-" + jeton);
        admin = connecte(parite.administrateur("lot.bf." + jeton, projet), "Administrateur");
        imprimeur = decomptes.compte(projet, jeton + "F", DROIT_IMPRESSION);
    }

    /** Lot à une ligne définitive F1 : qté 10, PU HT 100, TVA 20 % ; FODEC {@code fodec} (ratio) si non nul. */
    private UUID lot(String code, String fodec) {
        UUID lot = parite.lot(projet, code + "-" + jeton, ENTREPRENEURS, statut);
        b.defauts(lot, "0.2", categorie);
        UUID ligne = b.ligne(LIGNES_DEFINITIF, new Ligne(lot, null, 1, "F1", "10", "100", categorie, false));
        if (fodec != null) {
            b.fodec(LIGNES_DEFINITIF, ligne, fodec);
        }
        return lot;
    }

    private String textePdfBordereau(UUID lot) throws Exception {
        decomptes.flush();
        MockHttpServletResponse r = executer(mockMvc,
                get("/api/projet/lots/{id}/impressions/{code}.pdf", lot, "bordereau").with(imprimeur)).getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    private void verifierEcran(UUID lot, String ht, String tva, String ttc) throws Exception {
        Reponse r = appels.lire(admin, lot, DEFINITIF);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        SoftAssertions.assertSoftly(s -> {
            s.assertThat(r.nombre(TOTAL_HT_LIGNE)).isEqualByComparingTo(ht);
            s.assertThat(r.nombre(TOTAL_HT)).isEqualByComparingTo(ht);
            s.assertThat(r.nombre(TOTAL_TVA)).isEqualByComparingTo(tva);
            s.assertThat(r.nombre(TOTAL_TTC)).isEqualByComparingTo(ttc);
        });
    }

    // R1 : écran GET /lots/{id}/bordereau, FODEC 1 % compris dans le total HT de ligne et le pied.
    @Test
    void r1_ecran_totalHtLigneEtPied_incluentLeFodec() throws Exception {
        verifierEcran(lot("LF1", "0.01"), "1010", "202", "1212");
    }

    // R1 : PDF « bordereau », mêmes montants que l'écran.
    @Test
    void r1_pdf_totalHtLigneEtPied_incluentLeFodec() throws Exception {
        String texte = textePdfBordereau(lot("LF2", "0.01"));

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(texte).contains("1010,00");
            s.assertThat(texte).contains("202,00");
            s.assertThat(texte).contains("1212,00");
        });
    }

    // R1 : jumeau sans FODEC, montants inchangés (écran).
    @Test
    void r1_ecran_sansFodec_montantsInchanges() throws Exception {
        verifierEcran(lot("LF3", null), "1000", "200", "1200");
    }

    // R1 : jumeau sans FODEC, montants inchangés (PDF).
    @Test
    void r1_pdf_sansFodec_montantsInchanges() throws Exception {
        String texte = textePdfBordereau(lot("LF4", null));

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(texte).contains("1000,00");
            s.assertThat(texte).contains("200,00");
            s.assertThat(texte).contains("1200,00");
        });
    }
}
