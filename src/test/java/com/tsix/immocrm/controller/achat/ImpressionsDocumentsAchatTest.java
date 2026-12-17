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
 * Liste des impressions d'une pièce d'achat et impression par code — FEATURE-imp1-impression-factures.md R1, R2.
 * Chaque refus porte un témoin 200 : une route absente répond déjà 404 (« No static resource »).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDocumentsAchatTest {

    private static final String LISTE = "/api/achat/documents/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_FACTURE = "Yes.Stl.Front.Debit.InvoiceList.toolPrint";
    private static final String DROIT_AVOIR = "Yes.Stl.Front.Debit.RefundList.toolPrint";
    private static final String DROIT_A_PAYER = "Yes.Stl.Front.Debit.DocumentToPayList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String ADMINISTRATEUR = "Administrateur";
    private static final String FICHE = "fiche";
    private static final String VIREMENT = "virement";
    private static final String CODES = "$[*].code";
    private static final String LIBELLES = "$[*].libelle";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;
    private UUID facture;
    private UUID avoir;
    private UUID aPayer;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("IMP");
        compte = fixture.compteHabilite(c, "IMP", ROLE, DROIT_FACTURE, DROIT_AVOIR, DROIT_A_PAYER);
        facture = piece("-F", FixtureAchat.FACTURE);
        avoir = piece("-AV", FixtureAchat.AVOIR);
        aPayer = piece("-AP", FixtureAchat.DOCUMENT_A_REGLER);
    }

    private UUID piece(String suffixe, String nature) {
        return fixture.piece(Piece.facture("26/" + c.jeton() + suffixe, LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), c.societe(), c.projet(), new BigDecimal("1200")).nature(nature));
    }

    private ResultActions lister(UUID id, AdmUser qui, String role) throws Exception {
        return mockMvc.perform(get(LISTE, id).with(connecte(qui, role)));
    }

    private ResultActions lister(UUID id, AdmUser qui) throws Exception {
        return lister(id, qui, ROLE);
    }

    private MockHttpServletResponse imprimer(UUID id, String code, AdmUser qui) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, code).with(connecte(qui, ROLE))).getResponse();
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    /** Pièce d'une société où le compte n'est pas habilité. */
    private UUID pieceInvisible() {
        UUID autreSociete = fixture.societe("SOCX-" + c.jeton());
        return fixture.piece(Piece.facture("26/" + c.jeton() + "-X", LocalDate.of(2026, 5, 4), c.fournisseur(),
                c.fournisseurNom(), autreSociete, fixture.projet("PX-" + c.jeton(), autreSociete),
                new BigDecimal("1200")));
    }

    // ------------------------------------------------------------------ R1 liste des impressions

    // R1 : facture → [fiche, virement], libellés OMRAN, dans l'ordre du registre.
    @Test
    void r1_facture_ficheEtVirement() throws Exception {
        lister(facture, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, VIREMENT)))
                .andExpect(jsonPath(LIBELLES, contains("FICHE", "VIREMENT")));
    }

    // R1 : avoir → [fiche].
    @Test
    void r1_avoir_ficheSeule() throws Exception {
        lister(avoir, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE)))
                .andExpect(jsonPath(LIBELLES, contains("FICHE")));
    }

    // R1 : pièce à payer → [fiche].
    @Test
    void r1_pieceAPayer_ficheSeule() throws Exception {
        lister(aPayer, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE)))
                .andExpect(jsonPath(LIBELLES, contains("FICHE")));
    }

    // R1 amendé par IMP-4a : BC visible, compte sans OrderList.toolPrint → 200 [] (les 3 états BC sont dans
    // ImpressionsCommandeListeTest).
    @Test
    void r1_bonCommande_sansDroitCommande_listeVide() throws Exception {
        UUID bc = piece("-BC", FixtureAchat.BON_COMMANDE);
        fixture.poser(bc, "CfgTierTriggerId", compte.getCfgEmployee().getId());

        lister(bc, compte).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    // R1 : compte visible sans aucun droit d'impression → 200 [] sur chaque nature (jamais 403).
    @Test
    void r1_sansDroit_listeVide_jamais403() throws Exception {
        AdmUser sansDroit = fixture.compteHabilite(c, "IMPSD", ROLE);

        lister(facture, sansDroit).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        lister(avoir, sansDroit).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        lister(aPayer, sansDroit).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    // R1 : le droit est celui de la liste de chaque nature — InvoiceList seul ouvre la facture, pas l'avoir.
    @Test
    void r1_droitFactureSeul_avoirVide_factureComplete() throws Exception {
        AdmUser factureSeule = fixture.compteHabilite(c, "IMPFS", ROLE, DROIT_FACTURE);

        lister(avoir, factureSeule).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        lister(aPayer, factureSeule).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        lister(facture, factureSeule).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, VIREMENT)));
    }

    // R1 : Administrateur habilité, sans ligne AdmRight → liste complète de chaque nature.
    @Test
    void r1_administrateur_listeComplete() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "IMPADM", ADMINISTRATEUR);

        lister(facture, admin, ADMINISTRATEUR).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(FICHE, VIREMENT)));
        lister(avoir, admin, ADMINISTRATEUR).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE)));
        lister(aPayer, admin, ADMINISTRATEUR).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE)));
    }

    // R1 : pièce invisible ou inconnue → 404 ; témoin 200 sur la facture visible.
    @Test
    void r1_pieceInvisibleOuInconnue_404() throws Exception {
        UUID invisible = pieceInvisible();

        lister(facture, compte).andExpect(status().isOk());
        String horsPerimetre = lister(invisible, compte).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        lister(UUID.randomUUID(), compte).andExpect(status().isNotFound());

        assertThat(horsPerimetre).doesNotContain(ROUTE_ABSENTE);
    }

    // ------------------------------------------------------------------ R2 impression : contrat des 4 couples

    // R2 : (facture, fiche) → 200 application/pdf inline, nom « fiche-<code, / → ->.pdf ».
    @Test
    void r2_factureFiche_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(facture, FICHE, compte), "fiche-26-" + c.jeton() + "-F.pdf");
    }

    // R2 : (facture, virement) → 200 application/pdf inline, nom « virement-<code>.pdf ».
    @Test
    void r2_factureVirement_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(facture, VIREMENT, compte), "virement-26-" + c.jeton() + "-F.pdf");
    }

    // R2 : (avoir, fiche) → 200 application/pdf inline.
    @Test
    void r2_avoirFiche_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(avoir, FICHE, compte), "fiche-26-" + c.jeton() + "-AV.pdf");
    }

    // R2 : (pièce à payer, fiche) → 200 application/pdf inline.
    @Test
    void r2_pieceAPayerFiche_200_pdf_nomDeFichier() throws Exception {
        verifierPdf(imprimer(aPayer, FICHE, compte), "fiche-26-" + c.jeton() + "-AP.pdf");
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

    // R2.1 : pièce inconnue → 404 sans PDF ; témoin 200.
    @Test
    void r2_1_pieceInconnue_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(facture, FICHE, compte);
        MockHttpServletResponse inconnue = imprimer(UUID.randomUUID(), FICHE, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(inconnue.getStatus()).isEqualTo(404),
                () -> assertThat(estPdf(inconnue.getContentAsByteArray())).isFalse());
    }

    // R2.1 avant R2.2 et R2.3 : pièce invisible, code inconnu, compte sans droit → 404 (pas 403) ; témoin : 403 sur une
    // facture visible pour ce même compte.
    @Test
    void r2_1_pieceInvisible_avantCodeEtDroit_404() throws Exception {
        UUID invisible = pieceInvisible();
        AdmUser sansDroit = fixture.compteHabilite(c, "IMPSI", ROLE);

        MockHttpServletResponse temoin = imprimer(facture, FICHE, sansDroit);
        MockHttpServletResponse horsPerimetre = imprimer(invisible, FICHE, sansDroit);
        MockHttpServletResponse horsPerimetreCodeInconnu = imprimer(invisible, "inconnu", sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(horsPerimetre.getStatus()).isEqualTo(404),
                () -> assertThat(horsPerimetreCodeInconnu.getStatus()).isEqualTo(404),
                () -> assertThat(estPdf(horsPerimetre.getContentAsByteArray())).isFalse());
    }

    // R2.2 : « virement » sur un avoir → 404 ; témoin 200 « fiche » sur le même avoir.
    @Test
    void r2_2_virementSurAvoir_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(avoir, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(avoir, VIREMENT, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse(),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2.2 : « virement » sur une pièce à payer → 404 ; témoin 200 « fiche ».
    @Test
    void r2_2_virementSurPieceAPayer_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(aPayer, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(aPayer, VIREMENT, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2.2 : code inconnu sur une facture → 404 ; témoin 200.
    @Test
    void r2_2_codeInconnu_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(facture, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(facture, "inconnu", compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2.2 (amendé IMP-4a puis IMP-4b : le BL a désormais une fiche) : « virement » sur un bon de livraison → 404 ; témoin 200.
    @Test
    void r2_2_ficheSurBonLivraison_404() throws Exception {
        UUID bl = piece("-BL", FixtureAchat.BON_LIVRAISON);

        MockHttpServletResponse temoin = imprimer(facture, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(bl, VIREMENT, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // R2.2 avant R2.3 : « virement » sur un avoir, compte sans droit → 404 (pas 403) ; témoin : 403 « fiche » sur l'avoir.
    @Test
    void r2_2_codeNonProposeSansDroit_404_avant403() throws Exception {
        AdmUser sansDroit = fixture.compteHabilite(c, "IMPSC", ROLE);

        MockHttpServletResponse temoin = imprimer(avoir, FICHE, sansDroit);
        MockHttpServletResponse refuse = imprimer(avoir, VIREMENT, sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404));
    }

    // R2.3 : sans droit d'impression → 403 sans PDF sur chacun des 4 couples ; témoin 200 avec les droits.
    @Test
    void r2_3_sansDroit_403_surLesQuatreCouples() throws Exception {
        AdmUser sansDroit = fixture.compteHabilite(c, "IMPS3", ROLE);

        MockHttpServletResponse temoin = imprimer(facture, FICHE, compte);
        MockHttpServletResponse factureFiche = imprimer(facture, FICHE, sansDroit);
        MockHttpServletResponse factureVirement = imprimer(facture, VIREMENT, sansDroit);
        MockHttpServletResponse avoirFiche = imprimer(avoir, FICHE, sansDroit);
        MockHttpServletResponse aPayerFiche = imprimer(aPayer, FICHE, sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(factureFiche.getStatus()).isEqualTo(403),
                () -> assertThat(factureVirement.getStatus()).isEqualTo(403),
                () -> assertThat(avoirFiche.getStatus()).isEqualTo(403),
                () -> assertThat(aPayerFiche.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(factureFiche.getContentAsByteArray())).isFalse());
    }

    // R2.3 : InvoiceList.toolPrint seul → 403 sur l'avoir et la pièce à payer, 200 sur la facture.
    @Test
    void r2_3_droitFactureSeul_403SurAvoirEtPieceAPayer() throws Exception {
        AdmUser factureSeule = fixture.compteHabilite(c, "IMPF3", ROLE, DROIT_FACTURE);

        MockHttpServletResponse temoin = imprimer(facture, FICHE, factureSeule);
        MockHttpServletResponse avoirFiche = imprimer(avoir, FICHE, factureSeule);
        MockHttpServletResponse aPayerFiche = imprimer(aPayer, FICHE, factureSeule);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(200),
                () -> assertThat(avoirFiche.getStatus()).isEqualTo(403),
                () -> assertThat(aPayerFiche.getStatus()).isEqualTo(403));
    }

    // R2.3 : RefundList.toolPrint seul ouvre l'avoir, DocumentToPayList.toolPrint seul la pièce à payer, pas la facture.
    @Test
    void r2_3_droitDeSaListe_ouvreSaNatureSeulement() throws Exception {
        AdmUser avoirSeul = fixture.compteHabilite(c, "IMPA3", ROLE, DROIT_AVOIR);
        AdmUser aPayerSeul = fixture.compteHabilite(c, "IMPP3", ROLE, DROIT_A_PAYER);

        MockHttpServletResponse avoirOk = imprimer(avoir, FICHE, avoirSeul);
        MockHttpServletResponse factureRefusee = imprimer(facture, FICHE, avoirSeul);
        MockHttpServletResponse aPayerOk = imprimer(aPayer, FICHE, aPayerSeul);
        MockHttpServletResponse avoirRefuse = imprimer(avoir, FICHE, aPayerSeul);

        assertAll(
                () -> assertThat(avoirOk.getStatus()).isEqualTo(200),
                () -> assertThat(factureRefusee.getStatus()).isEqualTo(403),
                () -> assertThat(aPayerOk.getStatus()).isEqualTo(200),
                () -> assertThat(avoirRefuse.getStatus()).isEqualTo(403));
    }

    // R2.3 : Administrateur habilité sans ligne AdmRight → 200.
    @Test
    void r2_3_administrateur_200() throws Exception {
        AdmUser admin = fixture.compteHabilite(c, "IMPAD", ADMINISTRATEUR);

        MockHttpServletResponse r = executer(mockMvc,
                get(IMPRESSION, avoir, FICHE).with(connecte(admin, ADMINISTRATEUR))).getResponse();

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
    }
}
