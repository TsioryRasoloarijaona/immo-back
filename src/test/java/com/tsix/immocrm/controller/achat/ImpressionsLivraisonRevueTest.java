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
import java.time.LocalDate;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Revue 1re passe IMP-4b : conformité du récap TVA de la FICHE au modèle OMRAN (Base, TVA, Montant). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLivraisonRevueTest {

    private static final String DROIT_LIVRAISON = "Yes.Buy.Front.Delivery.DeliveryList.toolPrint";
    private static final String ROLE = "Commercial";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("ILR");
        compte = fixture.compteHabilite(c, "ILR", ROLE, DROIT_LIVRAISON);
    }

    @Test
    void ficheLivraison_recapTva_colonnesDansLOrdreOmranBaseTvaMontant() throws Exception {
        UUID bl = fixture.piece(Piece.facture("26/" + c.jeton() + "-BL", LocalDate.of(2026, 5, 10), c.fournisseur(),
                c.fournisseurNom(), c.societe(), c.projet(), new BigDecimal("1200")).nature(FixtureAchat.BON_LIVRAISON));
        fixture.ligne(bl, 1, "Beton " + c.jeton(), "M3", new BigDecimal("4"), new BigDecimal("100"), new BigDecimal("0.2"));

        MockHttpServletResponse r = executer(mockMvc,
                get("/api/achat/documents/{id}/impressions/{code}.pdf", bl, "fiche").with(connecte(compte, ROLE)))
                .getResponse();
        String texte = compact(textePdf(r.getContentAsByteArray()));

        assertThat(r.getStatus()).isEqualTo(200);
        // OMRAN (BuyDocumentVatLine) : Base | TVA | Montant, comme les autres fiches d'Arpent.
        assertThat(texte).contains(compact("Base TVA (%) Montant"));
    }
}
