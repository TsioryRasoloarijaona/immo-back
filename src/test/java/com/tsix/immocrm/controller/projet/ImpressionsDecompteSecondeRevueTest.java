package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.Chantier;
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
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 2e revue IMP-3 : lignes du bordereau exécutées par un décompte précédent mais absentes du décompte imprimé
 * (65 / 751 décomptes en prod). PROC_PrjWorkingOutLineCumulated les garde (bloc LINE, QuantityOld = Σ précédents) ;
 * décision 10 : Total HT = cumul des décomptes du lot de numéro ≤ n.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDecompteSecondeRevueTest {

    private static final String IMPRESSION = DECOMPTES + "/{id}/impressions/{code}.pdf";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureImpressionsDecompte fixture;
    @Autowired private FixtureProjetLots lots;

    private RequestPostProcessor complet;
    private UUID second;

    /** Décompte n° 2 du même lot, sans ligne saisie : son cumul reste celui du n° 1 (1 310,00 HT). */
    @BeforeEach
    void setUp() {
        Chantier c = fixture.chantier();
        complet = fixture.compte(c, "P", DROIT_IMPRESSION);
        second = lots.decompte(c.lot(), "26/IM3B-" + c.jeton(), 2, Map.of(FixtureProjetLots.TTC, BigDecimal.ZERO,
                FixtureProjetLots.A_PAYER, BigDecimal.ZERO));
    }

    private String texte(String code) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, second, code).with(complet)).getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    @Test
    void cumulGroupes_lignesExecuteesAuxDecomptesPrecedents_comptees() throws Exception {
        assertThat(texte("cumul-groupes")).contains("780,00", "1310,00");
    }

    /** L3 : 10 × 53 exécutés au n° 1 → « Faites » 530,00 au n° 2. */
    @Test
    void comparatif_executeCumuleDesDecomptesPrecedents() throws Exception {
        assertThat(texte("comparatif")).contains("530,00");
    }
}
