package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.Ligne;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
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

import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.GROUPES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * IMP-6c, 2e revue (règle 6) : arrondis des montants imprimés confrontés à OMRAN (bdp.xml) sur yesRemsProd.
 * Chapitre : OMRAN imprime Totals.SumAllLevelsOnlyChilds(TotalHT) = Σ brute arrondie à l'affichage (22/00020
 * « Appartement 28 » : 3 082,33, Arpent 3 082,34). PU : .NET arrondit le milieu loin de zéro (24/00029 ligne 7,
 * PU 2 714,625 → 2 714,63), Arpent passe par DecimalFormat (HALF_EVEN) → 2 714,62.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotBordereauArrondiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureBordereauxEcriture b;

    private String jeton;
    private UUID projet;
    private UUID statut;
    private UUID categorie;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        jeton = FixtureProjetLots.jeton();
        parite.genresDeLot();
        b.tableVentilation();
        projet = lots.projet("PBA-" + jeton);
        statut = parite.statut(ENTREPRENEURS, "BDA-" + jeton);
        categorie = b.categorie("BCA-" + jeton);
        complet = decomptes.compte(projet, jeton + "A", DROIT_IMPRESSION);
    }

    private UUID lot(String code) {
        UUID lot = parite.lot(projet, code + "-" + jeton, ENTREPRENEURS, statut);
        b.defauts(lot, "0.2", categorie);
        return lot;
    }

    private String texte(UUID lot) throws Exception {
        decomptes.flush();
        MockHttpServletResponse r = executer(mockMvc,
                get("/api/projet/lots/{id}/impressions/{code}.pdf", lot, "bordereau").with(complet)).getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    @Test
    void totalChapitre_egalSommeBruteArrondie_commeOmranEtLePied() throws Exception {
        UUID lot = lot("LAR");
        UUID ch = b.groupe(GROUPES_DEFINITIF, lot, null, 1, "CH", false);
        for (int i = 1; i <= 3; i++) {
            b.ligne(LIGNES_DEFINITIF, new Ligne(lot, ch, i, "A" + i, "1", "1.004", categorie, false));
        }
        // Σ brute 3,012 → 3,01 (OMRAN et pied Arpent) ; Σ des lignes arrondies 1,00 × 3 → 3,00.
        assertThat(texte(lot)).contains("3,01").doesNotContain("3,00");
    }

    @Test
    void prixUnitaire_auMilieu_arrondiLoinDeZero_commeOmran() throws Exception {
        UUID lot = lot("LPU");
        b.ligne(LIGNES_DEFINITIF, new Ligne(lot, null, 1, "P1", "1", "2714.625", categorie, false));
        // Total HT de ligne (MontantsLot.arrondi, HALF_UP) = 2 714,63 ; le PU de la même ligne doit l'être aussi.
        assertThat(texte(lot)).contains("2714,63").doesNotContain("2714,62");
    }
}
