package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
import com.tsix.immocrm.fixtures.FixtureAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureAchat.LigneAchat;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Cumuls d'argent de la FICHE d'un bon de livraison, lus dans le PDF — FEATURE-imp4b-impression-livraisons.md « État 1 »,
 * « Tests d'acceptation » (cumuls, réglé / reste, rejets) et décisions 1, 3, 4, 5.
 * Montants stockés volontairement différents des sommes de lignes : les totaux doivent venir du stocké.
 * BC : L1 Beton × 10, L2 Acier × 5, PU 100, TVA 20 %. BL1 : L1 × 4 (410 / 492 / net 487) ; BL2 : L1 × 3 + L2 × 2 (505 / 606 / net 601).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLivraisonCumulTest {

    private static final String IMPRESSION = "/api/achat/documents/{id}/impressions/{code}.pdf";
    private static final String DROIT_LIVRAISON = "Yes.Buy.Front.Delivery.DeliveryList.toolPrint";
    private static final String ROLE = "Commercial";
    private static final String FICHE = "fiche";
    private static final String UNITE = "M3";
    private static final BigDecimal PU = new BigDecimal("100");
    private static final BigDecimal TVA = new BigDecimal("0.2");
    private static final LocalDate DATE_PIECE = LocalDate.of(2026, 5, 4);
    /** Quantité imprimée avec ou sans décimales (« 7 », « 7,00 », « 7,000 »). */
    private static final String DECIMALES = "(,\\d+)?";
    /** Colonnes PU HT, Rem. (%), TVA (%) entre les quantités et les totaux de ligne. */
    private static final String PRIX_REMISE_TVA = "[\\d,.%—-]*?";
    private static final String TOTAL_REGLE = "Total reglé";
    private static final String TOTAL_RESTE = "Total reste";
    private static final String RESTE_NET_CUMULE = "1088,00";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureAchat fixture;

    private Cadre c;
    private AdmUser compte;

    @BeforeEach
    void setUp() {
        c = fixture.cadre("ILC");
        compte = fixture.compteHabilite(c, "ILC", ROLE, DROIT_LIVRAISON, FixtureAchat.DROIT_BC_SANS_RESTRICTION);
    }

    // ------------------------------------------------------------------ fixtures

    private String code(String suffixe) {
        return "26/" + c.jeton() + suffixe;
    }

    private String beton() {
        return "Beton " + c.jeton();
    }

    private String acier() {
        return "Acier " + c.jeton();
    }

    private UUID piece(String suffixe, String nature, LocalDate date) {
        return fixture.piece(Piece.facture(code(suffixe), date, c.fournisseur(), c.fournisseurNom(), c.societe(),
                c.projet(), new BigDecimal("1200")).nature(nature));
    }

    /** BC : L1 Beton × 10, L2 Acier × 5, PU 100, TVA 20 %. */
    private UUID bonCommande(String suffixe) {
        UUID bc = piece(suffixe, FixtureAchat.BON_COMMANDE, DATE_PIECE);
        fixture.ligne(bc, 1, beton(), UNITE, BigDecimal.TEN, PU, TVA);
        fixture.ligne(bc, 2, acier(), UNITE, new BigDecimal("5"), PU, TVA);
        return bc;
    }

    /** BL lié au BC ({@code bc} nul = sans BC) : ligne L1 × {@code qteL1} ; montants stockés posés tels quels. */
    private UUID livraison(UUID bc, String suffixe, LocalDate date, String qteL1, String... htTtcNet) {
        UUID bl = piece(suffixe, FixtureAchat.BON_LIVRAISON, date);
        if (bc != null) {
            fixture.poser(bl, "BuyOrderId", bc);
        }
        fixture.montants(bl, htTtcNet[0], htTtcNet[1], htTtcNet[2]);
        fixture.ligne(bl, 1, beton(), UNITE, new BigDecimal(qteL1), PU, TVA);
        return bl;
    }

    private UUID bl1(UUID bc) {
        return livraison(bc, "-BL1", LocalDate.of(2026, 5, 10), "4", "410", "492", "487");
    }

    private UUID bl2(UUID bc) {
        UUID bl = livraison(bc, "-BL2", LocalDate.of(2026, 5, 20), "3", "505", "606", "601");
        fixture.ligne(bl, 2, acier(), UNITE, new BigDecimal("2"), PU, TVA);
        return bl;
    }

    /** Facture (ou pièce à payer) rattachée au BC par {@code BuyOrderId}. */
    private UUID factureDuBc(UUID bc, String suffixe, String nature) {
        UUID piece = piece(suffixe, nature, DATE_PIECE);
        fixture.poser(piece, "BuyOrderId", bc);
        return piece;
    }

    private void regler(UUID piece, String suffixe, String montant, String statut) {
        UUID type = fixture.typeReglement("TR" + suffixe + "-" + c.jeton());
        fixture.reglement(piece, "RG" + suffixe + "-" + c.jeton(), new BigDecimal(montant), statut,
                LocalDate.of(2026, 6, 1), type);
    }

    private String fiche(UUID bl) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, bl, FICHE).with(connecte(compte, ROLE))).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    private static String quantite(String entier) {
        return entier + DECIMALES;
    }

    /** Ligne de la FICHE : code, désignation, unité, Qté comman./antér./B.L./cumulée, puis Total HT et TTC cumulés. */
    private static String ligne(String codeLigne, String designation, String[] quantites, String totalHt, String totalTtc) {
        StringBuilder motif = new StringBuilder(Pattern.quote(compact(codeLigne + designation))).append("(M3)?");
        for (String q : quantites) {
            motif.append(quantite(q));
        }
        return motif.append(PRIX_REMISE_TVA).append(Pattern.quote(totalHt + totalTtc)).toString();
    }

    private static String[] qtes(String commande, String anterieur, String livre, String cumule) {
        return new String[] {commande, anterieur, livre, cumule};
    }

    private static String libelle(String libelle, String montant) {
        return Pattern.quote(compact(libelle)) + montant;
    }

    // ------------------------------------------------------------------ cumuls par ligne

    // Cumul ligne L1 de BL2 : commandé 10, antérieur 4 (BL1), B.L. 3, cumulé 7 ; Total HT 400 + 300 = 700, TTC 840.
    @Test
    void cumul_ligneL1_commande10_anterieur4_bl3_cumule7_ht700_ttc840() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);

        assertThat(fiche(bl2)).containsPattern(ligne("L1", beton(), qtes("10", "4", "3", "7"), "700,00", "840,00"));
    }

    // Cumul ligne L2 de BL2 : commandé 5, antérieur 0, B.L. 2, cumulé 2 ; HT 200, TTC 240.
    @Test
    void cumul_ligneL2_commande5_anterieur0_cumule2_ht200() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);

        assertThat(fiche(bl2)).containsPattern(ligne("L2", acier(), qtes("5", "0", "2", "2"), "200,00", "240,00"));
    }

    // Totaux : stockés BL1 + BL2 — HT 410 + 505 = 915, TVA 82 + 101 = 183, TTC 492 + 606 = 1 098, net 487 + 601 = 1 088.
    @Test
    void cumul_totaux_sommeDesStockes_ht915_tva183_ttc1098_net1088() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);

        assertThat(fiche(bl2)).contains("915,00", "183,00", "1098,00", RESTE_NET_CUMULE);
    }

    // Récap TVA cumulé, un seul taux 20 % : base = lignes des deux BL 400 + 300 + 200 = 900, TVA 180.
    @Test
    void cumul_recapTva_unTaux_base900_tva180() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);

        // amendé en revue : ordre OMRAN Base | TVA | Montant
        assertThat(fiche(bl2)).containsPattern("900,00\\d+(,\\d+)?%180,00");
    }

    // BL1 seul (aucun BL antérieur) : cumul = BL1 — L1 commandé 10, antérieur 0, cumulé 4, HT 400 ; jamais 915.
    @Test
    void cumul_premierBl_cumulEgalBl_pasDeTotalCumule() throws Exception {
        UUID bc = bonCommande("-BC");
        UUID bl1 = bl1(bc);
        bl2(bc);

        assertThat(fiche(bl1)).containsPattern(ligne("L1", beton(), qtes("10", "0", "4", "4"), "400,00", "480,00"))
                .doesNotContain("915,00");
    }

    // Décision 4 : BL sans BC → Qté commandée 0, cumul = BL seul.
    @Test
    void decision4_blSansBc_commande0_cumulBlSeul() throws Exception {
        UUID bl = livraison(null, "-BLS", DATE_PIECE, "4", "410", "492", "487");

        assertThat(fiche(bl)).containsPattern(ligne("L1", beton(), qtes("0", "0", "4", "4"), "400,00", "480,00"));
    }

    // Décision 5 : antériorité = Code de BL en chaînes, pas la date — « …-00009 » (daté après) est antérieur à « …-00010 ».
    @Test
    void decision5_ordreDesCodes_00009_avant_00010_malgreLesDates() throws Exception {
        UUID bc = bonCommande("-BC");
        livraison(bc, "-00009", LocalDate.of(2026, 5, 20), "4", "410", "492", "487");
        UUID bl10 = livraison(bc, "-00010", LocalDate.of(2026, 5, 10), "3", "505", "606", "601");

        assertThat(fiche(bl10)).containsPattern(ligne("L1", beton(), qtes("10", "4", "3", "7"), "700,00", "840,00"));
    }

    // Décision 5 (piège du carnet) : en chaînes « …-10 » < « …-9 » — imprimer « …-9 » compte « …-10 » comme antérieur.
    @Test
    void decision5_comparaisonDeChaines_moins10_anterieurA_moins9() throws Exception {
        UUID bc = bonCommande("-BC");
        livraison(bc, "-10", LocalDate.of(2026, 5, 20), "4", "410", "492", "487");
        UUID bl9 = livraison(bc, "-9", LocalDate.of(2026, 5, 10), "3", "505", "606", "601");

        assertThat(fiche(bl9)).containsPattern(ligne("L1", beton(), qtes("10", "4", "3", "7"), "700,00", "840,00"));
    }

    // ------------------------------------------------------------------ rejets

    // Rejet : un BL antérieur d'un autre BC n'est pas cumulé — antérieur 0, cumulé 3, HT 300.
    @Test
    void rejet_blDUnAutreBc_nonCumule() throws Exception {
        UUID bc = bonCommande("-BC");
        UUID autreBc = bonCommande("-BCX");
        bl1(autreBc);
        UUID bl2 = bl2(bc);

        assertThat(fiche(bl2)).containsPattern(ligne("L1", beton(), qtes("10", "0", "3", "3"), "300,00", "360,00"))
                .doesNotContain("915,00");
    }

    // Rejet (comportement OMRAN) : code L1 en double dans BL1 (4 + 1) → les deux sommés : antérieur 5, cumulé 8, HT 800, TTC 960.
    @Test
    void rejet_codeEnDoubleDansBlAnterieur_somme() throws Exception {
        UUID bc = bonCommande("-BC");
        UUID bl1 = bl1(bc);
        fixture.ligne(bl1, new LigneAchat(2, "L1", beton(), UNITE, BigDecimal.ONE, PU, TVA, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("120")));
        UUID bl2 = bl2(bc);

        assertThat(fiche(bl2)).containsPattern(ligne("L1", beton(), qtes("10", "5", "3", "8"), "800,00", "960,00"));
    }

    // Rejet : règlement d'une facture d'un autre BC non compté → Total reglé 0,00, reste = net cumulé 1 088.
    @Test
    void rejet_reglementDUnAutreBc_nonCompte() throws Exception {
        UUID bc = bonCommande("-BC");
        UUID autreBc = bonCommande("-BCX");
        bl1(bc);
        UUID bl2 = bl2(bc);
        regler(factureDuBc(autreBc, "-FX", FixtureAchat.FACTURE), "X", "500", FixtureAchat.EN_COURS);

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "0,00"))
                .containsPattern(libelle(TOTAL_RESTE, RESTE_NET_CUMULE));
    }

    // ------------------------------------------------------------------ réglé / reste

    // Réglé : facture du BC réglée 28 080 → Total reglé 28 080, reste = 1 088 − 28 080 = −26 992 (négatif imprimé tel quel).
    @Test
    void regle_factureDuBc_28080_resteNegatif() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);
        regler(factureDuBc(bc, "-F", FixtureAchat.FACTURE), "F", "28080", FixtureAchat.EN_COURS);

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "28080,00"))
                .containsPattern(libelle(TOTAL_RESTE, "[-−]26992,00"));
    }

    // Décision 1 : un règlement CANCELED n'est pas compté (SQL_REGLE) — 28 080 en cours + 1 000 annulé → réglé 28 080.
    @Test
    void decision1_reglementAnnule_nonCompte() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);
        UUID facture = factureDuBc(bc, "-F", FixtureAchat.FACTURE);
        regler(facture, "F", "28080", FixtureAchat.EN_COURS);
        regler(facture, "A", "1000", FixtureAchat.ANNULE);

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "28080,00"))
                .doesNotContain("29080,00");
    }

    // Réglé : BL sans facture ni pièce à payer → Total reglé 0,00, reste = net cumulé 1 088.
    @Test
    void regle_sansFactureNiPieceAPayer_zero() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "0,00"))
                .containsPattern(libelle(TOTAL_RESTE, RESTE_NET_CUMULE));
    }

    // Réglé : facture désignée par BuyInvoiceId du BL (sans BuyOrderId) comptée → réglé 300, reste 1 088 − 300 = 788.
    @Test
    void regle_factureDuBlParBuyInvoiceId_comptee() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);
        UUID facture = piece("-FI", FixtureAchat.FACTURE, DATE_PIECE);
        fixture.poser(bl2, "BuyInvoiceId", facture);
        regler(facture, "I", "300", FixtureAchat.EN_COURS);

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "300,00"))
                .containsPattern(libelle(TOTAL_RESTE, "788,00"));
    }

    // Réglé : pièce à payer (DOCUMENT_TO_PAY) du BC comptée → réglé 200, reste 1 088 − 200 = 888.
    @Test
    void regle_pieceAPayerDuBc_comptee() throws Exception {
        UUID bc = bonCommande("-BC");
        bl1(bc);
        UUID bl2 = bl2(bc);
        regler(factureDuBc(bc, "-DP", FixtureAchat.DOCUMENT_A_REGLER), "D", "200", FixtureAchat.EN_COURS);

        assertThat(fiche(bl2)).containsPattern(libelle(TOTAL_REGLE, "200,00"))
                .containsPattern(libelle(TOTAL_RESTE, "888,00"));
    }
}
