package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureAchat.Piece;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Revue IMP-4a : écarts au spec non couverts par les classes verrouillées. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsCommandeRevueTest {

    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_COMMANDE = "Yes.Buy.Front.Order.OrderList.toolPrint";
    private static final String ROLE = "Commercial";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("ICR");
        compte = fixture.compteHabilite(c, "ICR", ROLE, DROIT_COMMANDE, FixtureAchat.DROIT_BC_SANS_RESTRICTION);
    }

    private String texte(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(connecte(compte, ROLE))).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    // Spec état 2 : même en-tête que la FICHE moins « Etat », avec « Livraison », et Notes 2 sous les totaux.
    @Test
    void groupee_livraisonSansEtat_notes2() throws Exception {
        UUID bc = fixture.piece(Piece.facture("26/" + c.jeton() + "-G", LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), c.societe(), c.projet(), new BigDecimal("1200")).nature(FixtureAchat.BON_COMMANDE));
        fixture.montants(bc, "1000", "1200", "1187.35");
        fixture.ligne(bc, 1, "Beton " + c.jeton(), "M3", new BigDecimal("4"), new BigDecimal("250"), new BigDecimal("0.2"));
        fixture.poser(bc, "Notes2", "NoteDeuxRevue" + c.jeton());

        String texte = texte(bc, "fiche-lignes-groupees");

        assertThat(texte).contains(compact("Livraison"), compact("NoteDeuxRevue" + c.jeton()))
                .doesNotContain(compact("Etat"));
    }
}
