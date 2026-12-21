package com.tsix.immocrm.controller.projet;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture;
import com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.Ligne;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.GROUPES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.GROUPES_ESTIMATIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_DEFINITIF;
import static com.tsix.immocrm.fixtures.FixtureBordereauxEcriture.LIGNES_ESTIMATIF;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.FixtureImpressionsDecompte.DROIT_IMPRESSION;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.GENRES;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * IMP-6c : les 4 bordereaux de prix PDF d'un lot — FEATURE-imp6-impression-lots.md « IMP-6c — SPEC COMPLÈTE », règles
 * 1 à 10, cas 1 à 8, et « Réponses du manager (21/12, 6c) » (PU et totaux du xlsx LC2, ordre racine par Sorting, libellés
 * Arpent). Les montants attendus viennent de {@code GET …/bordereau} / {@code …/bordereau-estimatif} (règle 6) ; le texte
 * du PDF est lu sans blancs ({@code compact}), montants à 2 décimales avec virgule (comme 6b).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotBordereauTest {

    private static final String LISTE = "/api/projet/lots/{id}/impressions";
    private static final String IMPRESSION = "/api/projet/lots/{id}/impressions/{code}.pdf";
    // Codes d'impression ; les deux premiers sont aussi les routes JSON du bordereau (GET /lots/{id}/<route>).
    private static final String BORDEREAU = "bordereau";
    private static final String ESTIMATIF = "bordereau-estimatif";
    private static final String VIERGE = "bordereau-vierge";
    private static final String ESTIMATIF_VIERGE = "bordereau-estimatif-vierge";
    private static final String FICHE = "fiche";
    private static final String COMPARATIF = "comparatif";
    private static final String ETAT_PAIEMENTS = "etat-paiements";

    private static final String TOTAL_HT = "$.totaux.totalHT";
    private static final String TOTAL_TVA = "$.totaux.totalTVA";
    private static final String TOTAL_TTC = "$.totaux.totalTTC";
    private static final String TOTAL_HT_LIGNE = "totalHT";
    private static final String PU_HT = "prixUnitaireHT";
    private static final String GROUPE = "Groupe ";
    private static final String LIGNE = "Ligne ";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin : %s";
    private static final String TVA_LOT = "0.2";

    private static final String TYPE_RAPPORT = "Yes.Prj.Front.Market.MarketMonitoring";
    private static final String TYPE_RAPPORT_LIGNES = "Yes.Prj.Front.Market.MarketLineMonitoring";
    private static final String TYPE_RAPPORT_ESTIMATIF = "Yes.Prj.Front.Market.MarketLineMonitoringEstimation";
    // Absentes de yesRemsTest et de la CI : créées dans la transaction du test (modèle ImpressionsLotListeTest).
    private static final String TABLE_RAPPORTS = """
            IF OBJECT_ID('dbo.AdmReportData', 'U') IS NULL
            CREATE TABLE dbo.AdmReportData (
                PKey uniqueidentifier NOT NULL PRIMARY KEY, Code nvarchar(255) NULL, Description nvarchar(255) NULL,
                [Type] nvarchar(1000) NULL, IsSystem bit NULL, Sorting int NULL, GroupName nvarchar(255) NULL,
                CfgImageId uniqueidentifier NULL, CategoryId uniqueidentifier NULL, Category nvarchar(255) NULL,
                OpenBeeSendActivated bit NULL, OpenBeeFolderId int NULL)""";
    private static final String TABLE_STR_REPORT = """
            IF OBJECT_ID('dbo.StrReport', 'U') IS NULL
            CREATE TABLE dbo.StrReport (
                PKey uniqueidentifier NOT NULL PRIMARY KEY, AdmReportId uniqueidentifier NULL, Code nvarchar(255) NULL,
                Description nvarchar(255) NULL, StrConfigEntityId uniqueidentifier NULL)""";
    private static final String TABLE_STR_STATUS_REPORT = """
            IF OBJECT_ID('dbo.StrStatusReport', 'U') IS NULL
            CREATE TABLE dbo.StrStatusReport (
                PKey uniqueidentifier NOT NULL PRIMARY KEY, StrReportId uniqueidentifier NULL, StrStatusId uniqueidentifier NULL)""";

    /** Rapport OMRAN (PKey, Sorting et Type de yesRemsProd). */
    private record Rapport(String code, String pkey, int ordre, String type) {
    }

    private static final List<Rapport> RAPPORTS_EXISTANTS = List.of(
            new Rapport("PrjMarketFiche", "48746166-7A2D-4324-977C-9CE51D363EE0", 0, TYPE_RAPPORT),
            new Rapport("PrjMarketWorkingOutComparaison", "1A654F23-4601-43A7-A1FC-DA045EB9DAC5", 1, TYPE_RAPPORT),
            new Rapport("PrjMarketBalanceSheet", "00CCC62A-D34B-4E3C-A303-EFC0EC8EB1FE", 200, TYPE_RAPPORT));
    private static final List<Rapport> RAPPORTS_BORDEREAUX = List.of(
            new Rapport("PrjMarketPriceSchedule", "56C9813F-8E99-4424-8F54-68A1E00B3347", 100, TYPE_RAPPORT_LIGNES),
            new Rapport("PrjMarketPriceScheduleEmpty", "46DFAE95-CD30-4FA6-9FBB-D08F32099EEE", 200, TYPE_RAPPORT_LIGNES),
            new Rapport("PrjMarketPriceScheduleEstimation", "A95971C2-ECD0-4741-893B-BF2A6FD34CE2", 10,
                    TYPE_RAPPORT_ESTIMATIF),
            new Rapport("PrjMarketPriceScheduleEmptyEstimation", "86791A42-EECC-4660-9A91-FFE33B63BE75", 20,
                    TYPE_RAPPORT_ESTIMATIF));

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager em;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private FixtureBordereauxEcriture b;

    private AppelsProjet appels;
    private String jeton;
    private UUID projet;
    private UUID statut;
    private UUID categorie;
    private RequestPostProcessor complet;
    private RequestPostProcessor admin;

    @BeforeEach
    void setUp() {
        appels = new AppelsProjet(mockMvc);
        jeton = FixtureProjetLots.jeton();
        parite.genresDeLot();
        b.tableVentilation();
        projet = lots.projet("PB6-" + jeton);
        statut = parite.statut(ENTREPRENEURS, "BDP-I6-" + jeton);
        categorie = b.categorie("BC6-" + jeton);
        complet = decomptes.compte(projet, jeton + "C", DROIT_IMPRESSION);
        admin = connecte(parite.administrateur("lot.b6." + jeton, projet), "Administrateur");
    }

    // ------------------------------------------------------------------ fixtures

    private UUID lot(String code) {
        UUID lot = parite.lot(projet, code + "-" + jeton, ENTREPRENEURS, statut);
        b.defauts(lot, TVA_LOT, categorie);
        return lot;
    }

    private UUID chapitre(String table, UUID lot, UUID parent, int ordre, String code) {
        return b.groupe(table, lot, parent, ordre, code, false);
    }

    private void ligne(String table, UUID lot, UUID chapitre, int ordre, String code, String quantite, String pu) {
        b.ligne(table, new Ligne(lot, chapitre, ordre, code, quantite, pu, categorie, false));
    }

    /** Lot A (témoin 22/00019) : RDC 6 500,50 ; ET1 11 027,77 ; ET2 3 167,25 ; 1 ligne sans chapitre 999,99. */
    private UUID lotAvecChapitres() {
        UUID lot = lot("LBA");
        UUID rdc = chapitre(GROUPES_DEFINITIF, lot, null, 1, "RDC");
        UUID et1 = chapitre(GROUPES_DEFINITIF, lot, null, 2, "ET1");
        UUID et2 = chapitre(GROUPES_DEFINITIF, lot, null, 3, "ET2");
        ligne(LIGNES_DEFINITIF, lot, rdc, 1, "R1", "2", "1000.25");
        ligne(LIGNES_DEFINITIF, lot, rdc, 2, "R2", "3", "1500");
        ligne(LIGNES_DEFINITIF, lot, et1, 1, "E11", "4", "812.5");
        ligne(LIGNES_DEFINITIF, lot, et1, 2, "E12", "1", "7777.77");
        ligne(LIGNES_DEFINITIF, lot, et2, 1, "E21", "5", "333.33");
        ligne(LIGNES_DEFINITIF, lot, et2, 2, "E22", "6", "250.1");
        ligne(LIGNES_DEFINITIF, lot, null, 4, "L0", "1", "999.99");
        return lot;
    }

    /** Lot B (témoin 21/00001) : 3 chapitres, 6 lignes, 14 390 000,00 HT (7 000 000 / 3 990 000 / 3 400 000). */
    private UUID lotGrosMontants() {
        UUID lot = lot("LBB");
        UUID g1 = chapitre(GROUPES_DEFINITIF, lot, null, 1, "GB1");
        UUID g2 = chapitre(GROUPES_DEFINITIF, lot, null, 2, "GB2");
        UUID g3 = chapitre(GROUPES_DEFINITIF, lot, null, 3, "GB3");
        ligne(LIGNES_DEFINITIF, lot, g1, 1, "B11", "1", "5000000");
        ligne(LIGNES_DEFINITIF, lot, g1, 2, "B12", "2", "1000000");
        ligne(LIGNES_DEFINITIF, lot, g2, 1, "B21", "3", "1200000");
        ligne(LIGNES_DEFINITIF, lot, g2, 2, "B22", "1", "390000");
        ligne(LIGNES_DEFINITIF, lot, g3, 1, "B31", "4", "500000");
        ligne(LIGNES_DEFINITIF, lot, g3, 2, "B32", "10", "140000");
        return lot;
    }

    /** Lot C (témoin 21/00002) : 0 ligne définitive, 2 estimatives = 2 100 000 HT ; estimation manuelle 4 166 666,67. */
    private UUID lotEstimatifSeul() {
        UUID lot = lot("LBC");
        ligne(LIGNES_ESTIMATIF, lot, null, 1, "C1", "1", "1500000");
        ligne(LIGNES_ESTIMATIF, lot, null, 2, "C2", "2", "300000");
        decomptes.poser("PrjMarket", lot, "EstimatedPriceHTManual", new BigDecimal("4166666.67"),
                "EstimatedPriceTTCManual", new BigDecimal("4999999.99"));
        return lot;
    }

    // ------------------------------------------------------------------ appels

    private MockHttpServletResponse imprimer(RequestPostProcessor qui, UUID lot, String code) throws Exception {
        decomptes.flush();
        return executer(mockMvc, get(IMPRESSION, lot, code).with(qui)).getResponse();
    }

    private MockHttpServletResponse lister(RequestPostProcessor qui, UUID lot) throws Exception {
        decomptes.flush();
        return executer(mockMvc, get(LISTE, lot).with(qui)).getResponse();
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    /** Texte compact du PDF ; échoue si l'impression ne rend pas 200. */
    private String texte(UUID lot, String code) throws Exception {
        MockHttpServletResponse r = imprimer(complet, lot, code);
        assertThat(r.getStatus()).as("%s : %s", code, corps(r)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    /** {@code GET /lots/{id}/bordereau} ou {@code …/bordereau-estimatif}, source unique des montants (règle 6). */
    private Reponse dto(UUID lot, String route) throws Exception {
        decomptes.flush();
        Reponse r = appels.lire(admin, AppelsProjet.LOTS + "/" + lot + "/" + route);
        assertThat(r.statut()).as(r.corps()).isEqualTo(200);
        return r;
    }

    // Règle 10 / comme 6b : 2 décimales, virgule ; les séparateurs de milliers disparaissent avec compact().
    private static String montant(BigDecimal valeur) {
        return valeur.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    private static String montant(String valeur) {
        return montant(new BigDecimal(valeur));
    }

    private static BigDecimal nb(Object valeur) {
        return new BigDecimal(String.valueOf(valeur));
    }

    private static List<Map<String, Object>> lignesDto(Reponse dto) {
        return JsonPath.read(dto.corps(), "$.lignes[*]");
    }

    private static List<String> pied(Reponse dto) {
        return List.of(montant(dto.nombre(TOTAL_HT)), montant(dto.nombre(TOTAL_TVA)), montant(dto.nombre(TOTAL_TTC)));
    }

    /** Règle 4 recalculée côté test depuis le DTO : Σ totalHT des lignes du chapitre et de ses descendants. */
    private static Map<String, BigDecimal> totauxChapitres(Reponse dto) {
        List<Map<String, Object>> groupes = JsonPath.read(dto.corps(), "$.groupes[*]");
        Map<String, String> parents = new HashMap<>();
        Map<String, BigDecimal> totaux = new HashMap<>();
        for (Map<String, Object> g : groupes) {
            Object parent = g.get("parentId");
            parents.put(String.valueOf(g.get("id")), parent == null ? null : String.valueOf(parent));
            totaux.put(String.valueOf(g.get("id")), BigDecimal.ZERO);
        }
        for (Map<String, Object> l : lignesDto(dto)) {
            String groupe = l.get("groupeId") == null ? null : String.valueOf(l.get("groupeId"));
            while (groupe != null && totaux.containsKey(groupe)) {
                totaux.merge(groupe, nb(l.get(TOTAL_HT_LIGNE)), BigDecimal::add);
                groupe = parents.get(groupe);
            }
        }
        return totaux;
    }

    /** Montants imprimables d'un bordereau selon le DTO : PU et Total HT de chaque ligne, Total HT de chapitre, pied. */
    private static List<String> montantsDuDto(Reponse dto) {
        List<String> montants = new ArrayList<>();
        for (Map<String, Object> l : lignesDto(dto)) {
            montants.add(montant(nb(l.get(PU_HT))));
            montants.add(montant(nb(l.get(TOTAL_HT_LIGNE))));
        }
        totauxChapitres(dto).values().forEach(t -> montants.add(montant(t)));
        montants.addAll(pied(dto));
        return montants;
    }

    // ------------------------------------------------------------------ PDF 200 (cas 4, décision 1)

    // Décision 1 / 6a accept. 2 : chaque code rend 200 application/pdf inline « <code>-<code lot>.pdf », corps %PDF.
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {BORDEREAU, VIERGE, ESTIMATIF, ESTIMATIF_VIERGE})
    void d1_chaqueCode_200_pdfInline_nomDeFichier(String code) throws Exception {
        UUID lot = lotAvecChapitres();

        MockHttpServletResponse r = imprimer(complet, lot, code);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(r.getHeader("Content-Disposition")).startsWith("inline")
                        .contains("filename=\"" + code + "-LBA-" + jeton + ".pdf\""));
    }

    // Table « Titre » + en-tête 6b : le bordereau définitif porte « BORDEREAU DES PRIX », le code du lot et « Edité le ».
    @Test
    void titre_bordereauDesPrix_codeLot_editeLe() throws Exception {
        UUID lot = lotAvecChapitres();

        assertThat(texte(lot, BORDEREAU)).contains(compact("BORDEREAU DES PRIX"), "LBA-" + jeton, compact("Edité le"));
    }

    // Cas 4 / règle 7 : lot sans aucune ligne → 200 %PDF, pied 0,00 (définitif et estimatif non vierges).
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {BORDEREAU, ESTIMATIF})
    void r7_lotSansLigne_pdfValide_pied0(String code) throws Exception {
        UUID lot = lot("LBD");

        MockHttpServletResponse r = imprimer(complet, lot, code);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertAll(
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(compact(textePdf(r.getContentAsByteArray()))).contains("0,00"));
    }

    // ------------------------------------------------------------------ montants (cas 1, 2, 3, 8 ; règles 1, 2, 4)

    // Cas 1 / règles 1 et 4 : chaque chapitre (code, libellé, Total HT), chaque ligne, pied = bordereau().totaux().
    @Test
    void cas1_avecChapitres_chapitresTotauxLignesEtPied() throws Exception {
        UUID lot = lotAvecChapitres();
        Reponse dto = dto(lot, BORDEREAU);
        assertThat(dto.nombre(TOTAL_HT)).as("fixture").isEqualByComparingTo("21695.51");

        String texte = texte(lot, BORDEREAU);

        SoftAssertions s = new SoftAssertions();
        for (String code : List.of("RDC", "ET1", "ET2")) {
            s.assertThat(texte).as(code).contains(code, compact(GROUPE + code));
        }
        for (String code : List.of("R1", "R2", "E11", "E12", "E21", "E22", "L0")) {
            s.assertThat(texte).as(code).contains(compact(LIGNE + code));
        }
        s.assertThat(texte).as("totaux de chapitre").contains(montant("6500.50"), montant("11027.77"), montant("3167.25"));
        s.assertThat(texte).as("pied").contains(pied(dto));
        s.assertAll();
    }

    // Cas 2 : gros montants (14 390 000,00 HT) au format français, totaux de chapitre et pied = DTO.
    @Test
    void cas2_grosMontants_formatFrancais() throws Exception {
        UUID lot = lotGrosMontants();
        Reponse dto = dto(lot, BORDEREAU);
        assertThat(dto.nombre(TOTAL_HT)).as("fixture").isEqualByComparingTo("14390000");

        String texte = texte(lot, BORDEREAU);

        SoftAssertions s = new SoftAssertions();
        s.assertThat(texte).as("chapitres").contains("GB1", "GB2", "GB3");
        s.assertThat(texte).as("totaux de chapitre")
                .contains(montant("7000000"), montant("3990000"), montant("3400000"));
        s.assertThat(texte).as("pied").contains("14390000,00").contains(pied(dto));
        s.assertAll();
    }

    // Cas 3 / règle 2 : estimatif seul → pied = Σ lignes estimatives (2 100 000,00), jamais EstimatedPrice*Manual.
    @Test
    void cas3_r2_estimatifSeul_piedSommeDesLignes_ignoreEstimationManuelle() throws Exception {
        UUID lot = lotEstimatifSeul();
        Reponse dto = dto(lot, ESTIMATIF);
        assertThat(dto.nombre(TOTAL_HT)).as("fixture").isEqualByComparingTo("2100000");

        String texte = texte(lot, ESTIMATIF);

        assertThat(texte).contains(compact(LIGNE + "C1"), compact(LIGNE + "C2"), "2100000,00")
                .contains(pied(dto))
                .doesNotContain("4166666,67", "4999999,99");
    }

    // Cas 8 / règle 6 : pour A, B (définitif) et C (estimatif), chaque PU, Total HT de ligne, Total HT de chapitre
    // (Σ des lignes du DTO, descendants compris) et le pied HT / TVA / TTC imprimés = bordereau() / bordereauEstimatif().
    @Test
    void cas8_r6_chaqueMontantImprime_egalAuDto() throws Exception {
        Map<String, UUID> parCode = Map.of(BORDEREAU + " A", lotAvecChapitres(), BORDEREAU + " B", lotGrosMontants(),
                ESTIMATIF + " C", lotEstimatifSeul());

        SoftAssertions s = new SoftAssertions();
        for (Map.Entry<String, UUID> e : parCode.entrySet()) {
            String code = e.getKey().substring(0, e.getKey().indexOf(' '));
            List<String> attendus = montantsDuDto(dto(e.getValue(), code));
            String texte = texte(e.getValue(), code);
            s.assertThat(attendus).as(e.getKey()).isNotEmpty();
            attendus.forEach(m -> s.assertThat(texte).as("%s : %s", e.getKey(), m).contains(m));
        }
        s.assertAll();
    }

    // Règle 4 : Total HT d'un chapitre = Σ de ses lignes et de celles de ses sous-chapitres (P 351,50 = 200 + 151,50).
    @Test
    void r4_totalChapitre_inclutLesDescendants() throws Exception {
        UUID lot = lot("LBP");
        UUID p = chapitre(GROUPES_DEFINITIF, lot, null, 1, "CHP");
        UUID c = chapitre(GROUPES_DEFINITIF, lot, p, 1, "CHC");
        ligne(LIGNES_DEFINITIF, lot, p, 1, "P1", "2", "100");
        ligne(LIGNES_DEFINITIF, lot, c, 1, "C11", "3", "50.5");
        ligne(LIGNES_DEFINITIF, lot, null, 2, "F1", "1", "10");

        String texte = texte(lot, BORDEREAU);

        assertThat(texte).contains("CHP", "CHC", montant("351.50"), montant("151.50"), montant("361.50"));
    }

    // Réponse 2 du manager (remplace la règle 5) : à la racine, lignes sans chapitre et chapitres mêlés par Sorting
    // puis code ; sous un chapitre, lignes par Sorting puis code.
    @Test
    void reponse2_ordre_racineMeleeParSorting_puisCode() throws Exception {
        UUID lot = lot("LBO");
        UUID ox = chapitre(GROUPES_DEFINITIF, lot, null, 1, "OX");
        UUID oy = chapitre(GROUPES_DEFINITIF, lot, null, 3, "OY");
        ligne(LIGNES_DEFINITIF, lot, ox, 1, "OX2", "1", "10");
        ligne(LIGNES_DEFINITIF, lot, ox, 1, "OX1", "1", "10");
        ligne(LIGNES_DEFINITIF, lot, null, 4, "OA", "1", "10");
        ligne(LIGNES_DEFINITIF, lot, null, 2, "OL", "1", "10");
        ligne(LIGNES_DEFINITIF, lot, oy, 1, "OY1", "1", "10");

        String texte = texte(lot, BORDEREAU);

        assertThat(texte).containsSubsequence(compact(GROUPE + "OX"), compact(LIGNE + "OX1"), compact(LIGNE + "OX2"),
                compact(LIGNE + "OL"), compact(GROUPE + "OY"), compact(LIGNE + "OY1"), compact(LIGNE + "OA"));
    }

    // Règle 3 : le définitif n'imprime que PrjMarketLine*, l'estimatif que PrjMarketLineEstimation*.
    @Test
    void r3_tablesDefinitivesEtEstimatives_neSeMelangentPas() throws Exception {
        UUID lot = lot("LBT");
        chapitre(GROUPES_DEFINITIF, lot, null, 1, "GDEF");
        chapitre(GROUPES_ESTIMATIF, lot, null, 1, "GEST");
        ligne(LIGNES_DEFINITIF, lot, null, 2, "DEF1", "1", "10");
        ligne(LIGNES_ESTIMATIF, lot, null, 2, "EST1", "1", "10");

        String definitif = texte(lot, BORDEREAU);
        String estimatif = texte(lot, ESTIMATIF);

        assertAll(
                () -> assertThat(definitif).contains("GDEF", compact(LIGNE + "DEF1")).doesNotContain("GEST", "EST1"),
                () -> assertThat(estimatif).contains("GEST", compact(LIGNE + "EST1")).doesNotContain("GDEF", "DEF1"));
    }

    // Règle 10 : le PU à 16 décimales n'est pas arrondi avant la multiplication (300 000 × 0,333… = 100 000,00, pas 99 000).
    @Test
    void r10_puSeizeDecimales_nonArrondiAvantMultiplication() throws Exception {
        UUID lot = lot("LBR");
        ligne(LIGNES_DEFINITIF, lot, null, 1, "PU16", "300000", "0.3333333333333333");
        Reponse dto = dto(lot, BORDEREAU);
        assertThat(dto.nombre(TOTAL_HT).doubleValue()).as("fixture").isCloseTo(100000.0, within(0.01));

        String texte = texte(lot, BORDEREAU);

        assertThat(texte).contains(montant("0.33"), "100000,00").doesNotContain("99000,00");
    }

    // ------------------------------------------------------------------ vierges (cas 5, règle 6 du spec)

    /** Lot V : chapitre VG, ligne V1 = 137 × 98 765,43 dans les deux bordereaux. */
    private UUID lotVierge() {
        UUID lot = lot("LBV");
        UUID gd = chapitre(GROUPES_DEFINITIF, lot, null, 1, "VG");
        UUID ge = chapitre(GROUPES_ESTIMATIF, lot, null, 1, "VG");
        ligne(LIGNES_DEFINITIF, lot, gd, 1, "V1", "137", "98765.43");
        ligne(LIGNES_ESTIMATIF, lot, ge, 1, "V1", "137", "98765.43");
        return lot;
    }

    // Cas 5 : vierge = mêmes lignes (code, désignation, unité, quantité) sans PU, Total HT, total de chapitre ni pied ;
    // témoin : le bordereau avec prix du même lot imprime ces montants.
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {BORDEREAU, ESTIMATIF})
    void cas5_vierge_sansMontants_quantitesPresentes(String avecPrix) throws Exception {
        UUID lot = lotVierge();
        List<String> montants = montantsDuDto(dto(lot, avecPrix));
        String sansPrix = BORDEREAU.equals(avecPrix) ? VIERGE : ESTIMATIF_VIERGE;

        String temoin = texte(lot, avecPrix);
        String vierge = texte(lot, sansPrix);

        assertAll(
                () -> assertThat(temoin).as(TEMOIN, avecPrix).contains(montants),
                () -> assertThat(vierge).contains("VG", compact(GROUPE + "VG"), compact(LIGNE + "V1"), "137"),
                () -> assertThat(vierge).doesNotContain(montants.toArray(String[]::new)));
    }

    // ------------------------------------------------------------------ refus (cas 6, règle 9)

    // Cas 6 / règle 9 : lot inconnu → 404, hors périmètre → 404 (même sans droit), sans toolPrint → 403 ; témoin 200.
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {BORDEREAU, VIERGE, ESTIMATIF, ESTIMATIF_VIERGE})
    void cas6_inconnu404_horsPerimetre404_sansDroit403_temoin200(String code) throws Exception {
        UUID lot = lot("LBX");
        UUID projetHors = lots.projet("PBH6-" + jeton);
        UUID hors = parite.lot(projetHors, "LBH-" + jeton, ENTREPRENEURS, statut);
        RequestPostProcessor sansDroit = decomptes.compte(projet, jeton + "S");

        MockHttpServletResponse temoin = imprimer(complet, lot, code);
        MockHttpServletResponse inconnu = imprimer(complet, UUID.randomUUID(), code);
        MockHttpServletResponse horsPerimetre = imprimer(complet, hors, code);
        MockHttpServletResponse horsSansDroit = imprimer(sansDroit, hors, code);
        MockHttpServletResponse refus = imprimer(sansDroit, lot, code);

        assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200);
        assertAll(
                () -> assertThat(inconnu.getStatus()).isEqualTo(404),
                () -> assertThat(corps(inconnu)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(horsPerimetre.getStatus()).isEqualTo(404),
                () -> assertThat(estPdf(horsPerimetre.getContentAsByteArray())).isFalse(),
                () -> assertThat(horsSansDroit.getStatus()).isEqualTo(404),
                () -> assertThat(refus.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
    }

    // ------------------------------------------------------------------ liste (cas 7, règle 9, réponse 3)

    private void maj(String sql, Object... parametres) {
        em.flush();
        jdbc.update(sql, parametres);
        em.clear();
    }

    /** Rapport créé à sa PKey de prod s'il manque, lié à l'entité Entrepreneurs (StrReport) ; rend le StrReport. */
    private UUID lierAEntite(Rapport rapport) {
        maj("""
                IF NOT EXISTS (SELECT 1 FROM AdmReportData WHERE Code = ?)
                    INSERT INTO AdmReportData (PKey, Code, Description, [Type], IsSystem, Sorting) VALUES (?, ?, ?, ?, 0, ?)""",
                rapport.code(), rapport.pkey(), rapport.code(), rapport.code(), rapport.type(), rapport.ordre());
        String id = jdbc.queryForObject("SELECT TOP (1) CAST(PKey AS nvarchar(36)) FROM AdmReportData WHERE Code = ?",
                String.class, rapport.code());
        UUID lien = UUID.randomUUID();
        maj("INSERT INTO StrReport (PKey, AdmReportId, Code, Description, StrConfigEntityId) VALUES (?, ?, ?, ?, ?)",
                lien.toString(), id, rapport.code(), rapport.code(), GENRES.get(ENTREPRENEURS).toString());
        return lien;
    }

    private void lierStatut(UUID strReport, UUID statutLie) {
        maj("INSERT INTO StrStatusReport (PKey, StrReportId, StrStatusId) VALUES (?, ?, ?)",
                UUID.randomUUID().toString(), strReport.toString(), statutLie.toString());
    }

    /**
     * Paramétrage OMRAN : les 7 états liés à l'entité ; fiche, comparatif, état des paiements proposés aux statuts
     * {@code statut} et « En cours » ; les 4 bordereaux au seul {@code statut} (« En cours » les masque, 184/185 en prod).
     */
    private UUID parametrerEtatsEtStatutEnCours() {
        maj(TABLE_RAPPORTS);
        maj(TABLE_STR_REPORT);
        maj(TABLE_STR_STATUS_REPORT);
        UUID enCours = parite.statut(ENTREPRENEURS, "ENC-I6-" + jeton);
        for (Rapport r : RAPPORTS_EXISTANTS) {
            UUID lien = lierAEntite(r);
            lierStatut(lien, statut);
            lierStatut(lien, enCours);
        }
        RAPPORTS_BORDEREAUX.forEach(r -> lierStatut(lierAEntite(r), statut));
        return enCours;
    }

    private static List<Map<String, Object>> entrees(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(corps(r), "$[*]");
    }

    private static List<String> codes(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(corps(r), "$[*].code");
    }

    // Cas 7 / règle 9 / réponse 3 : statut lié → les 4 codes en plus des 3 existants, libellés Arpent.
    @Test
    void cas7_statutLie_quatreBordereauxProposes_libellesArpent() throws Exception {
        parametrerEtatsEtStatutEnCours();
        UUID lot = lot("LBL");

        MockHttpServletResponse r = lister(complet, lot);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        Map<String, Object> libelles = new HashMap<>();
        entrees(r).forEach(e -> libelles.put(String.valueOf(e.get("code")), e.get("libelle")));
        assertAll(
                () -> assertThat(codes(r)).containsExactlyInAnyOrder(FICHE, COMPARATIF, ETAT_PAIEMENTS, BORDEREAU, VIERGE,
                        ESTIMATIF, ESTIMATIF_VIERGE),
                () -> assertThat(libelles).containsEntry(BORDEREAU, "Bordereau des prix")
                        .containsEntry(VIERGE, "Bordereau des prix vierge")
                        .containsEntry(ESTIMATIF, "Bordereau estimatif")
                        .containsEntry(ESTIMATIF_VIERGE, "Bordereau estimatif vierge"));
    }

    // Cas 7 / règle 9 : lot « En cours » (statut sans lien aux 4 bordereaux) → aucun des 4 dans la liste, PDF 404 ;
    // témoin : le lot au statut lié imprime.
    @Test
    void cas7_statutEnCours_aucunBordereau_pdf404() throws Exception {
        UUID enCours = parametrerEtatsEtStatutEnCours();
        UUID lie = lot("LBL");
        UUID lotEnCours = parite.lot(projet, "LBE-" + jeton, ENTREPRENEURS, enCours);

        MockHttpServletResponse liste = lister(complet, lotEnCours);
        MockHttpServletResponse temoin = imprimer(complet, lie, BORDEREAU);

        assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200);
        assertThat(codes(liste)).containsExactlyInAnyOrder(FICHE, COMPARATIF, ETAT_PAIEMENTS);
        for (String code : List.of(BORDEREAU, VIERGE, ESTIMATIF, ESTIMATIF_VIERGE)) {
            MockHttpServletResponse refus = imprimer(complet, lotEnCours, code);
            assertAll(code,
                    () -> assertThat(refus.getStatus()).isEqualTo(404),
                    () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE),
                    () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
        }
    }
}
