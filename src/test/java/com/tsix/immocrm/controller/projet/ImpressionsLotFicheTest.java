package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotFiche;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import org.assertj.core.api.SoftAssertions;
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
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.A_PAYER;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Impression « fiche » d'un lot — FEATURE-imp6-impression-lots.md, IMP-6b-1 (règles 1 à 8, tests d'acceptation 2 à 5).
 * Les montants attendus sont lus dans {@code GET /api/projet/lots/{id}} (règle 1), formatés à 2 décimales avec virgule
 * (règle 2) et cherchés dans le texte du PDF sans blancs ({@code compact}). Témoins T1/T2/T3 reproduits sur fixture.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotFicheTest {

    private static final String IMPRESSION_LOT = "/api/projet/lots/{id}/impressions/{code}.pdf";
    private static final String FICHE = "fiche";
    private static final String TVA = "0.2";
    private static final String PU = "123.45";

    private static final String MARCHE_HT = "$.general.marche.ht";
    private static final String MARCHE_TTC = "$.general.marche.ttc";
    private static final String AJUSTE_HT = "$.general.marcheAjuste.ht";
    private static final String AJUSTE_TTC = "$.general.marcheAjuste.ttc";
    private static final String BDPF_HT = "$.general.modificationBdpf.ht";
    private static final String BDPF_TTC = "$.general.modificationBdpf.ttc";
    private static final String PREVU_TOTAL_HT = "$.general.coutPrevisionnel.total.ht";
    private static final String PREVU_TOTAL_TTC = "$.general.coutPrevisionnel.total.ttc";
    private static final String PREVU_NET = "$.general.coutPrevisionnel.netAPayer";
    private static final String PREVU_REGLE = "$.general.coutPrevisionnel.regle";
    private static final String PREVU_RESTE = "$.general.coutPrevisionnel.reste";
    private static final String REEL_TOTAL_TTC = "$.general.coutReel.total.ttc";
    // Chemins de GET /api/projet/lots/{id}/suivi (SuiviLotDto à la racine).
    private static final String DECOMPTE_TOTAL_TTC = "$.colonnes.decomptes.totalTTC";
    private static final String FACTURE_TOTAL_TTC = "$.colonnes.factures.totalTTC";
    private static final String AVANCE_MARCHE = "$.avanceMarche.marche";
    private static final String AVANCE_VALIDEE = "$.avanceMarche.validee";
    private static final String RG_AJUSTE = "$.retenueGarantie.marcheAjuste";
    private static final String RG_FACTURES = "$.retenueGarantie.retenueFactures";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureLotFiche fiche;

    private AppelsProjet appels;
    private String jeton;
    private UUID projet;
    private UUID lot;
    private String codeLot;
    private RequestPostProcessor complet;

    @BeforeEach
    void setUp() {
        appels = new AppelsProjet(mockMvc);
        jeton = FixtureProjetLots.jeton();
        fiche.entitesPiecesLot();
        projet = lots.projet("PF6-" + jeton);
        UUID fournisseur = lots.fournisseur("FF6-" + jeton);
        codeLot = "LF6-" + jeton;
        lot = lots.lot(projet, codeLot, fournisseur);
        complet = decomptes.compte(projet, jeton + "P", DROIT_IMPRESSION);
    }

    // ------------------------------------------------------------------ appels

    private MockHttpServletResponse imprimer(RequestPostProcessor compte) throws Exception {
        decomptes.flush();
        return executer(mockMvc, get(IMPRESSION_LOT, lot, FICHE).with(compte)).getResponse();
    }

    private String texteFiche() throws Exception {
        MockHttpServletResponse r = imprimer(complet);
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    private Reponse ficheApi() throws Exception {
        return lireApi("");
    }

    private Reponse suiviApi() throws Exception {
        return lireApi("/suivi");
    }

    private Reponse lireApi(String suffixe) throws Exception {
        decomptes.flush();
        Reponse r = appels.lire(complet, AppelsProjet.LOTS + "/" + lot + suffixe);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    // Règle 2 : 2 décimales, virgule ; les séparateurs de milliers disparaissent avec compact().
    private static String montant(BigDecimal valeur) {
        return valeur.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    private static void imprimes(String texte, Reponse api, String... chemins) {
        SoftAssertions.assertSoftly(s -> {
            for (String chemin : chemins) {
                s.assertThat(texte).as(chemin).contains(montant(api.nombre(chemin)));
            }
        });
    }

    // ------------------------------------------------------------------ fixtures

    /** Bordereau 10 × 123,45 HT (TVA 20 %) = 1 234,50 / 1 481,40 ; devis retenu (marché) 1 200 / 1 440. */
    private UUID bordereauEtDevis() {
        UUID ligne = decomptes.ligneMarche(lot, 1, "10", PU, TVA);
        fiche.devisRetenu(lot, "DV-" + jeton, "1200", "1440");
        return ligne;
    }

    /** Décompte n° {@code numero} : {@code quantite} × 123,45 HT, TTC = à payer = {@code ttc}. */
    private UUID decompte(UUID ligneMarche, int numero, String quantite, String ttc) {
        BigDecimal m = new BigDecimal(ttc);
        UUID d = lots.decompte(lot, "26/F" + numero + "-" + jeton, numero, Map.of(TTC, m, A_PAYER, m));
        decomptes.ligne(d, ligneMarche, 1, quantite, "0", PU, TVA);
        return d;
    }

    /** Ligne d'historique du lot ({@code StrHistory.ObjectId}) ; date liée, jamais en littéral. */
    private void historique(String pkey, LocalDateTime date, String utilisateur, String etat) {
        decomptes.flush();
        jdbc.update("""
                        INSERT INTO StrHistory (PKey, DocDate, ObjectId, AdmUserDescription, StrStatusDescription)
                        VALUES (?, ?, ?, ?, ?)""",
                new Object[]{pkey, Timestamp.valueOf(date), lot.toString(), utilisateur, etat},
                new int[]{Types.VARCHAR, Types.TIMESTAMP, Types.VARCHAR, Types.NVARCHAR, Types.NVARCHAR});
    }

    // ------------------------------------------------------------------ PDF, droits (accept. 2, règles 7 et 8)

    // Accept. 2 / règle 8 : 200 application/pdf, inline fiche-<code lot>.pdf, %PDF, « FICHE LOT : <code> », « Edité le ».
    // Le lot n'a ni date, ni historique, ni bordereau : PDF valide quand même (règles 4, 5, 6).
    @Test
    void r8_fiche_pdfInline_nomDeFichier_titre() throws Exception {
        MockHttpServletResponse r = imprimer(complet);

        assertAll(
                () -> assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200),
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(r.getHeader("Content-Disposition")).contains("inline", "filename=\"fiche-" + codeLot + ".pdf\""),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(compact(textePdf(r.getContentAsByteArray())))
                        .contains(compact("FICHE LOT : " + codeLot), compact("Edité le")));
    }

    // Règle 7 : compte habilité au projet sans le droit toolPrint → 403 ; témoin (droit posé) → 200.
    @Test
    void r7_compteSansDroit_403_temoin200() throws Exception {
        RequestPostProcessor sansDroit = decomptes.compte(projet, jeton + "S");

        MockHttpServletResponse refus = imprimer(sansDroit);
        MockHttpServletResponse temoin = imprimer(complet);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(temoin.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200),
                () -> assertThat(refus.getStatus()).isEqualTo(403));
    }

    // ------------------------------------------------------------------ montants (règles 1, 2, 6)

    // Règle 1, témoin T1 : bordereau, devis, décompte facturé, règlement : GENERAL (marché, BDPF, ajusté, coût
    // prévisionnel, réglé, reste, coût réel) et SUIVI (décompté, facturé) imprimés = fiche API.
    @Test
    void r1_temoinT1_montantsGeneralEtSuivi_egauxALaFicheApi() throws Exception {
        UUID ligne = bordereauEtDevis();
        decompte(ligne, 1, "6", "888.84");
        UUID facture = fiche.factureLot(lot, "FA-" + jeton, "740.7", "888.84");
        lots.reglement(facture, "RG1-" + jeton, new BigDecimal("333.33"), null);

        Reponse api = ficheApi();
        assertAll("fixture",
                () -> assertThat(api.nombre(AJUSTE_HT)).isEqualByComparingTo("1234.50"),
                () -> assertThat(api.nombre(MARCHE_HT)).isEqualByComparingTo("1200"),
                () -> assertThat(api.nombre(PREVU_REGLE)).isEqualByComparingTo("333.33"));
        Reponse suivi = suiviApi();

        String texte = texteFiche();

        imprimes(texte, api, MARCHE_HT, MARCHE_TTC, AJUSTE_HT, AJUSTE_TTC, BDPF_HT, BDPF_TTC, PREVU_TOTAL_HT,
                PREVU_TOTAL_TTC, PREVU_NET, PREVU_REGLE, PREVU_RESTE, REEL_TOTAL_TTC);
        imprimes(texte, suivi, DECOMPTE_TOTAL_TTC, FACTURE_TOTAL_TTC);
    }

    // Règle 1, témoin T2 : décompte non facturé (facturé 0 dans l'API) : décompté et coût prévisionnel imprimés.
    @Test
    void r1_temoinT2_decompteNonFacture_decompteImprime() throws Exception {
        UUID ligne = bordereauEtDevis();
        decompte(ligne, 1, "4", "592.56");

        Reponse api = ficheApi();
        Reponse suivi = suiviApi();
        assertAll("fixture",
                () -> assertThat(suivi.nombre(FACTURE_TOTAL_TTC)).isZero(),
                () -> assertThat(suivi.nombre(DECOMPTE_TOTAL_TTC)).isPositive());

        String texte = texteFiche();

        imprimes(texte, suivi, DECOMPTE_TOTAL_TTC);
        imprimes(texte, api, AJUSTE_TTC, PREVU_TOTAL_TTC, PREVU_NET, PREVU_RESTE);
    }

    // Règles 1 et 6, témoin T3 : sans ligne de bordereau (marché ajusté 0) mais facturé : PDF valide, coût réel imprimé.
    @Test
    void r6_temoinT3_sansBordereau_pdfValide_coutReelImprime() throws Exception {
        fiche.factureLot(lot, "FT3-" + jeton, "500", "600");

        Reponse api = ficheApi();
        assertAll("fixture",
                () -> assertThat(api.nombre(AJUSTE_TTC)).isZero(),
                () -> assertThat(api.nombre(REEL_TOTAL_TTC)).isPositive());
        Reponse suivi = suiviApi();

        String texte = texteFiche();

        imprimes(texte, api, REEL_TOTAL_TTC);
        imprimes(texte, suivi, FACTURE_TOTAL_TTC);
    }

    // Règle 1, accept. 5 : lot avec avance (taux 10 %, pièce 246,90) et retenue de garantie : blocs SUIVI = fiche API.
    @Test
    void r1_avanceEtRetenueGarantie_montantsDeLaFicheApi() throws Exception {
        UUID ligne = bordereauEtDevis();
        decompte(ligne, 1, "6", "888.84");
        fiche.factureLot(lot, "FAV-" + jeton, "740.7", "888.84");
        fiche.avanceEtSignature(lot, new BigDecimal("0.1"), LocalDate.of(2031, 5, 17));
        fiche.avanceMarche(lot, "AV-" + jeton, "246.9");
        decomptes.poser("PrjMarket", lot, "WarrantyRatio", new BigDecimal("0.05"));

        Reponse suivi = suiviApi();
        assertAll("fixture",
                () -> assertThat(suivi.nombre(AVANCE_VALIDEE)).isEqualByComparingTo("246.90"),
                () -> assertThat(suivi.nombre(AVANCE_MARCHE)).isPositive(),
                () -> assertThat(suivi.nombre(RG_AJUSTE)).isPositive());

        imprimes(texteFiche(), suivi, AVANCE_MARCHE, AVANCE_VALIDEE, RG_AJUSTE, RG_FACTURES);
    }

    // ------------------------------------------------------------------ dates (règle 4)

    // Règle 4 : dates posées imprimées au jour (jj/mm/aaaa), sans heure : signature et 4 dates de la fiche étendue.
    @Test
    void r4_datesPosees_imprimeesAuJour() throws Exception {
        fiche.signature(lot, LocalDate.of(2031, 5, 17));
        fiche.datesNouvelles(lot, LocalDate.of(2031, 6, 3), LocalDate.of(2031, 7, 4), LocalDate.of(2031, 8, 5),
                LocalDate.of(2031, 9, 6));

        assertThat(texteFiche()).contains("17/05/2031", "03/06/2031", "04/07/2031", "05/08/2031", "06/09/2031")
                .doesNotContain("17/05/203100:00");
    }

    // ------------------------------------------------------------------ historique (règle 5)

    // Règle 5 : une ligne par StrHistory du lot, insérées dans le désordre, imprimées en DocDate croissante.
    @Test
    void r5_historique_triDateCroissante() throws Exception {
        String prefixe = UUID.randomUUID().toString().substring(0, 24);
        historique(prefixe + "000000000002", LocalDateTime.of(2031, 1, 10, 9, 0), "UtilB-" + jeton, "EtatB-" + jeton);
        historique(prefixe + "000000000003", LocalDateTime.of(2031, 1, 20, 9, 0), "UtilC-" + jeton, "EtatC-" + jeton);
        historique(prefixe + "000000000001", LocalDateTime.of(2031, 1, 5, 9, 0), "UtilA-" + jeton, "EtatA-" + jeton);

        assertThat(texteFiche()).containsSubsequence("UtilA-" + jeton, "05/01/2031", "EtatA-" + jeton,
                "UtilB-" + jeton, "10/01/2031", "EtatB-" + jeton, "UtilC-" + jeton, "20/01/2031", "EtatC-" + jeton);
    }

    // Règle 5 (réponse du manager n° 2) : même DocDate → départage par PKey croissante (UUID ne différant que du dernier groupe).
    @Test
    void r5_historique_datesEgales_departageParPKey() throws Exception {
        String prefixe = UUID.randomUUID().toString().substring(0, 24);
        LocalDateTime meme = LocalDateTime.of(2031, 2, 11, 10, 0);
        historique(prefixe + "000000000002", meme, "UtilY-" + jeton, "EtatY-" + jeton);
        historique(prefixe + "000000000001", meme, "UtilX-" + jeton, "EtatX-" + jeton);

        assertThat(texteFiche()).containsSubsequence("EtatX-" + jeton, "EtatY-" + jeton);
    }

    // Règle 5 / accept. 4 : utilisateur absent (AdmUserDescription NULL) → 200, la date et l'état sont imprimés.
    @Test
    void r5_historique_utilisateurNull_etatImprime() throws Exception {
        String prefixe = UUID.randomUUID().toString().substring(0, 24);
        historique(prefixe + "000000000001", LocalDateTime.of(2031, 3, 12, 8, 0), null, "EtatN-" + jeton);

        assertThat(texteFiche()).containsSubsequence("12/03/2031", "EtatN-" + jeton);
    }

    // Règle 5 : lot sans historique → 200, en-tête du tableau seul (Utilisateur, Date, Etat).
    @Test
    void r5_lotSansHistorique_enTeteSeul() throws Exception {
        assertThat(texteFiche()).containsSubsequence("Utilisateur", "Date", "Etat");
    }

    // ------------------------------------------------------------------ blocs 6b-2 (règle 8, décision 1)

    // Règle 8, amendé par 6b-2 (accept. 1, accord du user 18/12) : les blocs Retenues, OPTIONS et Résiliation sont
    // imprimés, libellés du modèle fautes comprises (« décénale », « Bloquer de la restitution »).
    @Test
    void r8_blocs6b2_presents() throws Exception {
        assertThat(texteFiche()).contains(compact("FICHE LOT : " + codeLot), compact("Compte prorata"),
                compact("Assurance décénale"), compact("Assurance TRC"), compact("Retenue forfaitaire"), "OPTIONS",
                compact("Résiliation"), compact("Bloquer de la restitution de la retenue de garantie"));
    }
}
