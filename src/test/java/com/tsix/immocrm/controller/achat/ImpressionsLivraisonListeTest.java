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
 * Impressions d'un bon de livraison : liste, droit à deux clés et contrat des routes —
 * FEATURE-imp4b-impression-livraisons.md « Tests d'acceptation » R1, R2 et décisions 2, 7.
 * Chaque refus porte un témoin 200 dans la même méthode (une route ou un état absent répond déjà 404).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLivraisonListeTest {

    private static final String LISTE = "/api/achat/documents/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_LIVRAISON = "Yes.Buy.Front.Delivery.DeliveryList.toolPrint";
    private static final String DROIT_SUIVI_LOTS = "Yes.Prj.Front.Market.MarketMonitoringList.toolPrint";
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
    private UUID bl;
    private UUID blLot;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("ILL");
        compte = compteDe("ILL", DROIT_LIVRAISON);
        bl = piece("-BL", FixtureAchat.BON_LIVRAISON, null);
        blLot = piece("-BLL", FixtureAchat.BON_LIVRAISON, fixture.lot("LOT-" + c.jeton(), c.projet()));
    }

    private UUID piece(String suffixe, String nature, UUID lot) {
        return fixture.piece(Piece.facture("26/" + c.jeton() + suffixe, LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), c.societe(), c.projet(), new BigDecimal("1200")).nature(nature).lot(lot));
    }

    /** Compte habilité au cadre, qui voit tous les BC ({@code WithNoRestriction}) et porte les droits donnés. */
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

    /** BL d'une société où le cadre n'habilite pas. */
    private UUID blInvisible() {
        UUID autreSociete = fixture.societe("SOCX-" + c.jeton());
        return fixture.piece(Piece.facture("26/" + c.jeton() + "-X", LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), autreSociete, fixture.projet("PX-" + c.jeton(), autreSociete),
                new BigDecimal("1200")).nature(FixtureAchat.BON_LIVRAISON));
    }

    // ------------------------------------------------------------------ R1 liste

    // R1 : BL sans lot, DeliveryList.toolPrint → les 2 états dans l'ordre du tableau, libellés OMRAN.
    @Test
    void r1_blSansLot_droitLivraison_deuxEtatsDansLOrdre() throws Exception {
        lister(bl, compte, ROLE).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)))
                .andExpect(jsonPath("$[*].libelle", contains("FICHE", "FICHE AVEC LIGNES GROUPEES")));
    }

    // R1 : BL avec lot, DeliveryList.toolPrint → 2 états aussi.
    @Test
    void r1_blAvecLot_droitLivraison_deuxEtats() throws Exception {
        lister(blLot, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
    }

    // R1 : BL visible sans aucun droit d'impression → 200 [] (jamais 403) ; témoin : 2 états pour le compte qui a le droit.
    @Test
    void r1_sansDroit_listeVide() throws Exception {
        AdmUser sansDroit = compteDe("ILLSD");

        lister(bl, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        lister(bl, sansDroit, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
        lister(blLot, sansDroit, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // R1 : Administrateur habilité sans ligne AdmRight → 2 états.
    @Test
    void r1_administrateur_deuxEtats() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "ILLADM", ADMINISTRATEUR);

        lister(bl, admin, ADMINISTRATEUR).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
    }

    // R1 + décision 2 : BL avec lot, seulement MarketMonitoringList.toolPrint → 2 états (deuxième clé).
    @Test
    void r1_blAvecLot_droitSuiviLotsSeul_deuxEtats() throws Exception {
        AdmUser suiviLots = compteDe("ILLML", DROIT_SUIVI_LOTS);

        lister(blLot, suiviLots, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
    }

    // R1 + décision 2 : BL sans lot, seulement MarketMonitoringList.toolPrint → [] ; témoin : le BL avec lot liste 2 états.
    @Test
    void r1_blSansLot_droitSuiviLotsSeul_listeVide() throws Exception {
        AdmUser suiviLots = compteDe("ILLMS", DROIT_SUIVI_LOTS);

        lister(blLot, suiviLots, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        lister(bl, suiviLots, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // R1 : droit du BC ou de la facture seul → [] sur le BL ; témoin : le BL liste pour le compte au droit de livraison.
    @Test
    void r1_droitCommandeOuFactureSeul_listeVide() throws Exception {
        AdmUser autresDroits = compteDe("ILLCF", DROIT_COMMANDE, DROIT_FACTURE);

        lister(bl, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        lister(bl, autresDroits, ROLE).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // R1 : BL hors périmètre → 404 ; témoin : le BL visible liste ses 2 états.
    @Test
    void r1_blHorsPerimetre_404() throws Exception {
        UUID invisible = blInvisible();

        lister(bl, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE)));
        String refuse = lister(invisible, compte, ROLE).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(refuse).doesNotContain(ROUTE_ABSENTE);
    }

    // R1 : BC (3 états IMP-4a) et facture (fiche, virement) inchangés pour un compte qui porte aussi le droit de livraison.
    @Test
    void r1_bonCommandeEtFacture_inchanges() throws Exception {
        AdmUser tous = compteDe("ILLT", DROIT_LIVRAISON, DROIT_COMMANDE, DROIT_FACTURE);
        UUID bc = piece("-BC", FixtureAchat.BON_COMMANDE, null);
        UUID facture = piece("-F", FixtureAchat.FACTURE, null);

        lister(bc, tous, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, GROUPEE, SUIVI)));
        lister(facture, tous, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, VIREMENT)));
    }

    // Décision 7 : BL multi-fournisseurs (gestion PrjMarketMultiSupplierDelivery, même DocType) → mêmes 2 états.
    // Le DocType DELIVRY seul décide : un BL sur lot sans autre marque suffit, testé par r1_blAvecLot_droitLivraison.

    // ------------------------------------------------------------------ R2 200 sur les 2 codes

    // R2 : (BL, fiche) → 200 application/pdf inline, « fiche-<code pièce>.pdf ».
    @Test
    void r2_blFiche_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(bl, FICHE, compte), FICHE + "-26-" + c.jeton() + "-BL.pdf");
    }

    // R2 : (BL, fiche-lignes-groupees) → 200 application/pdf inline.
    @Test
    void r2_blLignesGroupees_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(bl, GROUPEE, compte), GROUPEE + "-26-" + c.jeton() + "-BL.pdf");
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

    // R2 : 404 pièce d'abord — BL invisible, compte sans droit, code inconnu → 404 ; témoin 403 sur le BL visible.
    @Test
    void r2_blInvisible_404_avantCodeEtDroit() throws Exception {
        AdmUser sansDroit = compteDe("ILLRM");
        UUID invisible = blInvisible();

        MockHttpServletResponse temoin = imprimer(bl, FICHE, sansDroit);
        MockHttpServletResponse refuse = imprimer(invisible, FICHE, sansDroit);
        MockHttpServletResponse refuseCodeInconnu = imprimer(invisible, "inconnu", sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(refuseCodeInconnu.getStatus()).isEqualTo(404),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
    }

    // R2 : « suivi » (propre au BC) sur un BL → 404 ; témoin 200 « fiche » sur le même BL.
    @Test
    void r2_suiviSurBl_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(bl, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(bl, SUIVI, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : « virement » (propre à la facture) sur un BL → 404 ; témoin 200 « fiche-lignes-groupees ».
    @Test
    void r2_virementSurBl_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(bl, GROUPEE, compte);
        MockHttpServletResponse refuse = imprimer(bl, VIREMENT, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : code inconnu sur un BL → 404 ; témoin 200.
    @Test
    void r2_codeInconnuSurBl_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(bl, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(bl, "inconnu", compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : 404 code avant 403 droit — « suivi » sur un BL, compte sans droit → 404 ; témoin 403 « fiche ».
    @Test
    void r2_codeNonProposeSansDroit_404_avant403() throws Exception {
        AdmUser sansDroit = compteDe("ILLSC");

        MockHttpServletResponse temoin = imprimer(bl, FICHE, sansDroit);
        MockHttpServletResponse refuse = imprimer(bl, SUIVI, sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404));
    }

    // R2 : OrderList.toolPrint seul → 403 sans PDF sur les 2 états du BL ; témoin 200 « fiche » sur un BC.
    @Test
    void r2_droitCommandeSeul_403SurBl() throws Exception {
        AdmUser commandeSeule = compteDe("ILLC3", DROIT_COMMANDE);
        UUID bc = piece("-BC3", FixtureAchat.BON_COMMANDE, null);

        MockHttpServletResponse temoin = imprimer(bc, FICHE, commandeSeule);
        MockHttpServletResponse fiche = imprimer(bl, FICHE, commandeSeule);
        MockHttpServletResponse groupee = imprimer(bl, GROUPEE, commandeSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(fiche.getStatus()).isEqualTo(403),
                () -> assertThat(groupee.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(fiche.getContentAsByteArray())).isFalse());
    }

    // R2 : InvoiceList.toolPrint seul → 403 sur le BL ; témoin 200 « fiche » sur une facture.
    @Test
    void r2_droitFactureSeul_403SurBl() throws Exception {
        AdmUser factureSeule = compteDe("ILLF3", DROIT_FACTURE);
        UUID facture = piece("-F3", FixtureAchat.FACTURE, null);

        MockHttpServletResponse temoin = imprimer(facture, FICHE, factureSeule);
        MockHttpServletResponse refuse = imprimer(bl, FICHE, factureSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(403));
    }

    // R2 + décision 2 : MarketMonitoringList.toolPrint seul → 200 sur le BL avec lot, 403 sur le BL sans lot (même contrôle que la liste).
    @Test
    void r2_droitSuiviLotsSeul_200AvecLot_403SansLot() throws Exception {
        AdmUser suiviLots = compteDe("ILLM3", DROIT_SUIVI_LOTS);

        MockHttpServletResponse temoin = imprimer(blLot, FICHE, suiviLots);
        MockHttpServletResponse groupeeLot = imprimer(blLot, GROUPEE, suiviLots);
        MockHttpServletResponse refuse = imprimer(bl, FICHE, suiviLots);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(groupeeLot.getStatus()).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
    }

    // R2 : Administrateur habilité sans ligne AdmRight → 200 sur la fiche du BL.
    @Test
    void r2_administrateur_200() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "ILLAD", ADMINISTRATEUR);

        MockHttpServletResponse r = executer(mockMvc,
                get(IMPRESSION, bl, FICHE).with(connecte(admin, ADMINISTRATEUR))).getResponse();

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
    }
}
