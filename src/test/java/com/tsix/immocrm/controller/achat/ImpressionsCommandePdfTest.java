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
import java.util.regex.Pattern;

import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Texte des trois états d'un bon de commande — FEATURE-imp4a-impression-commandes.md « Vérification » (texte PDF, SUIVI sur
 * fixture) et « Décisions du manager » 1 à 4. Texte comparé sans blancs ({@code compact}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsCommandePdfTest {

    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_COMMANDE = "Yes.Buy.Front.Order.OrderList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String FICHE = "fiche";
    private static final String GROUPEE = "fiche-lignes-groupees";
    private static final String SUIVI = "suivi";
    private static final String EDITE_LE = "Edité le";
    private static final String UNITE = "M3";
    private static final LocalDate DATE_PIECE = LocalDate.of(2026, 5, 4);
    /** Quantité imprimée avec ou sans décimales (« 7 », « 7,00 », « 7,000 »). */
    private static final String DECIMALES = "(,\\d+)?";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("ICP");
        compte = fixture.compteHabilite(c, "ICP", ROLE, DROIT_COMMANDE, FixtureAchat.DROIT_BC_SANS_RESTRICTION);
    }

    private String code(String suffixe) {
        return "26/" + c.jeton() + suffixe;
    }

    private String beton() {
        return "Beton " + c.jeton();
    }

    private String acier() {
        return "Acier " + c.jeton();
    }

    /** Pièce du cadre (projet donné, nul possible) : HT 1 000, TTC 1 200, net à payer 1 187,35, sans ligne. */
    private UUID piece(String suffixe, String nature, LocalDate date, UUID projet) {
        UUID id = fixture.piece(Piece.facture(code(suffixe), date, c.fournisseur(), c.fournisseurNom(), c.societe(), projet,
                new BigDecimal("1200")).nature(nature));
        fixture.montants(id, "1000", "1200", "1187.35");
        return id;
    }

    /** BC avec une ligne « Beton » (L1, 4 × 250, TVA 20 %). */
    private UUID bonCommande(String suffixe) {
        UUID id = piece(suffixe, FixtureAchat.BON_COMMANDE, DATE_PIECE, c.projet());
        fixture.ligne(id, 1, beton(), UNITE, new BigDecimal("4"), new BigDecimal("250"), new BigDecimal("0.2"));
        return id;
    }

    private String texte(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(connecte(compte, ROLE))).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    // ------------------------------------------------------------------ FICHE

    // Vérification FICHE : code, fournisseur, Livraison (PrevisionDeliveryDate), Etat (statut), TVA, Net à payer.
    @Test
    void fiche_codeFournisseurLivraisonEtatTvaNetAPayer() throws Exception {
        UUID bc = bonCommande("-BCF");
        UUID statut = fixture.statut("ST-" + c.jeton(), false, false, 10);
        fixture.poser(bc, "BuyDocumentStatusId", statut);
        fixture.poser(bc, "PrevisionDeliveryDate", LocalDate.of(2026, 6, 15).atStartOfDay());

        String texte = texte(bc, FICHE);

        assertThat(texte).contains(compact(code("-BCF")), compact(c.fournisseurNom()), compact(beton()),
                compact("Livraison"), "15/06/2026", compact("Etat"), compact("Statut ST-" + c.jeton()), "TVA",
                compact("Net à payer"), "1187,35");
    }

    // Vérification FICHE + décision 2 : ni retenue (même avec lot et garantie), ni règlements, ni signature, ni pied « Edité le ».
    @Test
    void fiche_sansRetenueNiResteARegleNiSignatureNiEditeLe() throws Exception {
        UUID bc = bonCommande("-BCR");
        fixture.poser(bc, "PrjMarketId", fixture.lot("LOT-" + c.jeton(), c.projet()));
        fixture.poser(bc, "WarrantyAmount", new BigDecimal("60"));

        String texte = texte(bc, FICHE);

        assertThat(texte).contains(compact(code("-BCR")))
                .doesNotContain(compact("Retenue de garantie"), compact("Reste à régler"), "Signature", compact(EDITE_LE));
    }

    // ------------------------------------------------------------------ FICHE AVEC LIGNES GROUPEES

    // Vérification GROUPEE + décision 2 : « Forfait HT », pied « Edité le », pas de colonne « Quantité ».
    @Test
    void groupee_forfaitHt_editeLe_sansQuantite() throws Exception {
        UUID bc = bonCommande("-BCG");

        String texte = texte(bc, GROUPEE);

        assertThat(texte).contains(compact(code("-BCG")), compact("Forfait HT"), compact(EDITE_LE))
                .doesNotContain("Quantité");
    }

    // Décision 1 : chaque ligne imprime son propre Total HT (2 × 137 = 274 ; 3 × 41 = 123), jamais le cumul de bande 397.
    @Test
    void decision1_groupee_chaqueLigneSonTotalHt_pasLeCumulDeBande() throws Exception {
        UUID bc = piece("-BCD", FixtureAchat.BON_COMMANDE, DATE_PIECE, c.projet());
        fixture.ligne(bc, 1, beton(), UNITE, new BigDecimal("2"), new BigDecimal("137"), new BigDecimal("0.2"));
        fixture.ligne(bc, 2, acier(), UNITE, new BigDecimal("3"), new BigDecimal("41"), new BigDecimal("0.1"));

        String texte = texte(bc, GROUPEE);

        assertThat(texte).contains(compact(beton()), "274,00", compact(acier()), "123,00").doesNotContain("397,00");
    }

    // ------------------------------------------------------------------ SUIVI DU BON DE COMMANDE

    /** BC : L1 Beton qté 10, L2 Acier qté 5 ; BL1 (10/05/2026) livre L1 × 4, BL2 (20/05/2026) livre L1 × 3. */
    private UUID bonCommandeLivre(UUID projet) {
        UUID bc = piece("-BCS", FixtureAchat.BON_COMMANDE, DATE_PIECE, projet);
        fixture.ligne(bc, 1, beton(), UNITE, new BigDecimal("10"), new BigDecimal("100"), new BigDecimal("0.2"));
        fixture.ligne(bc, 2, acier(), UNITE, new BigDecimal("5"), new BigDecimal("100"), new BigDecimal("0.2"));
        livraison(bc, "-BL1", LocalDate.of(2026, 5, 10), projet, "4");
        livraison(bc, "-BL2", LocalDate.of(2026, 5, 20), projet, "3");
        return bc;
    }

    private void livraison(UUID bc, String suffixe, LocalDate date, UUID projet, String quantiteL1) {
        UUID bl = piece(suffixe, FixtureAchat.BON_LIVRAISON, date, projet);
        fixture.poser(bl, "BuyOrderId", bc);
        fixture.ligne(bl, 1, beton(), UNITE, new BigDecimal(quantiteL1), new BigDecimal("100"), new BigDecimal("0.2"));
    }

    /** Début de ligne de tableau : code de ligne puis désignation, collés par {@code compact}. */
    private static String ligne(String codeLigne, String designation) {
        return Pattern.quote(compact(codeLigne + designation));
    }

    private static String quantite(String entier) {
        return entier + DECIMALES;
    }

    /** Ligne « Suivi des livraisons » d'un BL : commandé, N° B.L. (DocRef), date, livré, reste cumulé. */
    private String ligneSuivi(String suffixeBl, String date, String livre, String reste) {
        return ligne("L1", beton()) + quantite("10") + Pattern.quote(compact("REF-" + code(suffixeBl)))
                + Pattern.quote(date) + quantite(livre) + quantite(reste);
    }

    // Vérification SUIVI : titre avec le code du BC, deux tableaux, pied « Edité le » (décision 2).
    @Test
    void suivi_titreEtDeuxTableaux_editeLe() throws Exception {
        UUID bc = bonCommandeLivre(c.projet());

        String texte = texte(bc, SUIVI);

        assertThat(texte).contains(compact("SUIVI DU BON DE COMMANDE N°" + code("-BCS")),
                compact("Cumul des livraisons"), compact("Suivi des livraisons"), compact(EDITE_LE));
    }

    // SUIVI, cumul : L1 commandé 10, livré 4 + 3 = 7, reste 3 ; L2 commandé 5, livré 0, reste 5.
    @Test
    void suivi_cumul_livreSommeDesBl_resteCommandeMoinsLivre() throws Exception {
        UUID bc = bonCommandeLivre(c.projet());

        String texte = texte(bc, SUIVI);

        assertThat(texte)
                .containsPattern(ligne("L1", beton()) + quantite("10") + quantite("7") + quantite("3"))
                .containsPattern(ligne("L2", acier()) + quantite("5") + quantite("0") + quantite("5"));
    }

    // SUIVI, suivi par BL : reste cumulé = 10 − 4 = 6 au 1er BL, 10 − 4 − 3 = 3 au 2e.
    @Test
    void suivi_parBl_resteCumule_6puis3() throws Exception {
        UUID bc = bonCommandeLivre(c.projet());

        String texte = texte(bc, SUIVI);

        assertThat(texte)
                .containsPattern(ligneSuivi("-BL1", "10/05/2026", "4", "6"))
                .containsPattern(ligneSuivi("-BL2", "20/05/2026", "3", "3"));
    }

    // SUIVI, suivi par BL : ligne du BC sans BL présente, N°/date/livré vides, reste = commandé (5).
    @Test
    void suivi_ligneSansBl_numeroVide_resteEgalCommande() throws Exception {
        UUID bc = bonCommandeLivre(c.projet());

        String texte = texte(bc, SUIVI);

        assertThat(texte).containsPattern(ligne("L2", acier()) + quantite("5") + quantite("5"));
    }

    // Décision 3 : BC sans projet → le SUIVI s'imprime (200), avec ses lignes.
    @Test
    void decision3_bonCommandeSansProjet_suivi200() throws Exception {
        UUID bc = bonCommandeLivre(null);

        String texte = texte(bc, SUIVI);

        assertThat(texte).contains(compact("SUIVI DU BON DE COMMANDE N°" + code("-BCS")), compact(beton()));
    }

    // ------------------------------------------------------------------ décision 4 : champs vides en prod

    // Décision 4 : PersonToContact posé → imprimé sur la FICHE.
    @Test
    void decision4_personneAContacterPosee_presenteSurFiche() throws Exception {
        UUID bc = bonCommande("-BCP");
        fixture.poser(bc, "PersonToContact", "Mme Contact " + c.jeton());

        assertThat(texte(bc, FICHE)).contains(compact("Mme Contact " + c.jeton()));
    }

    // Décision 4 : personne à contacter, dossier de groupage, timbre absents → jamais « null » sur aucun des trois états.
    @Test
    void decision4_champsAbsents_jamaisNull() throws Exception {
        UUID bc = bonCommande("-BCN");

        String fiche = texte(bc, FICHE);
        String groupee = texte(bc, GROUPEE);
        String suivi = texte(bc, SUIVI);

        assertAll(
                () -> assertThat(fiche).contains(compact(code("-BCN"))).doesNotContainIgnoringCase("null"),
                () -> assertThat(groupee).contains(compact(code("-BCN"))).doesNotContainIgnoringCase("null"),
                () -> assertThat(suivi).contains(compact(code("-BCN"))).doesNotContainIgnoringCase("null"));
    }
}
