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
 * Impressions d'un bon de commande : liste et contrat des routes — FEATURE-imp4a-impression-commandes.md « Vérification » R1, R2.
 * Chaque refus porte un témoin 200 (une route ou un état absent répond déjà 404).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsCommandeListeTest {

    private static final String LISTE = "/api/achat/documents/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_COMMANDE = "Yes.Buy.Front.Order.OrderList.toolPrint";
    private static final String DROIT_FACTURE = "Yes.Stl.Front.Debit.InvoiceList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String ADMINISTRATEUR = "Administrateur";
    private static final String FICHE = "fiche";
    private static final String GROUPEE = "fiche-lignes-groupees";
    private static final String SUIVI = "suivi";
    private static final String VIREMENT = "virement";
    private static final String CODES = "$[*].code";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;
    private UUID bc;
    private UUID facture;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("IMC");
        compte = fixture.compteHabilite(c, "IMC", ROLE, DROIT_COMMANDE, DROIT_FACTURE,
                FixtureAchat.DROIT_BC_SANS_RESTRICTION);
        bc = piece("-BC", FixtureAchat.BON_COMMANDE);
        facture = piece("-F", FixtureAchat.FACTURE);
    }

    private UUID piece(String suffixe, String nature) {
        return fixture.piece(Piece.facture("26/" + c.jeton() + suffixe, LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), c.societe(), c.projet(), new BigDecimal("1200")).nature(nature));
    }

    /** Compte du cadre qui voit tous les BC ({@code WithNoRestriction}) et porte les droits donnés. */
    private AdmUser compteVoyantLesBc(String code, String... droits) {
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

    private String nomFichier(String code) {
        return code + "-26-" + c.jeton() + "-BC.pdf";
    }

    // ------------------------------------------------------------------ R1 liste

    // R1 : BC, compte avec OrderList.toolPrint → les 3 états dans l'ordre du menu (décision 5), libellés OMRAN.
    @Test
    void r1_bonCommandeAvecDroit_troisEtatsDansLOrdre() throws Exception {
        lister(bc, compte, ROLE).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE, SUIVI)))
                .andExpect(jsonPath("$[*].libelle",
                        contains("FICHE", "FICHE AVEC LIGNES GROUPEES", "SUIVI DU BON DE COMMANDE")));
    }

    // R1 : BC visible, compte sans OrderList.toolPrint (droit facture seul) → 200 [] (jamais 403) ; témoin : la facture liste.
    @Test
    void r1_bonCommandeSansDroit_listeVide() throws Exception {
        AdmUser factureSeule = compteVoyantLesBc("IMCFS", DROIT_FACTURE);

        lister(facture, factureSeule, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, VIREMENT)));
        lister(bc, factureSeule, ROLE).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    // R1 : Administrateur habilité, sans ligne AdmRight → les 3 états.
    @Test
    void r1_administrateur_troisEtats() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "IMCADM", ADMINISTRATEUR);

        lister(bc, admin, ADMINISTRATEUR).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE, SUIVI)));
    }

    // R1 : BC d'un autre déclencheur, compte restreint aux siens → 404 ; témoin : son propre BC liste les 3 états.
    @Test
    void r1_bonCommandeMasque_404() throws Exception {
        AdmUser restreint = fixture.compteHabilite(c, "IMCR", ROLE, DROIT_COMMANDE);
        AdmUser autre = fixture.compte("IMCO-" + c.jeton(), ROLE);
        UUID sien = piece("-BCS", FixtureAchat.BON_COMMANDE);
        fixture.poser(sien, "CfgTierTriggerId", restreint.getCfgEmployee().getId());
        UUID masque = piece("-BCM", FixtureAchat.BON_COMMANDE);
        fixture.poser(masque, "CfgTierTriggerId", autre.getCfgEmployee().getId());

        lister(sien, restreint, ROLE).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, GROUPEE, SUIVI)));
        String refuse = lister(masque, restreint, ROLE).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(refuse).doesNotContain(ROUTE_ABSENTE);
    }

    // R1 : facture inchangée → [fiche, virement], même pour un compte qui a aussi le droit des BC.
    @Test
    void r1_facture_toujoursFicheEtVirement() throws Exception {
        lister(facture, compte, ROLE).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, VIREMENT)));
    }

    // ------------------------------------------------------------------ R2 200 sur les 3 codes

    // R2 : (BC, fiche) → 200 application/pdf inline, « fiche-<code pièce>.pdf ».
    @Test
    void r2_bonCommandeFiche_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(bc, FICHE, compte), nomFichier(FICHE));
    }

    // R2 : (BC, fiche-lignes-groupees) → 200 application/pdf inline.
    @Test
    void r2_bonCommandeLignesGroupees_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(bc, GROUPEE, compte), nomFichier(GROUPEE));
    }

    // R2 : (BC, suivi) → 200 application/pdf inline.
    @Test
    void r2_bonCommandeSuivi_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(bc, SUIVI, compte), nomFichier(SUIVI));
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

    // R2 : 404 pièce d'abord — BC masqué, compte sans aucun droit d'impression → 404 (pas 403) ; témoin 403 sur son BC.
    @Test
    void r2_bonCommandeMasque_404_avantCodeEtDroit() throws Exception {
        AdmUser restreint = fixture.compteHabilite(c, "IMCRM", ROLE);
        AdmUser autre = fixture.compte("IMCP-" + c.jeton(), ROLE);
        UUID sien = piece("-BCT", FixtureAchat.BON_COMMANDE);
        fixture.poser(sien, "CfgTierTriggerId", restreint.getCfgEmployee().getId());
        UUID masque = piece("-BCN", FixtureAchat.BON_COMMANDE);
        fixture.poser(masque, "CfgTierTriggerId", autre.getCfgEmployee().getId());

        MockHttpServletResponse temoin = imprimer(sien, SUIVI, restreint);
        MockHttpServletResponse refuse = imprimer(masque, SUIVI, restreint);
        MockHttpServletResponse refuseCodeInconnu = imprimer(masque, "inconnu", restreint);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(refuseCodeInconnu.getStatus()).isEqualTo(404),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
    }

    // R2 : « virement » sur un BC → 404 ; témoin 200 « fiche » sur le même BC.
    @Test
    void r2_virementSurBonCommande_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(bc, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(bc, VIREMENT, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : « suivi » est propre au BC → 404 sur une facture ; témoin 200 « suivi » sur le BC.
    @Test
    void r2_suiviSurFacture_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(bc, SUIVI, compte);
        MockHttpServletResponse refuse = imprimer(facture, SUIVI, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : code inconnu sur un BC → 404 ; témoin 200.
    @Test
    void r2_codeInconnuSurBonCommande_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(bc, GROUPEE, compte);
        MockHttpServletResponse refuse = imprimer(bc, "inconnu", compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 (amendé IMP-4b : le BL a désormais une fiche) : « suivi » (propre au BC) sur un BL → 404 ; témoin 200 « fiche » sur le BC.
    @Test
    void r2_suiviSurBonLivraison_404() throws Exception {
        UUID bl = piece("-BL", FixtureAchat.BON_LIVRAISON);

        MockHttpServletResponse temoin = imprimer(bc, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(bl, SUIVI, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2 : 404 code avant 403 droit — « virement » sur un BC, compte sans OrderList.toolPrint → 404 ; témoin 403 « fiche ».
    @Test
    void r2_codeNonProposeSansDroit_404_avant403() throws Exception {
        AdmUser factureSeule = compteVoyantLesBc("IMCSC", DROIT_FACTURE);

        MockHttpServletResponse temoin = imprimer(bc, FICHE, factureSeule);
        MockHttpServletResponse refuse = imprimer(bc, VIREMENT, factureSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404));
    }

    // R2 : InvoiceList.toolPrint seul → 403 sans PDF sur les 3 états du BC ; témoin 200 « fiche » sur la facture.
    @Test
    void r2_droitFactureSeul_403SurLesTroisEtatsDuBc() throws Exception {
        AdmUser factureSeule = compteVoyantLesBc("IMCF3", DROIT_FACTURE);

        MockHttpServletResponse temoin = imprimer(facture, FICHE, factureSeule);
        MockHttpServletResponse fiche = imprimer(bc, FICHE, factureSeule);
        MockHttpServletResponse groupee = imprimer(bc, GROUPEE, factureSeule);
        MockHttpServletResponse suivi = imprimer(bc, SUIVI, factureSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(fiche.getStatus()).isEqualTo(403),
                () -> assertThat(groupee.getStatus()).isEqualTo(403),
                () -> assertThat(suivi.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(suivi.getContentAsByteArray())).isFalse());
    }

    // R2 : OrderList.toolPrint seul n'ouvre pas la facture (droit de sa liste) → 403 ; témoin 200 sur le BC.
    @Test
    void r2_droitCommandeSeul_403SurFacture() throws Exception {
        AdmUser commandeSeule = compteVoyantLesBc("IMCC3", DROIT_COMMANDE);

        MockHttpServletResponse temoin = imprimer(bc, FICHE, commandeSeule);
        MockHttpServletResponse refuse = imprimer(facture, FICHE, commandeSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(403));
    }

    // R2 : Administrateur habilité sans ligne AdmRight → 200 sur le suivi.
    @Test
    void r2_administrateur_200() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "IMCAD", ADMINISTRATEUR);

        MockHttpServletResponse r = executer(mockMvc,
                get(IMPRESSION, bc, SUIVI).with(connecte(admin, ADMINISTRATEUR))).getResponse();

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
    }
}
