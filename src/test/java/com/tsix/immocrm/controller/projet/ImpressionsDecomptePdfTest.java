package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.Chantier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Rendus des impressions d'un décompte — FEATURE-imp3-impression-decomptes.md R4 (« Vérification »), décision 1.
 * Texte du PDF comparé sans blancs ({@code compact}). Données : {@link FixtureImpressionsDecompte} (lignes 370 / 410 / 530,
 * chapitres G2 ⊂ G1, L3 sans chapitre prévue 636, à payer 987,65, décompte n° 1 du 01/03/2026).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDecomptePdfTest {

    private static final String IMPRESSION = DECOMPTES + "/{id}/impressions/{code}.pdf";
    private static final String FICHE = "fiche";
    private static final String CUMUL_GROUPES = "cumul-groupes";
    private static final String COMPARATIF = "comparatif";
    private static final String EDITE_LE = compact("Edité le");
    private static final String TITRE_PROVISOIRE = compact("DECOMPTE PROVISOIRE N° 1 DU 01/03/2026");

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureImpressionsDecompte fixture;
    @Autowired private FixtureDecomptes decomptes;

    private Chantier c;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        c = fixture.chantier();
        complet = fixture.compte(c, "P", DROIT_IMPRESSION);
    }

    private String texte(String code) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, c.decompte(), code).with(complet)).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    // R4.1 fiche : titre T provisoire, « Situation des travaux », une ligne et son Total HT (Ligne 1 : 10 × 37),
    // « Résultat du décompte », « Montant à payer » = AmountToPay, « Etat des paiements des décomptes », pied « Edité le ».
    @Test
    void r4_1_fiche_titre_situation_ligne_resultat_montantAPayer_etatPaiements_editeLe() throws Exception {
        String texte = texte(FICHE);

        assertThat(texte).contains(TITRE_PROVISOIRE, compact("Situation des travaux"), compact("Ligne 1"), "370,00",
                compact("Résultat du décompte"), compact("Montant à payer"), "987,65",
                compact("Etat des paiements des décomptes"), EDITE_LE);
    }

    // R4.2 cumul-groupes : « CUMUL HT PAR GROUPE » ; G1 = 370 (G2, 2e niveau) + 410 = 780,00 ; racine du lot =
    // 780 + 530 (L3 sans chapitre, rattachée à la racine, décision 1) = 1 310,00 ; pied « Edité le ».
    @Test
    void r4_2_cumulGroupes_titre_sommeDesDescendants_ligneSansChapitreSousLaRacine() throws Exception {
        String texte = texte(CUMUL_GROUPES);

        assertThat(texte).contains(compact("CUMUL HT PAR GROUPE"), TITRE_PROVISOIRE, compact("Chapitre gros oeuvre"),
                compact("Chapitre fondations"), "780,00", "1310,00", EDITE_LE);
    }

    // R4 titre T : FinalWorkingOut → « DECOMPTE N° 1 et dernier DU 01/03/2026 », sans « PROVISOIRE ».
    @Test
    void r4_titre_decompteFinal_etDernier_sansProvisoire() throws Exception {
        decomptes.poser("PrjWorkingOut", c.decompte(), "FinalWorkingOut", Boolean.TRUE);

        String texte = texte(CUMUL_GROUPES);

        assertThat(texte).contains(compact("DECOMPTE N° 1 et dernier DU 01/03/2026")).doesNotContain("PROVISOIRE");
    }

    // R4.3 comparatif : « Sous total chapitre », section « Sans chapitre » pour L3 (décision 1), dépense prévue de L3
    // sans devis retenu = ligne du marché 12 × 53 × (1 + 0) = 636,00 ; pied « Edité le ».
    @Test
    void r4_3_comparatif_sousTotalChapitre_sansChapitre_depensePrevue() throws Exception {
        String texte = texte(COMPARATIF);

        assertThat(texte).contains(TITRE_PROVISOIRE, compact("Sous total chapitre"), compact("Sans chapitre"), "636,00",
                EDITE_LE);
    }
}
