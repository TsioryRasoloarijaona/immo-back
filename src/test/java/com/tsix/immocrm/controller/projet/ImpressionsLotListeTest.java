package com.tsix.immocrm.controller.projet;

import com.jayway.jsonpath.JsonPath;
import com.tsix.immocrm.fixtures.FixtureDecomptes;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import jakarta.persistence.EntityManager;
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

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.FOURNISSEURS;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.GENRES;
import static com.tsix.immocrm.fixtures.LectureExport.estPdf;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Impressions d'un lot (IMP-6a) : liste filtrée par statut (StrReport / StrStatusReport) et droit toolPrint, ordre des
 * refus du PDF — FEATURE-imp6-impression-lots.md « 6a — Règles figées », « Tests d'acceptation 6a » 1 et 2.
 * Chaque refus porte un témoin : une route absente répond déjà 404 (« No static resource »).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsLotListeTest {

    private static final String LISTE = "/api/projet/lots/{id}/impressions";
    private static final String IMPRESSION = "/api/projet/lots/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = "Yes.Prj.Front.Market.MarketMonitoringList.toolPrint";
    private static final String TYPE_RAPPORT = "Yes.Prj.Front.Market.MarketMonitoring";
    private static final String FICHE = "fiche";
    private static final String COMPARATIF = "comparatif";
    private static final String ETAT_PAIEMENTS = "etat-paiements";
    private static final String INCONNU = "inconnu";
    private static final String CODES = "$[*].code";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin : %s";

    // Code AdmReportData → (PKey de prod, Sorting de prod) ; FICHE liée aussi pour épingler qu'elle n'est pas en 6a.
    private static final Map<String, Object[]> RAPPORTS = Map.of(
            "PrjMarketFiche", new Object[] {"48746166-7A2D-4324-977C-9CE51D363EE0", 0},
            "PrjMarketWorkingOutComparaison", new Object[] {"1A654F23-4601-43A7-A1FC-DA045EB9DAC5", 1},
            "PrjMarketBalanceSheet", new Object[] {"00CCC62A-D34B-4E3C-A303-EFC0EC8EB1FE", 200},
            "PrjMarketPriceSchedule", new Object[] {"56C9813F-8E99-4424-8F54-68A1E00B3347", 210},
            "PrjMarketPriceScheduleEmpty", new Object[] {"46DFAE95-CD30-4FA6-9FBB-D08F32099EEE", 220},
            "PrjMarketPriceScheduleEstimation", new Object[] {"A95971C2-ECD0-4741-893B-BF2A6FD34CE2", 230},
            "PrjMarketPriceScheduleEmptyEstimation", new Object[] {"86791A42-EECC-4660-9A91-FFE33B63BE75", 240});
    private static final String[] SEPT = {FICHE, COMPARATIF, ETAT_PAIEMENTS, "bordereau", "bordereau-vierge",
            "bordereau-estimatif", "bordereau-estimatif-vierge"};

    // Absentes de yesRemsTest et de la CI : créées dans la transaction du test (modèle ImpressionsDiaListeTest).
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

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureDecomptes decomptes;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager em;

    private String jeton;
    private UUID statutLie;
    private UUID statutNonLie;
    private UUID projet;
    private UUID lot;
    private String codeLot;
    private UUID lotHorsPerimetre;
    private RequestPostProcessor complet;
    private RequestPostProcessor sansImpression;

    @BeforeEach
    void setUp() {
        jeton = FixtureProjetLots.jeton();
        maj(TABLE_RAPPORTS);
        maj(TABLE_STR_REPORT);
        maj(TABLE_STR_STATUS_REPORT);
        parite.genresDeLot();
        statutLie = parite.statut(ENTREPRENEURS, "ADJ-I6-" + jeton);
        statutNonLie = parite.statut(ENTREPRENEURS, "ACH-I6-" + jeton);
        lierEtats(GENRES.get(ENTREPRENEURS)).values().forEach(lien -> lierStatut(lien, statutLie));

        projet = lots.projet("PI6-" + jeton);
        codeLot = "LI6-" + jeton;
        lot = parite.lot(projet, codeLot, ENTREPRENEURS, statutLie);
        UUID projetHors = lots.projet("PH6-" + jeton);
        lotHorsPerimetre = parite.lot(projetHors, "LH6-" + jeton, ENTREPRENEURS, statutLie);

        complet = decomptes.compte(projet, jeton + "C", DROIT_IMPRESSION);
        sansImpression = decomptes.compte(projet, jeton + "S");
    }

    private void maj(String sql, Object... parametres) {
        em.flush();
        jdbc.update(sql, parametres);
        em.clear();
    }

    /** Les 3 états {@code AdmReportData} (créés aux PKeys de prod s'ils manquent) liés par {@code StrReport} à l'entité. */
    private Map<String, UUID> lierEtats(UUID entite) {
        Map<String, UUID> liens = new HashMap<>();
        for (Map.Entry<String, Object[]> e : RAPPORTS.entrySet()) {
            String codeRapport = e.getKey();
            maj("""
                    IF NOT EXISTS (SELECT 1 FROM AdmReportData WHERE Code = ?)
                        INSERT INTO AdmReportData (PKey, Code, Description, [Type], IsSystem, Sorting) VALUES (?, ?, ?, ?, 0, ?)""",
                    codeRapport, e.getValue()[0], codeRapport, codeRapport, TYPE_RAPPORT, e.getValue()[1]);
            String rapport = jdbc.queryForObject("SELECT TOP (1) CAST(PKey AS nvarchar(36)) FROM AdmReportData WHERE Code = ?",
                    String.class, codeRapport);
            UUID lien = UUID.randomUUID();
            maj("INSERT INTO StrReport (PKey, AdmReportId, Code, Description, StrConfigEntityId) VALUES (?, ?, ?, ?, ?)",
                    lien.toString(), rapport, codeRapport, codeRapport, entite.toString());
            liens.put(codeRapport, lien);
        }
        return liens;
    }

    private void lierStatut(UUID strReport, UUID statut) {
        maj("INSERT INTO StrStatusReport (PKey, StrReportId, StrStatusId) VALUES (?, ?, ?)",
                UUID.randomUUID().toString(), strReport.toString(), statut.toString());
    }

    /** Lot du genre Fournisseurs (multi-fournisseurs) : états liés à son entité, aucun lien de statut. */
    private UUID lotMultiFournisseurs() {
        UUID statut = parite.statut(FOURNISSEURS, "CMD-I6-" + jeton);
        lierEtats(GENRES.get(FOURNISSEURS));
        return parite.lot(projet, "LM6-" + jeton, FOURNISSEURS, statut);
    }

    /** Lot Entrepreneurs du même projet, à un statut de l'entité sans aucun StrStatusReport. */
    private UUID lotStatutNonLie() {
        return parite.lot(projet, "LN6-" + jeton, ENTREPRENEURS, statutNonLie);
    }

    private MockHttpServletResponse lister(RequestPostProcessor qui, UUID id) throws Exception {
        return executer(mockMvc, get(LISTE, id).with(qui)).getResponse();
    }

    private MockHttpServletResponse imprimer(RequestPostProcessor qui, UUID id, String code) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, code).with(qui)).getResponse();
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    private static List<String> codes(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(corps(r), CODES);
    }

    // ------------------------------------------------------------------ 1. liste

    // 6a / acceptation 1, amendée en 6b-1 : lot au statut lié + toolPrint → exactement fiche, comparatif, etat-paiements (Sorting).
    @Test
    void a1_statutLie_droitImpression_troisEtatsDansLOrdre() throws Exception {
        MockHttpServletResponse r = lister(complet, lot);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertThat(codes(r)).containsExactly(SEPT);
    }

    // Règles figées (visibilité par statut) : lot à un statut sans StrStatusReport → [] ; témoin : lot au statut lié.
    @Test
    void a1_statutNonLie_listeVide() throws Exception {
        UUID lotNonLie = lotStatutNonLie();

        MockHttpServletResponse temoin = lister(complet, lot);
        MockHttpServletResponse r = lister(complet, lotNonLie);

        assertAll(
                () -> assertThat(codes(temoin)).as(TEMOIN, corps(temoin)).containsExactly(SEPT),
                () -> assertThat(r.getStatus()).as(corps(r)).isEqualTo(200),
                () -> assertThat(codes(r)).isEmpty());
    }

    // Règles figées (droit) : sans toolPrint → 200 [] (jamais 403) ; témoin non vide du même lot pour le compte au droit.
    @Test
    void a1_sansDroitImpression_listeVide_jamais403() throws Exception {
        MockHttpServletResponse temoin = lister(complet, lot);
        MockHttpServletResponse r = lister(sansImpression, lot);

        assertAll(
                () -> assertThat(codes(temoin)).as(TEMOIN, corps(temoin)).containsExactly(SEPT),
                () -> assertThat(r.getStatus()).as(corps(r)).isEqualTo(200),
                () -> assertThat(codes(r)).isEmpty());
    }

    // Acceptation 1 / décision 2 : lot multi-fournisseurs (aucun lien de statut) → 200 [] ; témoin : lot Entrepreneurs.
    @Test
    void a1_lotMultiFournisseurs_listeVide() throws Exception {
        UUID multi = lotMultiFournisseurs();

        MockHttpServletResponse temoin = lister(complet, lot);
        MockHttpServletResponse r = lister(complet, multi);

        assertAll(
                () -> assertThat(codes(temoin)).as(TEMOIN, corps(temoin)).containsExactly(SEPT),
                () -> assertThat(r.getStatus()).as(corps(r)).isEqualTo(200),
                () -> assertThat(codes(r)).isEmpty());
    }

    // Acceptation 1 : lot inconnu ou hors périmètre (projet non habilité) → 404 ; témoin 200.
    @Test
    void a1_inconnuOuHorsPerimetre_404() throws Exception {
        MockHttpServletResponse temoin = lister(complet, lot);
        MockHttpServletResponse hors = lister(complet, lotHorsPerimetre);
        MockHttpServletResponse inconnu = lister(complet, UUID.randomUUID());

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(hors.getStatus()).as(corps(hors)).isEqualTo(404),
                () -> assertThat(corps(hors)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(inconnu.getStatus()).as(corps(inconnu)).isEqualTo(404),
                () -> assertThat(corps(inconnu)).doesNotContain(ROUTE_ABSENTE));
    }

    // ------------------------------------------------------------------ 2. PDF : 200

    // Acceptation 2 : 200 application/pdf, inline, nom « <code>-<code lot>.pdf », corps %PDF (lot sans ligne ni pièce).
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {FICHE, COMPARATIF, ETAT_PAIEMENTS})
    void a2_chaqueCode_200_pdf_nomDeFichier(String code) throws Exception {
        MockHttpServletResponse r = imprimer(complet, lot, code);

        assertThat(r.getStatus()).as(corps(r)).isEqualTo(200);
        assertAll(
                () -> assertThat(r.getContentType()).startsWith("application/pdf"),
                () -> assertThat(estPdf(r.getContentAsByteArray())).isTrue(),
                () -> assertThat(r.getHeader("Content-Disposition")).startsWith("inline")
                        .contains("filename=\"" + code + "-" + codeLot + ".pdf\""));
    }

    // ------------------------------------------------------------------ 2. PDF : ordre des refus

    // Ordre 1 : lot inconnu → 404 avant code et droit (code inconnu, compte sans droit) ; témoin 403 sur le lot visible.
    @Test
    void a2_lotInconnu_404_avantCodeEtDroit() throws Exception {
        UUID inconnu = UUID.randomUUID();

        MockHttpServletResponse temoin = imprimer(sansImpression, lot, COMPARATIF);
        MockHttpServletResponse refus = imprimer(complet, inconnu, COMPARATIF);
        MockHttpServletResponse refusCodeEtDroit = imprimer(sansImpression, inconnu, INCONNU);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(403),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse(),
                () -> assertThat(refusCodeEtDroit.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refusCodeEtDroit)).doesNotContain(ROUTE_ABSENTE));
    }

    // Ordre 2 : lot hors périmètre → 404 sans PDF ; témoin 200 sur le lot visible.
    @Test
    void a2_horsPerimetre_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, lot, COMPARATIF);
        MockHttpServletResponse refus = imprimer(complet, lotHorsPerimetre, COMPARATIF);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
    }

    // Ordre 2 avant 4 : hors périmètre, compte sans droit → 404 (pas 403) ; témoin 403 sur le lot visible.
    @Test
    void a2_horsPerimetreSansDroit_404_avant403() throws Exception {
        MockHttpServletResponse temoin = imprimer(sansImpression, lot, COMPARATIF);
        MockHttpServletResponse refus = imprimer(sansImpression, lotHorsPerimetre, COMPARATIF);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(403),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE));
    }

    // Ordre 3 : code inconnu → 404 sans PDF ; témoin 200.
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {INCONNU})
    void a2_codeInconnu_404(String code) throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, lot, COMPARATIF);
        MockHttpServletResponse refus = imprimer(complet, lot, code);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(refus.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
    }

    // Ordre 3 : états masqués par le statut (lot au statut non lié, lot multi-fournisseurs) → 404 sur les 3 codes ; témoin 200.
    @Test
    void a2_codeMasqueParLeStatut_404() throws Exception {
        UUID lotNonLie = lotStatutNonLie();
        UUID multi = lotMultiFournisseurs();

        MockHttpServletResponse temoin = imprimer(complet, lot, ETAT_PAIEMENTS);
        assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200);
        for (UUID masque : List.of(lotNonLie, multi)) {
            for (String code : List.of(FICHE, COMPARATIF, ETAT_PAIEMENTS)) {
                MockHttpServletResponse refus = imprimer(complet, masque, code);
                assertAll(code,
                        () -> assertThat(refus.getStatus()).isEqualTo(404),
                        () -> assertThat(corps(refus)).doesNotContain(ROUTE_ABSENTE),
                        () -> assertThat(estPdf(refus.getContentAsByteArray())).isFalse());
            }
        }
    }

    // Ordre 3 avant 4 : code inconnu ou masqué, compte sans droit → 404 (pas 403) ; témoin 403 sur le code proposé.
    @Test
    void a2_codeInconnuOuMasqueSansDroit_404_avant403() throws Exception {
        UUID lotNonLie = lotStatutNonLie();

        MockHttpServletResponse temoin = imprimer(sansImpression, lot, COMPARATIF);
        MockHttpServletResponse inconnu = imprimer(sansImpression, lot, INCONNU);
        MockHttpServletResponse masque = imprimer(sansImpression, lotNonLie, COMPARATIF);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(403),
                () -> assertThat(inconnu.getStatus()).isEqualTo(404),
                () -> assertThat(corps(inconnu)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(masque.getStatus()).isEqualTo(404),
                () -> assertThat(corps(masque)).doesNotContain(ROUTE_ABSENTE));
    }

    // Ordre 4 : compte sans toolPrint → 403 sans PDF sur les 2 codes ; témoin 200 pour le compte au droit.
    @Test
    void a2_sansDroitImpression_403_surLesDeuxCodes() throws Exception {
        MockHttpServletResponse temoin = imprimer(complet, lot, COMPARATIF);
        MockHttpServletResponse comparatif = imprimer(sansImpression, lot, COMPARATIF);
        MockHttpServletResponse paiements = imprimer(sansImpression, lot, ETAT_PAIEMENTS);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN, corps(temoin)).isEqualTo(200),
                () -> assertThat(comparatif.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(comparatif.getContentAsByteArray())).isFalse(),
                () -> assertThat(paiements.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(paiements.getContentAsByteArray())).isFalse());
    }
}
