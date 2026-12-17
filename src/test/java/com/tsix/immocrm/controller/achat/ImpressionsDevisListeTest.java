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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Impressions d'un devis d'achat : liste, droit à deux clés et contrat des routes —
 * FEATURE-imp5a-impression-devis.md « Tests d'acceptation » R1, R2 et décision 3.
 * Chaque refus porte un témoin 200 dans la même méthode (un état absent répond déjà 404).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDevisListeTest {

    private static final String LISTE = "/api/achat/documents/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_DEVIS = "Yes.Buy.Front.Quote.QuoteList.toolPrint";
    private static final String DROIT_SUIVI_LOTS = "Yes.Prj.Front.Market.MarketMonitoringList.toolPrint";
    private static final String DROIT_LIVRAISON = "Yes.Buy.Front.Delivery.DeliveryList.toolPrint";
    private static final String DROIT_COMMANDE = "Yes.Buy.Front.Order.OrderList.toolPrint";
    private static final String DROIT_FACTURE = "Yes.Stl.Front.Debit.InvoiceList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String ADMINISTRATEUR = "Administrateur";
    private static final String FICHE = "fiche";
    private static final String GROUPEE = "fiche-lignes-groupees";
    private static final String SUIVI = "suivi";
    private static final String VIREMENT = "virement";
    private static final String CODES = "$[*].code";
    private static final String VIDE = "$";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;
    private UUID devis;
    private UUID devisLot;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("IDL");
        compte = compteDe("IDL", DROIT_DEVIS);
        devis = piece("-DV", FixtureAchat.DEVIS, null);
        devisLot = piece("-DVL", FixtureAchat.DEVIS, fixture.lot("LOT-" + c.jeton(), c.projet()));
    }

    private UUID piece(String suffixe, String nature, UUID lot) {
        return fixture.piece(Piece.facture("26/" + c.jeton() + suffixe, LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), c.societe(), c.projet(), new BigDecimal("1200")).nature(nature).lot(lot));
    }

    /** Compte habilité au cadre, qui voit toutes les pièces ({@code WithNoRestriction}) et porte les droits donnés. */
    private AdmUser compteDe(String code, String... droits) {
        AdmUser qui = fixture.compteHabilite(c, code, ROLE, droits);
        fixture.droitOmran(qui, FixtureAchat.DROIT_BC_SANS_RESTRICTION);
        return qui;
    }

    private ResultActions lister(UUID id, AdmUser qui, String role) throws Exception {
        return mockMvc.perform(get(LISTE, id).with(connecte(qui, role)));
    }

    private MockHttpServletResponse imprimer(UUID id, String code, AdmUser qui) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, code).with(connecte(qui, ROLE))).getResponse();
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    /** Devis d'une société où le cadre n'habilite pas. */
    private UUID devisInvisible() {
        UUID autreSociete = fixture.societe("SOCX-" + c.jeton());
        return fixture.piece(Piece.facture("26/" + c.jeton() + "-X", LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), autreSociete, fixture.projet("PX-" + c.jeton(), autreSociete),
                new BigDecimal("1200")).nature(FixtureAchat.DEVIS));
    }

    // ------------------------------------------------------------------ R1 liste

    // R1 : devis sans lot, QuoteList.toolPrint → les 2 états dans l'ordre du tableau, libellés OMRAN.
    @Test
    void r1_devisSansLot_droitDevis_deuxEtatsDansLOrdre() throws Exception {
        lister(devis, compte, ROLE).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)))
                .andExpect(jsonPath("$[*].libelle", contains("FICHE", "FICHE AVEC LIGNES GROUPEES")));
    }

    // R1 : devis avec lot, QuoteList.toolPrint → 2 états aussi.
    @Test
    void r1_devisAvecLot_droitDevis_deuxEtats() throws Exception {
        lister(devisLot, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
    }

    // R1 : devis visible sans aucun droit d'impression → 200 [] (jamais 403) ; témoin : 2 états pour le compte au droit.
    @Test
    void r1_sansDroit_listeVide() throws Exception {
        AdmUser sansDroit = compteDe("IDLSD");

        lister(devis, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        lister(devis, sansDroit, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
        lister(devisLot, sansDroit, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // R1 : Administrateur habilité sans ligne AdmRight → 2 états.
    @Test
    void r1_administrateur_deuxEtats() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "IDLADM", ADMINISTRATEUR);

        lister(devis, admin, ADMINISTRATEUR).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
    }

    // R1 : devis avec lot, seulement MarketMonitoringList.toolPrint → 2 états (deuxième clé, Quote.cs:FilterToolsByRights).
    @Test
    void r1_devisAvecLot_droitSuiviLotsSeul_deuxEtats() throws Exception {
        AdmUser suiviLots = compteDe("IDLML", DROIT_SUIVI_LOTS);

        lister(devisLot, suiviLots, ROLE).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
    }

    // R1 : devis sans lot, seulement MarketMonitoringList.toolPrint → [] ; témoin : le devis avec lot liste 2 états.
    @Test
    void r1_devisSansLot_droitSuiviLotsSeul_listeVide() throws Exception {
        AdmUser suiviLots = compteDe("IDLMS", DROIT_SUIVI_LOTS);

        lister(devisLot, suiviLots, ROLE).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        lister(devis, suiviLots, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // R1 : droits du BC, du BL ou de la facture seuls → [] sur le devis ; témoin : le devis liste pour le compte au droit devis.
    @Test
    void r1_droitsAutresNaturesSeuls_listeVide() throws Exception {
        AdmUser autresDroits = compteDe("IDLAN", DROIT_COMMANDE, DROIT_LIVRAISON, DROIT_FACTURE);

        lister(devis, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        lister(devis, autresDroits, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // R1 : devis hors périmètre → 404 ; témoin : le devis visible liste ses 2 états.
    @Test
    void r1_devisHorsPerimetre_404() throws Exception {
        UUID invisible = devisInvisible();

        lister(devis, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        String refuse = lister(invisible, compte, ROLE).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(refuse).doesNotContain(ROUTE_ABSENTE);
    }

    // R1 : BC (3), BL (2) et facture (2) inchangés pour un compte qui porte aussi le droit devis.
    @Test
    void r1_bonCommandeLivraisonFacture_inchanges() throws Exception {
        AdmUser tous = compteDe("IDLT", DROIT_DEVIS, DROIT_COMMANDE, DROIT_LIVRAISON, DROIT_FACTURE);
        UUID bc = piece("-BC", FixtureAchat.BON_COMMANDE, null);
        UUID bl = piece("-BL", FixtureAchat.BON_LIVRAISON, null);
        UUID facture = piece("-F", FixtureAchat.FACTURE, null);

        lister(bc, tous, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE, SUIVI)));
        lister(bl, tous, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        lister(facture, tous, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, VIREMENT)));
    }

    // ------------------------------------------------------------------ R2 200 sur les 2 codes

    // R2 : (devis, fiche) → 200 application/pdf inline, « fiche-<code pièce>.pdf ».
    @Test
    void r2_devisFiche_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(devis, FICHE, compte), FICHE + "-26-" + c.jeton() + "-DV.pdf");
    }

    // R2 : (devis, fiche-lignes-groupees) → 200 application/pdf inline.
    @Test
    void r2_devisLignesGroupees_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(devis, GROUPEE, compte), GROUPEE + "-26-" + c.jeton() + "-DV.pdf");
    }

    private static void verifierPdf(MockHttpServletResponse r, String nomFichier) throws Exception {
        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(r.getHeader("Content-Disposition")).startsWith("inline")
                        .contains("filename=\"" + nomFichier + "\""));
    }

    // ------------------------------------------------------------------ R2 ordre des refus

    // R2 : 404 pièce d'abord — devis invisible, compte sans droit, code inconnu → 404 ; témoin 403 sur le devis visible.
    @Test
    void r2_devisInvisible_404_avantCodeEtDroit() throws Exception {
        AdmUser sansDroit = compteDe("IDLRM");
        UUID invisible = devisInvisible();

        MockHttpServletResponse temoin = imprimer(devis, FICHE, sansDroit);
        MockHttpServletResponse refuse = imprimer(invisible, FICHE, sansDroit);
        MockHttpServletResponse refuseCodeInconnu = imprimer(invisible, "inconnu", sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(refuseCodeInconnu.getStatus()).isEqualTo(404),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
    }

    // R2 : « suivi » (propre au BC) sur un devis → 404 ; témoin 200 « fiche » sur le même devis.
    @Test
    void r2_suiviSurDevis_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(devis, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(devis, SUIVI, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : « virement » (propre à la facture) sur un devis → 404 ; témoin 200 « fiche-lignes-groupees ».
    @Test
    void r2_virementSurDevis_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(devis, GROUPEE, compte);
        MockHttpServletResponse refuse = imprimer(devis, VIREMENT, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : code inconnu sur un devis → 404 ; témoin 200.
    @Test
    void r2_codeInconnuSurDevis_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(devis, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(devis, "inconnu", compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : 404 code avant 403 droit — « suivi » sur un devis, compte sans droit → 404 ; témoin 403 « fiche ».
    @Test
    void r2_codeNonProposeSansDroit_404_avant403() throws Exception {
        AdmUser sansDroit = compteDe("IDLSC");

        MockHttpServletResponse temoin = imprimer(devis, FICHE, sansDroit);
        MockHttpServletResponse refuse = imprimer(devis, SUIVI, sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404));
    }

    // R2 : OrderList.toolPrint seul → 403 sans PDF sur les 2 états du devis ; témoin 200 « fiche » sur un BC.
    @Test
    void r2_droitCommandeSeul_403SurDevis() throws Exception {
        AdmUser commandeSeule = compteDe("IDLC3", DROIT_COMMANDE);
        UUID bc = piece("-BC3", FixtureAchat.BON_COMMANDE, null);

        MockHttpServletResponse temoin = imprimer(bc, FICHE, commandeSeule);
        MockHttpServletResponse fiche = imprimer(devis, FICHE, commandeSeule);
        MockHttpServletResponse groupee = imprimer(devis, GROUPEE, commandeSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(fiche.getStatus()).isEqualTo(403),
                () -> assertThat(groupee.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(fiche.getContentAsByteArray())).isFalse());
    }

    // R2 : DeliveryList.toolPrint seul → 403 sur le devis (même avec lot) ; témoin 200 « fiche » sur un BL.
    @Test
    void r2_droitLivraisonSeul_403SurDevis() throws Exception {
        AdmUser livraisonSeule = compteDe("IDLL3", DROIT_LIVRAISON);
        UUID bl = piece("-BL3", FixtureAchat.BON_LIVRAISON, null);

        MockHttpServletResponse temoin = imprimer(bl, FICHE, livraisonSeule);
        MockHttpServletResponse refuse = imprimer(devis, FICHE, livraisonSeule);
        MockHttpServletResponse refuseLot = imprimer(devisLot, GROUPEE, livraisonSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(403),
                () -> assertThat(refuseLot.getStatus()).isEqualTo(403));
    }

    // R2 : MarketMonitoringList.toolPrint seul → 200 sur le devis avec lot, 403 sur le devis sans lot (même contrôle que la liste).
    @Test
    void r2_droitSuiviLotsSeul_200AvecLot_403SansLot() throws Exception {
        AdmUser suiviLots = compteDe("IDLM3", DROIT_SUIVI_LOTS);

        MockHttpServletResponse temoin = imprimer(devisLot, FICHE, suiviLots);
        MockHttpServletResponse groupeeLot = imprimer(devisLot, GROUPEE, suiviLots);
        MockHttpServletResponse refuse = imprimer(devis, FICHE, suiviLots);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(groupeeLot.getStatus()).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
    }

    // R2 : Administrateur habilité sans ligne AdmRight → 200 sur la fiche du devis.
    @Test
    void r2_administrateur_200() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "IDLAD", ADMINISTRATEUR);

        MockHttpServletResponse r = executer(mockMvc,
                get(IMPRESSION, devis, FICHE).with(connecte(admin, ADMINISTRATEUR))).getResponse();

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
    }
}
