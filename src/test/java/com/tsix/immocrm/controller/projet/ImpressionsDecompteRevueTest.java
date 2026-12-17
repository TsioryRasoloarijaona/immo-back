package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.fixtures.FixtureDecompteExtras;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import jakarta.persistence.EntityManager;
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
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Revue IMP-3 : exigences de R4 / décision 4 absentes du rendu (en-tête marché, avancement, lignes du résultat). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDecompteRevueTest {

    private static final String IMPRESSION = DECOMPTES + "/{id}/impressions/{code}.pdf";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureImpressionsDecompte fixture;
    @Autowired private FixtureDecompteExtras extras;
    @Autowired private FixtureProjetLots lots;
    @Autowired private EntityManager em;

    private Chantier c;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        c = fixture.chantier();
        complet = fixture.compte(c, "P", DROIT_IMPRESSION);
    }

    private String texte(String code) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, c.decompte(), code).with(complet)).getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    @Test
    void cumulGroupes_rappelMontantMarcheHT() throws Exception {
        assertThat(texte("cumul-groupes")).contains(compact("MONTANT MARCHE HT"));
    }

    @Test
    void fiche_enTeteMarcheHtTvaTtc() throws Exception {
        assertThat(texte("fiche")).contains(compact("MONTANT MARCHE HT"), compact("MONTANT MARCHE TTC"));
    }

    @Test
    void fiche_resultatDecompte_avancementDesTravauxEtTravauxDuMois() throws Exception {
        assertThat(texte("fiche")).contains(compact("Avancement des travaux"), compact("Travaux du mois"));
    }

    @Test
    void fiche_metreEtSituation_colonnesDuModele() throws Exception {
        assertThat(texte("fiche")).contains(compact("Qté Mois"), compact("Av. %"), compact("Cumul retenue de garantie"),
                compact("ENTREPRISE"), compact("CODE LOT"));
    }

    @Test
    void fiche_retenueForfaitaireEtTravauxSupplementaire() throws Exception {
        extras.retenue(c.decompte(), 1, "Forfait X", "300");
        extras.extra(c.decompte(), 1, "Extra X");
        assertThat(texte("fiche")).contains(compact("Retenues forfaitaires"), compact("Forfait X"),
                compact("Travaux supplémentaire"), compact("Extra X"), compact("% par rapport au marché"));
    }

    @Test
    void fiche_sansRetenueNiExtra_sectionsOmises() throws Exception {
        assertThat(texte("fiche")).doesNotContain(compact("Forfait X"), compact("% par rapport au marché"));
    }

    /** L3 : prévu 12 × 53 = 636, exécuté 10 × 53 = 530 → en moins 106,00, écart de quantité 2,00. */
    @Test
    void comparatif_enPlusEnMoins() throws Exception {
        assertThat(texte("comparatif")).contains(compact("En plus"), compact("En moins"), "106,00", "2,00");
    }

    @Test
    void fiche_etatDesPaiements_factureEtReglementBornesParLaDateDuDecompte() throws Exception {
        String code = compact(c.codeDecompte());
        int sansFacture = StringUtils.countOccurrencesOf(texte("fiche"), code);
        UUID facture = lots.facture(c.decompte(), "FA3-" + c.jeton(), new BigDecimal("500"));
        lots.reglement(facture, "RI3-" + c.jeton(), new BigDecimal("456.78"), null);
        String auPremierMars = texte("fiche");
        // Littéral '2026-05-01' lu en aaaa-jj-mm selon la langue de la session SQL Server : passer une LocalDateTime.
        em.createNativeQuery("UPDATE PrjWorkingOut SET DocDate = :date WHERE PKey = :id")
                .setParameter("date", LocalDateTime.of(2026, 5, 1, 0, 0)).setParameter("id", c.decompte()).executeUpdate();
        em.clear();
        String auPremierMai = texte("fiche");

        SoftAssertions.assertSoftly(s -> {
            s.assertThat(auPremierMars).as("facture et règlement postérieurs au décompte")
                    .doesNotContain("RI3-" + c.jeton(), "FA3-" + c.jeton());
            s.assertThat(auPremierMai).contains("RI3-" + c.jeton(), "FA3-" + c.jeton(), "456,78");
            s.assertThat(StringUtils.countOccurrencesOf(auPremierMai, code)).as("décompte facturé : sa facture seule")
                    .isEqualTo(sansFacture - 1);
        });
    }
}
