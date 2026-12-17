package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte;
import com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.Chantier;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.controller.projet.AppelsProjet.DECOMPTES;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.A_PAYER;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Rendus des impressions d'un lot — FEATURE-imp6-impression-lots.md, 6a (« COMPARATIF : formules lues », « ETAT DES
 * PAIEMENTS », décisions 6-8, tests d'acceptation 3-5). Texte du PDF comparé sans blancs ({@code compact}).
 * <pre>
 *   Comparatif : G1 « Chapitre structure » = L1 (10 × 37 = 370) + L2 (10 × 41 = 410) ; L3 sans chapitre 12 × 53 = 636.
 *     D1 : L1 6 × 37, L2 4 × 41, L3 5 × 53 ; D2 (dernier) : L1 7 × 40, L2 2 × 41, L3 3 × 50.
 *     Exécuté : L1 13 × 40 = 520 (Extra 150) ; L2 6 × 41 = 246 (Moins 164) ; L3 8 × 50 = 400 (Moins 236).
 *     Sous totaux : G1 780 / 766 / 150 / 164 ; sans chapitre 636 / 400 / 0 / 236.
 *   Paiements : D1 (01/03) facturé F1 (20/03, 1 000) ; D2 (02/03) non facturé 250 ; R1 (01/04) 600 sur F1 ;
 *     R2 CANCELED 777,77 ; avance MARKET_ADVANCE 4 321,09 (15/02). Solde courant 250 → 1 250 → 650 ; totaux 1 250 / 600 / 650.
 * </pre>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotPdfTest {

    private static final String IMPRESSION_LOT = "/api/projet/lots/{id}/impressions/{code}.pdf";
    private static final String IMPRESSION_DECOMPTE = DECOMPTES + "/{id}/impressions/{code}.pdf";
    private static final String COMPARATIF = "comparatif";
    private static final String ETAT_PAIEMENTS = "etat-paiements";
    private static final String TVA = "0";
    private static final String AVANCE = "4321,09";
    private static final String A_PAYER_TOTAL = "1250,00";
    private static final String PAYE_TOTAL = "600,00";
    private static final String SOLDE_TOTAL = "650,00";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureImpressionsDecompte impressionsDecompte;

    private String jeton;
    private UUID lot;
    private String codeLot;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        jeton = FixtureProjetLots.jeton();
        UUID projet = lots.projet("PI6-" + jeton);
        UUID fournisseur = lots.fournisseur("FI6-" + jeton);
        codeLot = "LI6-" + jeton;
        lot = lots.lot(projet, codeLot, fournisseur);
        complet = decomptes.compte(projet, jeton + "P", DROIT_IMPRESSION);
    }

    private MockHttpServletResponse pdf(String route, UUID id, String code, RequestPostProcessor compte) throws Exception {
        decomptes.flush();
        MockHttpServletResponse r = executer(mockMvc, get(route, id, code).with(compte)).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return r;
    }

    private String texteLot(String code) throws Exception {
        return compact(textePdf(pdf(IMPRESSION_LOT, lot, code, complet).getContentAsByteArray()));
    }

    // ------------------------------------------------------------------ fixtures

    private UUID decompte(int numero, String aPayer) {
        return lots.decompte(lot, "26/D" + numero + "-" + jeton, numero,
                Map.of(TTC, new BigDecimal(aPayer), A_PAYER, new BigDecimal(aPayer)));
    }

    private void comparatif() {
        UUID g1 = impressionsDecompte.groupe(lot, "G1", "Chapitre structure", null);
        UUID l1 = decomptes.ligneMarche(lot, 1, "10", "37", TVA);
        UUID l2 = decomptes.ligneMarche(lot, 2, "10", "41", TVA);
        UUID l3 = decomptes.ligneMarche(lot, 3, "12", "53", TVA);
        decomptes.poser("PrjMarketLine", l1, "PrjMarketLineGroupingId", g1.toString());
        decomptes.poser("PrjMarketLine", l2, "PrjMarketLineGroupingId", g1.toString());

        UUID d1 = decompte(1, "100");
        decomptes.ligne(d1, l1, 1, "6", "0", "37", TVA);
        decomptes.ligne(d1, l2, 2, "4", "0", "41", TVA);
        decomptes.ligne(d1, l3, 3, "5", "0", "53", TVA);
        UUID d2 = decompte(2, "100");
        decomptes.ligne(d2, l1, 1, "7", "6", "40", TVA);
        decomptes.ligne(d2, l2, 2, "2", "4", "41", TVA);
        decomptes.ligne(d2, l3, 3, "3", "5", "50", TVA);
    }

    /** D1 facturé par F1 (1 000), D2 non facturé (250), R1 600 posé, R2 777,77 annulé, avance du lot 4 321,09. */
    private void paiements() {
        UUID d1 = decompte(1, "1000");
        UUID f1 = lots.facture(d1, "F1-" + jeton, new BigDecimal("1000"));
        decomptes.poser("BuyDocument", f1, "PrjMarketId", lot.toString());
        decompte(2, "250");
        lots.reglement(f1, "R1-" + jeton, new BigDecimal("600"), "IN_WORK");
        lots.reglement(f1, "R2-" + jeton, new BigDecimal("777.77"), "CANCELED");
        piece(lot, "AV-" + jeton, "DOCUMENT_TO_PAY", "MARKET_ADVANCE", LocalDateTime.of(2026, 2, 15, 0, 0), "4321.09");
    }

    /** Pièce d'achat rattachée au lot par {@code BuyDocument.PrjMarketId} ; {@code date} nulle permise (types JDBC liés). */
    private void piece(UUID lotId, String code, String docType, String referenceType, LocalDateTime date, String montant) {
        BigDecimal m = new BigDecimal(montant);
        decomptes.flush();
        jdbc.update("""
                        INSERT INTO BuyDocument (PKey, Code, DocType, ReferenceType, DocDate, AmountHT, AmountTTC, AmountToPay,
                            PrjMarketId) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                new Object[]{UUID.randomUUID().toString(), code, docType, referenceType,
                        date == null ? null : Timestamp.valueOf(date), m, m, m, lotId.toString()},
                new int[]{Types.VARCHAR, Types.NVARCHAR, Types.NVARCHAR, Types.NVARCHAR, Types.TIMESTAMP, Types.DECIMAL,
                        Types.DECIMAL, Types.DECIMAL, Types.VARCHAR});
    }

    // ------------------------------------------------------------------ COMPARATIF

    // Décision 6 : titre imprimé « BORDEREAU DES PRIX » (sic, parité) ; en-tête CODE LOT ; nom de fichier <code>-<code lot>.pdf.
    @Test
    void comparatif_titreBordereauDesPrix_codeLot_nomDeFichier() throws Exception {
        comparatif();

        MockHttpServletResponse r = pdf(IMPRESSION_LOT, lot, COMPARATIF, complet);

        assertThat(r.getHeader("Content-Disposition")).contains("inline", "comparatif-" + codeLot + ".pdf");
        assertThat(compact(textePdf(r.getContentAsByteArray())))
                .contains(compact("BORDEREAU DES PRIX"), compact("CODE LOT"), codeLot, compact("Edité le"));
    }

    // Prévu = qté × PU du bordereau (sans devis retenu, FODEC 0) : L1 10 × 37 = 370,00 ; L3 12 × 53 = 636,00.
    @Test
    void comparatif_prevu_quantiteFoisPuDuBordereau() throws Exception {
        comparatif();

        assertThat(texteLot(COMPARATIF)).contains("370,00", "410,00", "636,00");
    }

    // Décision 8 : exécuté = Σ des quantités de TOUS les décomptes (6 + 7 = 13) × PU du dernier décompte par Code (40)
    // = 520,00 ; ni 13 × 37 = 481,00 (PU du premier) ni 7 × 40 = 280,00 (dernier décompte seul).
    @Test
    void comparatif_execute_sommeDeTousLesDecomptes_puDuDernierDecompte() throws Exception {
        comparatif();

        assertThat(texteLot(COMPARATIF)).contains("520,00", "246,00", "400,00").doesNotContain("481,00", "280,00");
    }

    // Dépassement : Extra dépenses = max(520 − 370, 0) = 150,00 ; Moins = |min(246 − 410, 0)| = 164,00.
    @Test
    void comparatif_depassement_extraPositif_moinsEnValeurAbsolue() throws Exception {
        comparatif();

        assertThat(texteLot(COMPARATIF)).contains("150,00", "164,00");
    }

    // Chapitre : « Sous total chapitre » G1 = Σ prévues 780, Σ exécutées 766, Σ Extra 150, |Σ Moins| 164 ;
    // la ligne sans chapitre forme sa section « Sans chapitre », imprimée après les chapitres.
    @Test
    void comparatif_sousTotalChapitre_sommeDesLignes_sansChapitreEnDernier() throws Exception {
        comparatif();

        String texte = texteLot(COMPARATIF);

        assertThat(texte).contains(compact("Sous total chapitre"))
                .containsSubsequence(compact("Chapitre structure"), "780,00", "766,00", "150,00", "164,00",
                        compact("Sans chapitre"), "636,00", "400,00", "236,00");
    }

    // ------------------------------------------------------------------ ETAT DES PAIEMENTS

    // Lignes du lot sans borne de date : facture F1, décompte D2 non facturé, règlement R1 ; pied Σ A payer 1 250,
    // Σ Payé 600, Σ Solde 650 ; solde courant par date 250 → 1 250 → 650.
    @Test
    void etatPaiements_lignesDuLot_soldeCourant_piedTotaux() throws Exception {
        paiements();

        MockHttpServletResponse r = pdf(IMPRESSION_LOT, lot, ETAT_PAIEMENTS, complet);
        String texte = compact(textePdf(r.getContentAsByteArray()));

        assertThat(r.getHeader("Content-Disposition")).contains("etat-paiements-" + codeLot + ".pdf");
        assertThat(texte).contains(compact("ETAT DES PAIEMENTS"), "1000,00", PAYE_TOTAL)
                .containsSubsequence("250,00", A_PAYER_TOTAL, SOLDE_TOTAL, compact("Total"), A_PAYER_TOTAL, PAYE_TOTAL,
                        SOLDE_TOTAL);
    }

    // Décision 7 : la pièce d'avance du lot (MARKET_ADVANCE) n'est pas dans l'état du lot (parité BuyBalanceSheetView).
    @Test
    void etatPaiements_pieceAvanceDuLot_absente() throws Exception {
        paiements();

        assertThat(texteLot(ETAT_PAIEMENTS)).contains(A_PAYER_TOTAL).doesNotContain(AVANCE);
    }

    // Décision 7 : règlement CANCELED écarté (ni ligne 777,77, ni Payé 1 377,77).
    @Test
    void etatPaiements_reglementAnnule_absent() throws Exception {
        paiements();

        assertThat(texteLot(ETAT_PAIEMENTS)).contains(PAYE_TOTAL).doesNotContain("777,77", "1377,77");
    }

    // Décision 7 : tri par date, dates nulles en dernier. Facture F3 (100) sans date : solde courant 250 → 1 250 → 650
    // → 750 ; en tête, elle donnerait 100 → 350 → 1 350 → 750.
    @Test
    void etatPaiements_triParDate_dateNulleEnDernier() throws Exception {
        paiements();
        piece(lot, "F3-" + jeton, "INVOICE", null, null, "100");

        String texte = texteLot(ETAT_PAIEMENTS);

        assertThat(texte).containsSubsequence(A_PAYER_TOTAL, SOLDE_TOTAL, "750,00").doesNotContain("1350,00");
    }

    // ------------------------------------------------------------------ non-régression IMP-3

    // Décision 7 : l'état des paiements d'un DÉCOMPTE (fiche IMP-3) garde les pièces d'avance du lot.
    @Test
    void nonRegressionImp3_etatPaiementsDuDecompte_gardeLesPiecesAvance() throws Exception {
        Chantier c = impressionsDecompte.chantier();
        piece(c.lot(), "AV3-" + c.jeton(), "DOCUMENT_TO_PAY", "MARKET_ADVANCE", LocalDateTime.of(2026, 2, 15, 0, 0),
                "4321.09");
        RequestPostProcessor compte = impressionsDecompte.compte(c, "P", DROIT_IMPRESSION);

        String texte = compact(textePdf(pdf(IMPRESSION_DECOMPTE, c.decompte(), "fiche", compte).getContentAsByteArray()));

        assertThat(texte).contains(compact("Etat des paiements des décomptes"), AVANCE);
    }
}
