package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.dto.projet.BlocRetenueDto.PartRetenueDto;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotFiche;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import com.tsix.immocrm.fixtures.LectureExport;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.A_PAYER;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.RG;
import static com.tsix.immocrm.fixtures.FixtureProjetLots.TTC;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Fiche lot, blocs Retenues, OPTIONS et Résiliation — FEATURE-imp6-impression-lots.md, IMP-6b-2 (règles 1 à 9, tests
 * d'acceptation 2 à 8). Montants lus dans {@code GET /api/projet/lots/{id}} et {@code /suivi}, jamais recalculés ici ;
 * cases OPTIONS selon la liaison réelle du modèle (réponse du manager n° 2), coche = {@code [X]} sur la ligne du libellé.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotFicheBlocsTest {

    private static final String IMPRESSION_LOT = "/api/projet/lots/{id}/impressions/{code}.pdf";
    private static final String COCHE = "[X]";

    // Chemins de GET /api/projet/lots/{id}/suivi.
    private static final String PRORATA = "$.retenues.compteProrata";
    private static final String DEC = "$.retenues.assuranceDecennale";
    private static final String TRC = "$.retenues.assuranceTrc";
    private static final String DROITE_DECOMPTE = "$.retenues.decompte.";
    private static final String DROITE_FACTURE = "$.retenues.facture.";
    private static final String DECOMPTE = ".decompte";
    private static final String FACTURE = ".facture";
    private static final String TOTAL = ".total";
    private static final String AVENANT = ".avenant";
    private static final String TAUX = ".taux";
    private static final String CONFIDENTIELLE = ".confidentielle";
    private static final String ASSURANCE_ESTIMEE = ".assuranceEstimee";
    private static final String MARCHE_AJUSTE = ".marcheAjuste";
    private static final String RETENUES = "retenues";
    private static final String FORFAITAIRE = "retenueForfaitaire";
    private static final String BLOCAGE = "blocageRg";
    private static final String FIXTURE = "fixture";

    private static final String PROPORTION = "ProportionAmount";
    private static final String INS_DEC = "InsuranceDECAmount";
    private static final String INS_TRC = "InsuranceTRCAmount";
    private static final String PRJ_MARKET = "PrjMarket";
    private static final String BUY_DOCUMENT = "BuyDocument";

    // Libellés du modèle, fautes comprises (règle 3).
    private static final String TITRE_DEC = "Assurance décénale";
    private static final String TITRE_RESILIATION = "Résiliation";
    private static final String TITRE_OPTIONS = "OPTIONS";
    private static final String AVEC_DECOMPOSITION = "Avec décomposition";
    private static final String REMISE = "Appliquer le remise sur les travaux supplémentaires";
    private static final String RETENUE_TRAVAUX = "Appliquer le retenue sur les travaux supplémentaires";
    private static final String BLOQUER = "Bloquer de la restitution de la retenue de garantie";
    private static final String MULTI = "Multi-fournisseurs";
    private static final String QUANTITES = "Saisie des décomptes basée sur les quantités exécutées (sinon sur le cumul)";
    private static final String AVANCEMENT = "Possibilité de saisir l'avancement (sinon le coefficient ) par ligne de décompte";
    private static final List<String> CASES = List.of(AVEC_DECOMPOSITION, REMISE, RETENUE_TRAVAUX, BLOQUER, MULTI, QUANTITES,
            AVANCEMENT);
    private static final String MANAGE_PRORATA = "ManageProrata";

    @Autowired private MockMvc mockMvc;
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
        projet = lots.projet("PB6-" + jeton);
        UUID fournisseur = lots.fournisseur("FB6-" + jeton);
        codeLot = "LB6-" + jeton;
        lot = lots.lot(projet, codeLot, fournisseur);
        complet = decomptes.compte(projet, jeton + "B", DROIT_IMPRESSION);
    }

    // ------------------------------------------------------------------ appels

    private MockHttpServletResponse imprimer() throws Exception {
        decomptes.flush();
        return executer(mockMvc, get(IMPRESSION_LOT, lot, "fiche").with(complet)).getResponse();
    }

    private String texteBrut() throws Exception {
        MockHttpServletResponse r = imprimer();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return textePdf(r.getContentAsByteArray());
    }

    private String texteFiche() throws Exception {
        return compact(texteBrut());
    }

    private Reponse lireApi(String suffixe) throws Exception {
        decomptes.flush();
        Reponse r = appels.lire(complet, AppelsProjet.LOTS + "/" + lot + suffixe);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    // Règle 5 : 2 décimales, virgule ; les séparateurs de milliers disparaissent avec compact().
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

    // Q1 : le « Total » d'une part = PartRetenueDto.cumul() (un seul calcul, côté production).
    private static BigDecimal cumul(Reponse suivi, String part) {
        return new PartRetenueDto(suivi.nombre(part + AVENANT), suivi.nombre(part + TOTAL)).cumul();
    }

    private static BigDecimal bd(String valeur) {
        return new BigDecimal(valeur);
    }

    // ------------------------------------------------------------------ fixtures

    /**
     * Lot aux trois blocs remplis, avenant non nul (Total ≠ Montant) : bordereau 10 × 123,45 HT, taux prorata 1,37 %,
     * DEC 1,13 % (quote-part 57,31), TRC 0,71 %, avance 12,25 % ; décompte, avenant, facture et facture d'avenant portant
     * chacun prorata/DEC/TRC ; retenue forfaitaire 36,53 ; RG bloquée (décompte 83,17, facture 64,29).
     */
    private void retenuesCompletes() {
        decomptes.ligneMarche(lot, 1, "10", "123.45", "0.2");
        fiche.ligneEstimative(lot, "EST-" + jeton, "8", "131.17");
        decomptes.poser(PRJ_MARKET, lot, "ProportionRatio", bd("0.0137"), "InsuranceDECRatio", bd("0.0113"),
                "InsuranceDECAmount", bd("57.31"), "InsuranceTRCRatio", bd("0.0071"), "AdvanceRatio", bd("0.1225"),
                "BlokWarrantyRestitution", true);
        UUID d = lots.decompte(lot, "26/R-" + jeton, 1, Map.of(TTC, bd("1200"), RG, bd("83.17"), A_PAYER, bd("1000")));
        decomptes.poser("PrjWorkingOut", d, PROPORTION, bd("48.17"), INS_DEC, bd("36.29"), INS_TRC, bd("24.83"));
        fiche.retenueForfaitaire(d, "36.53");
        UUID avenant = fiche.avenant(lot, "AVR-" + jeton, "500", "100", "600");
        decomptes.poser("PrjClause", avenant, PROPORTION, bd("7.13"), INS_DEC, bd("5.27"), INS_TRC, bd("3.91"));
        UUID facture = fiche.factureLot(lot, "FR-" + jeton, "800", "960");
        decomptes.poser(BUY_DOCUMENT, facture, PROPORTION, bd("15.43"), INS_DEC, bd("11.59"), INS_TRC, bd("9.67"),
                "WarrantyAmount", bd("64.29"));
        UUID factureAvenant = fiche.factureAvenant(lot, avenant, "FAR-" + jeton, "250", "300");
        decomptes.poser(BUY_DOCUMENT, factureAvenant, PROPORTION, bd("2.19"), INS_DEC, bd("1.73"), INS_TRC, bd("1.61"));
    }

    private Reponse suiviRetenuesCompletes() throws Exception {
        retenuesCompletes();
        Reponse suivi = lireApi("/suivi");
        assertAll(FIXTURE,
                () -> assertThat(suivi.nombre(PRORATA + DECOMPTE + TOTAL)).isPositive(),
                () -> assertThat(suivi.nombre(PRORATA + DECOMPTE + AVENANT)).isPositive(),
                () -> assertThat(suivi.nombre(PRORATA + FACTURE + TOTAL)).isPositive(),
                () -> assertThat(suivi.nombre(PRORATA + FACTURE + AVENANT)).isPositive(),
                () -> assertThat(suivi.nombre(DEC + DECOMPTE + AVENANT)).isPositive(),
                () -> assertThat(suivi.nombre(TRC + FACTURE + AVENANT)).isPositive(),
                () -> assertThat(suivi.nombre(DEC + MARCHE_AJUSTE)).isPositive(),
                () -> assertThat(suivi.nombre(DROITE_DECOMPTE + FORFAITAIRE)).isPositive(),
                () -> assertThat(suivi.nombre(DROITE_DECOMPTE + BLOCAGE)).isPositive(),
                () -> assertThat(suivi.nombre(DROITE_DECOMPTE + RETENUES)).isPositive());
        return suivi;
    }

    // ------------------------------------------------------------------ Retenues (règles 1, 2, 4 ; accept. 2, 3, 6, 8)

    // Règle 1 / accept. 2-3 : colonne gauche (taux, quote-part, Est.de base, confidentielle, marché ajusté) = /suivi ;
    // « Est.de base » du prorata = tauxAvance de la fiche (règle 2, parité).
    @Test
    void r1_retenuesColonneGauche_egalesAuSuivi_estBaseProrataEgalTauxAvance() throws Exception {
        Reponse suivi = suiviRetenuesCompletes();
        Reponse detail = lireApi("");
        assertThat(detail.nombre("$.tauxAvance")).as(FIXTURE).isEqualByComparingTo("12.25");

        String texte = texteFiche();

        imprimes(texte, suivi, PRORATA + TAUX, PRORATA + CONFIDENTIELLE, PRORATA + MARCHE_AJUSTE,
                DEC + TAUX, DEC + ".quotePart", DEC + ASSURANCE_ESTIMEE, DEC + MARCHE_AJUSTE,
                TRC + TAUX, TRC + ".estBase", TRC + ASSURANCE_ESTIMEE, TRC + MARCHE_AJUSTE);
        imprimes(texte, detail, "$.tauxAvance");
    }

    // Règle 1 / accept. 2-3, 8 : colonnes centrales Montant et Avenant (décompté et facturé) = /suivi, hors avenant
    // décompté du prorata (règle 4, test dédié).
    @Test
    void r1_retenuesMontantsEtAvenants_egauxAuSuivi() throws Exception {
        Reponse suivi = suiviRetenuesCompletes();

        imprimes(texteFiche(), suivi, PRORATA + DECOMPTE + TOTAL, PRORATA + FACTURE + TOTAL, PRORATA + FACTURE + AVENANT,
                DEC + DECOMPTE + TOTAL, DEC + DECOMPTE + AVENANT, DEC + FACTURE + TOTAL, DEC + FACTURE + AVENANT,
                TRC + DECOMPTE + TOTAL, TRC + DECOMPTE + AVENANT, TRC + FACTURE + TOTAL, TRC + FACTURE + AVENANT);
    }

    // Règle 1, Q1 : Total = PartRetenueDto.cumul() (Montant + Avenant), avenant non nul : six Totaux imprimés.
    @Test
    void r1_retenuesTotal_egalCumulDeLaPart_avenantNonNul() throws Exception {
        Reponse suivi = suiviRetenuesCompletes();

        String texte = texteFiche();

        SoftAssertions.assertSoftly(s -> {
            for (String part : List.of(PRORATA + DECOMPTE, PRORATA + FACTURE, DEC + DECOMPTE, DEC + FACTURE, TRC + DECOMPTE,
                    TRC + FACTURE)) {
                s.assertThat(texte).as(part).contains(montant(cumul(suivi, part)));
            }
        });
    }

    // Règle 4 / accept. 6 : la case Avenant décompté du prorata imprime le Total facturé du prorata (deux fois imprimé) ;
    // l'avenant décompté réel du prorata (7,13) n'apparaît nulle part.
    @Test
    void r4_avenantDecompteProrata_imprimeTotalFactureProrata() throws Exception {
        Reponse suivi = suiviRetenuesCompletes();
        String totalFacture = montant(cumul(suivi, PRORATA + FACTURE));
        String avenantDecompte = montant(suivi.nombre(PRORATA + DECOMPTE + AVENANT));
        assertThat(avenantDecompte).as(FIXTURE).isNotEqualTo(totalFacture);

        String texte = texteFiche();

        int occurrences = texte.split(Pattern.quote(totalFacture), -1).length - 1;
        assertAll(
                () -> assertThat(occurrences).as("Total facturé + Avenant décompté du prorata").isGreaterThanOrEqualTo(2),
                () -> assertThat(texte).doesNotContain(avenantDecompte));
    }

    // Règle 1 / accept. 3, 8 : colonne droite (forfaitaire, bloquage RG, pénalité avance, retenues) décompté et facturé,
    // pénalités RG et compte prorata côté facturé = /suivi.
    @Test
    void r1_retenuesColonneDroite_egaleAuSuivi() throws Exception {
        Reponse suivi = suiviRetenuesCompletes();

        imprimes(texteFiche(), suivi, DROITE_DECOMPTE + FORFAITAIRE, DROITE_FACTURE + FORFAITAIRE,
                DROITE_DECOMPTE + BLOCAGE, DROITE_FACTURE + BLOCAGE, DROITE_DECOMPTE + "penaliteAvance",
                DROITE_FACTURE + "penaliteAvance", DROITE_DECOMPTE + RETENUES, DROITE_FACTURE + RETENUES,
                DROITE_FACTURE + "penaliteCompteProrata", DROITE_FACTURE + "penaliteRg");
    }

    // Règle 3 : libellés du bloc Retenues tels que le modèle, fautes comprises.
    @Test
    void r3_libellesRetenues_fautesComprises() throws Exception {
        String texte = texteFiche();

        SoftAssertions.assertSoftly(s -> {
            for (String libelle : List.of("Compte prorata", TITRE_DEC, "Assurance TRC", "Décompté", "Facturé", "Cote-part",
                    "Est.de base", "Confidentielle", "Marché ajusté", "Montant", "Avenant", "Total", "Retenue forfaitaire",
                    "Pénalité compte prorata", "Pénalité RG", "Bloquage RG", "Pénalité avance")) {
                s.assertThat(texte).as(libelle).contains(compact(libelle));
            }
        });
    }

    // ------------------------------------------------------------------ OPTIONS (règles 3, 5, 6 ; accept. 4)

    // Règle 5 / accept. 4 : variation dans la masse, appros, TVA en %, total des points entier, après leur libellé.
    @Test
    void r5_optionsValeurs_egalesALaFicheApi() throws Exception {
        decomptes.poser(PRJ_MARKET, lot, "MassChangeRatio", bd("0.1235"), "StockPileRatio", bd("0.9575"),
                "TotalPoints", 12347, "DefaultVat", bd("0.1475"));
        Reponse detail = lireApi("");
        assertAll(FIXTURE,
                () -> assertThat(detail.nombre("$.variationMassePct")).isEqualByComparingTo("12.35"),
                () -> assertThat(detail.nombre("$.tauxRemboursementApproPct")).isEqualByComparingTo("95.75"),
                () -> assertThat(detail.nombre("$.tvaDefaut")).isEqualByComparingTo("14.75"));

        String texte = texteFiche();

        String options = compact(TITRE_OPTIONS);
        SoftAssertions.assertSoftly(s -> {
            s.assertThat(texte).containsSubsequence(options, compact("Variation dans la masse"),
                    montant(detail.nombre("$.variationMassePct")));
            s.assertThat(texte).containsSubsequence(options, compact("Taux de remboursement des  appros"),
                    montant(detail.nombre("$.tauxRemboursementApproPct")));
            s.assertThat(texte).containsSubsequence(options, compact("Total des points pour la décomposition"), "12347");
            s.assertThat(texte).containsSubsequence(options, "TVA", montant(detail.nombre("$.tvaDefaut")));
        });
    }

    static Stream<Arguments> liaisonsDesCases() {
        return Stream.of(
                Arguments.of("WithMarketView", Set.of(AVEC_DECOMPOSITION)),
                Arguments.of(MANAGE_PRORATA, Set.of(REMISE)),
                Arguments.of("ApplyDiscountOnAdditionalWork", Set.of(RETENUE_TRAVAUX)),
                Arguments.of("ApplyWithholdingTaxOnAdditionalWork", Set.of(BLOQUER, MULTI)),
                Arguments.of("AchievmentBasedOnQuantity", Set.of(QUANTITES)),
                Arguments.of("CanEditWorkingOutLineByAchivement", Set.of(AVANCEMENT)),
                Arguments.of("IsMultiSupplier", Set.<String>of()),
                Arguments.of("BlokWarrantyRestitution", Set.<String>of()),
                Arguments.of("ExecutedQuantityBasedInsert", Set.<String>of()));
    }

    // Règles 3, 6 / accept. 4, réponse du manager n° 2 : une seule colonne à vrai ; la coche est imprimée en face des
    // libellés liés à cette colonne dans le modèle (pas selon le libellé), les 7 libellés toujours imprimés.
    @ParameterizedTest(name = "{0}")
    @MethodSource("liaisonsDesCases")
    void r6_optionsCases_cocheSelonLaColonneLiee(String colonne, Set<String> cochees) throws Exception {
        if (MANAGE_PRORATA.equals(colonne)) {
            decomptes.poser("PrjProject", projet, "ManageProrataPrjMarketId", lot.toString());
            assertThat(lireApi("/suivi").valeur("$.retenueGarantie.gestionnaireCompteProrata")).as(FIXTURE).isEqualTo(true);
        } else {
            decomptes.poser(PRJ_MARKET, lot, colonne, true);
        }

        String brut = texteBrut();

        List<String> lignes = brut.lines().map(LectureExport::compact).toList();
        String texte = compact(brut);
        SoftAssertions.assertSoftly(s -> {
            for (String libelle : CASES) {
                s.assertThat(texte).as("libellé imprimé").contains(compact(libelle));
                s.assertThat(coche(lignes, libelle)).as(libelle).isEqualTo(cochees.contains(libelle));
            }
        });
    }

    // Vrai si une ligne portant le début du libellé porte aussi la coche.
    private static boolean coche(List<String> lignes, String libelle) {
        String complet = compact(libelle);
        String debut = complet.substring(0, Math.min(18, complet.length()));
        return lignes.stream().anyMatch(l -> l.contains(debut) && l.contains(COCHE));
    }

    // ------------------------------------------------------------------ Résiliation (règle 7 ; accept. 5)

    // Règle 7 / accept. 5 : date au jour et cause imprimées dans le bloc Résiliation, avant AUTRES.
    @Test
    void r7_resiliation_dateEtCauseImprimees() throws Exception {
        String cause = "CauseRes-" + jeton;
        fiche.resiliationEtAutres(lot, LocalDate.of(2031, 11, 14), cause, "", "");

        assertThat(texteFiche()).contains(compact(TITRE_RESILIATION), "14/11/2031", cause).doesNotContain("14/11/203100:00");
    }

    // Règle 7 / accept. 5 : lot sans résiliation → bloc imprimé quand même (titre, Date, Cause).
    @Test
    void r7_sansResiliation_blocPresentBlanc() throws Exception {
        assertThat(texteFiche()).contains(compact(TITRE_RESILIATION), "Cause");
    }

    // ------------------------------------------------------------------ ordre, blancs (règles 8, 9 ; accept. 7)

    // Règle 8 : OPTIONS et Résiliation après DATES, avant AUTRES. Titres de section seulement : l'extraction PDF sort le
    // contenu des tableaux après les paragraphes de la page, la position du tableau Retenues n'y est pas lisible.
    @Test
    void r8_ordreDesBlocs() throws Exception {
        assertThat(texteFiche()).containsSubsequence("SUIVI", "DATES", TITRE_OPTIONS, compact(TITRE_RESILIATION), "AUTRES");
    }

    // Règles 2, 9 / accept. 7 : lot sans ratio (taux NULL), sans bordereau mais facturé : 200, %PDF, trois blocs présents.
    @Test
    void r9_lotSansRatiosNiBordereau_pdfValide() throws Exception {
        fiche.factureLot(lot, "FB9-" + jeton, "500", "600");

        MockHttpServletResponse r = imprimer();

        assertAll(
                () -> assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(compact(textePdf(r.getContentAsByteArray())))
                        .contains(compact(TITRE_DEC), TITRE_OPTIONS, compact(TITRE_RESILIATION)));
    }
}
