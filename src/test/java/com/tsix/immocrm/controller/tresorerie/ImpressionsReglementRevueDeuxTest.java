package com.tsix.immocrm.controller.tresorerie;

import com.tsix.immocrm.fixtures.FixtureTresorerie;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Cadre;
import com.tsix.immocrm.fixtures.FixtureTresorerie.Reglement;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.tsix.immocrm.controller.tresorerie.AppelsTresorerie.DECAISSEMENTS;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Seconde revue IMP-2 (règle 6) : visibilité des lignes dans les PDF et décaissement à Code NULL.
 * <pre>
 *   RM : 1 000, ligne 300 → FA (projet habilité, visible) + ligne 700 → FB (projet non habilité, masquée)
 * </pre>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsReglementRevueDeuxTest {

    private static final String IMPRESSION = DECAISSEMENTS + "/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = "Yes.Stl.Front.Debit.SettlementList.toolPrint";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureTresorerie fixture;
    @Autowired private EntityManager em;

    private String codeFa;
    private String codeFb;
    private UUID rm;
    private RequestPostProcessor restreint;

    @BeforeEach
    void setUp() {
        Cadre c = fixture.cadre("IRV");
        codeFa = c.code("-FA");
        codeFb = c.code("-FB");
        UUID fa = fixture.piece(codeFa, c.societe(), c.projet(), c.fournisseur(), c.fournisseurNom(), c.modulePrj(),
                "1000");
        UUID fb = fixture.piece(codeFb, c.societe(), c.projetNonHabilite(), c.fournisseur(), c.fournisseurNom(),
                c.modulePrj(), "1000");
        rm = fixture.reglement(Reglement.debit(c.code("-RM"), c, "1000"));
        fixture.ligne(rm, fa, "300");
        fixture.ligne(rm, fb, "700");
        restreint = connecte(fixture.compte(c, "IRVC", FixtureTresorerie.DROIT_DECAISSEMENTS, DROIT_IMPRESSION),
                FixtureTresorerie.ROLE);
    }

    private MockHttpServletResponse imprimer(String code) throws Exception {
        return executer(mockMvc, get(IMPRESSION, rm, code).with(restreint)).getResponse();
    }

    // Une ligne d'un projet non habilité ne doit apparaître dans aucun PDF (la fiche la masque).
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"fiche", "proposition"})
    void ligneHorsPerimetre_absenteDuPdf(String code) throws Exception {
        MockHttpServletResponse r = imprimer(code);

        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        String texte = compact(textePdf(r.getContentAsByteArray()));
        assertAll(
                () -> assertThat(texte).contains(compact(codeFa)),
                () -> assertThat(texte).doesNotContain(compact(codeFb)));
    }

    // StlSettlement.Code est nullable : un décaissement servi par la fiche doit s'imprimer (pas de 500).
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"fiche", "piece-reglement", "recu", "proposition"})
    void codeReglementNull_imprime200(String code) throws Exception {
        em.flush();
        em.createNativeQuery("UPDATE StlSettlement SET Code = NULL WHERE PKey = :id").setParameter("id", rm)
                .executeUpdate();
        em.clear();

        MockHttpServletResponse r = imprimer(code);

        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
    }
}
