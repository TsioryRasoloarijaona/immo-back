package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat;
import com.tsix.immocrm.fixtures.FixtureDemandesAchat.Cadre;
import com.tsix.immocrm.fixtures.FixtureDemandesAchatB;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_CONFIDENTIEL;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.TYPE_NOUVEAU;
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
 * Impressions d'une DIA : liste filtrée par entité / statut de workflow, ordre des refus, confidentialité —
 * FEATURE-imp5b-impression-dia.md « Tests d'acceptation » 1, 3 et 4, décisions 1 et 2.
 * Chaque refus porte un témoin dans la même méthode (un état absent répond déjà 404).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDiaListeTest {

    private static final String LISTE = "/api/achat/demandes-achat/{id}/impressions";
    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/{code}.pdf";
    private static final String DROIT_IMPRESSION = "Yes.Buy.Front.CallOfTender.BuySelectionList.toolPrint";
    private static final String TYPE_RAPPORT = "Yes.Buy.Front.CallOfTender.BuySelection";
    private static final String FICHE = "fiche";
    private static final String COMPARAISON = "comparaison";
    private static final String OUVERTURE = "ouverture-plis";
    private static final String CHOIX = "choix-fournisseur";
    // DIA « Direct » : tous les états du registre (IMP-5c en a ajouté 5).
    private static final String[] TOUS = {FICHE, "bordereau-prix", "bordereau-prix-vierge", "lettres-consultation",
            COMPARAISON, "comparaison-differences", "comparaison-ponderee", OUVERTURE, CHOIX};
    private static final String CODES = "$[*].code";
    private static final String VIDE = "$";
    private static final String ROUTE_ABSENTE = "No static resource";
    private static final String TEMOIN = "témoin";

    /** Code de l'état côté API → (code {@code AdmReportData}, PKey de prod). */
    private static final Map<String, String[]> RAPPORTS = Map.of(
            FICHE, new String[] {"BuySelectionFiche", "467ACB02-E25D-478A-B206-5B22ECFFA2C2"},
            COMPARAISON, new String[] {"BuySelectionComparaison", "9797020E-AF66-4C46-9314-BF794CFE8AC7"},
            OUVERTURE, new String[] {"BuySelectionOuvertureDesPlis", "AB37FD1C-7168-46B8-8FB1-24137BDA4337"},
            CHOIX, new String[] {"BuySelectionSupplierChoice", "40F2962F-ABC7-4399-A29D-E541D5A80990"},
            "bordereau-prix", new String[] {"BuySelectionPriceSchedule", "52DBBE87-449B-4192-8163-0623E43E74E4"},
            "bordereau-prix-vierge", new String[] {"BuySelectionPriceScheduleEmpty", "B9B526F4-30B2-45BE-A9E8-1D2C665AEB34"},
            "lettres-consultation", new String[] {"BuySelectionConsultLetterList", "F972ED0C-F8B7-4C2C-81F0-BA7B27D387A1"},
            "comparaison-differences", new String[] {"BuySelectionComparaisonDifferences", "01517959-1455-49CA-B216-DC8DFA7E5F6F"},
            "comparaison-ponderee", new String[] {"BuySelectionComparaisonPondere", "E3AB22F6-F8DE-41F3-97F1-053769091504"});

    // Absentes de yesRemsTest et de la CI (StrReport, StrStatusReport) : créées dans la transaction du test.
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
    @Autowired private FixtureDemandesAchat demandes;
    @Autowired private FixtureDemandesAchatB demandesB;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager em;

    private Cadre c;
    private AdmUser compte;
    private UUID direct;

    @BeforeEach
    void setUp() {
        c = demandesB.cadre("IDIA");
        maj(TABLE_RAPPORTS);
        maj(TABLE_STR_REPORT);
        maj(TABLE_STR_STATUS_REPORT);
        compte = compteDe("IDIA", DROIT_LECTURE, DROIT_IMPRESSION);
        // Entité neuve du cadre, sans StrReport : cas « Direct ».
        direct = demandes.demande(c, c.code("DIA-D"), c.prep());
    }

    private void maj(String sql, Object... parametres) {
        em.flush();
        jdbc.update(sql, parametres);
        em.clear();
    }

    private AdmUser compteDe(String code, String... droits) {
        return demandes.libre(c, code, List.of(droits));
    }

    /** Les 4 états {@code AdmReportData} (PKey de prod si absents) liés par {@code StrReport} à {@code entite} ; rend code API → StrReport. */
    private Map<String, UUID> lierEtats(UUID entite) {
        Map<String, UUID> liens = new HashMap<>();
        int ordre = 1;
        for (Map.Entry<String, String[]> e : RAPPORTS.entrySet()) {
            String codeRapport = e.getValue()[0];
            maj("""
                    IF NOT EXISTS (SELECT 1 FROM AdmReportData WHERE Code = ?)
                        INSERT INTO AdmReportData (PKey, Code, Description, [Type], IsSystem, Sorting) VALUES (?, ?, ?, ?, 0, ?)""",
                    codeRapport, e.getValue()[1], codeRapport, codeRapport, TYPE_RAPPORT, ordre++);
            String rapport = jdbc.queryForObject("SELECT TOP (1) CAST(PKey AS nvarchar(36)) FROM AdmReportData WHERE Code = ?",
                    String.class, codeRapport);
            UUID lien = UUID.randomUUID();
            maj("INSERT INTO StrReport (PKey, AdmReportId, Code, Description, StrConfigEntityId) VALUES (?, ?, ?, ?, ?)",
                    lien.toString(), rapport, codeRapport, codeRapport, entite.toString());
            liens.put(e.getKey(), lien);
        }
        return liens;
    }

    private void lierStatut(UUID strReport, UUID statut) {
        maj("INSERT INTO StrStatusReport (PKey, StrReportId, StrStatusId) VALUES (?, ?, ?)",
                UUID.randomUUID().toString(), strReport.toString(), statut.toString());
    }

    /** DIA d'une seconde entité (statut et procédure propres) dont les 4 états sont liés à l'entité, sans aucun statut. */
    private UUID diaEntiteLieeSansStatut(String suffixe) {
        UUID entite = demandes.entite("BuyCallOfTenderL-" + suffixe + "-" + c.jeton());
        UUID statut = demandes.statut(entite, "PREPL-" + suffixe + "-" + c.jeton(), TYPE_NOUVEAU, 1, true);
        UUID procedure = demandes.procedure("PROCL-" + suffixe + "-" + c.jeton(), entite);
        UUID dia = demandes.demande(c, c.code("DIA-L" + suffixe), statut, procedure, LocalDate.of(2026, 3, 10));
        demandes.poser(FixtureDemandesAchat.DEMANDE, dia, "StrEntityId", entite);
        lierEtats(entite);
        return dia;
    }

    private ResultActions lister(UUID id, AdmUser qui) throws Exception {
        return mockMvc.perform(get(LISTE, id).with(FixtureDemandesAchat.qui(qui)));
    }

    private MockHttpServletResponse imprimer(UUID id, String code, AdmUser qui) throws Exception {
        return executer(mockMvc, get(IMPRESSION, id, code).with(FixtureDemandesAchat.qui(qui))).getResponse();
    }

    private static String corps(MockHttpServletResponse r) throws Exception {
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ 1. liste

    // T1 : DIA « Direct » (entité sans StrReport) + toolPrint → 4 états dans l'ordre FICHE, COMPARAISON, OUVERTURE DES PLIS, CHOIX.
    @Test
    void t1_diaDirect_droitImpression_quatreEtatsDansLOrdre() throws Exception {
        lister(direct, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(TOUS)));
    }

    // T1 / décision 1 : entité liée par StrReport, aucun StrStatusReport → [] ; témoin : la DIA Direct liste 4 états.
    @Test
    void t1_entiteLieeSansStatut_listeVide() throws Exception {
        UUID liee = diaEntiteLieeSansStatut("A");

        lister(direct, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(TOUS)));
        lister(liee, compte).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // Décision 1 (règle générique) : les 4 états liés par StrStatusReport au statut courant → proposés dans l'ordre.
    @Test
    void d1_etatsLiesAuStatutCourant_quatreEtats() throws Exception {
        Map<String, UUID> liens = lierEtats(c.entite());
        liens.values().forEach(lien -> lierStatut(lien, c.prep()));

        lister(direct, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(TOUS)));
    }

    // Décision 1 : seuls les états liés au statut courant sont proposés (FICHE et CHOIX ici), l'ordre est conservé.
    @Test
    void d1_deuxEtatsLiesAuStatutCourant_deuxEtats() throws Exception {
        Map<String, UUID> liens = lierEtats(c.entite());
        lierStatut(liens.get(FICHE), c.prep());
        lierStatut(liens.get(CHOIX), c.prep());

        lister(direct, compte).andExpect(status().isOk()).andExpect(jsonPath(CODES, contains(FICHE, CHOIX)));
    }

    // Décision 1 : états liés à un autre statut que le courant → [] ; témoin : DIA au statut lié → 4 états.
    @Test
    void d1_etatsLiesAUnAutreStatut_listeVide() throws Exception {
        Map<String, UUID> liens = lierEtats(c.entite());
        liens.values().forEach(lien -> lierStatut(lien, c.depouil()));
        UUID auStatutLie = demandes.demande(c, c.code("DIA-DEP"), c.depouil());

        lister(auStatutLie, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(TOUS)));
        lister(direct, compte).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // T1 : DIA visible, droit de lecture sans toolPrint → 200 [] (jamais 403) ; témoin : 4 états pour le compte au droit.
    @Test
    void t1_sansDroitImpression_listeVide() throws Exception {
        AdmUser sansDroit = compteDe("IDIASD", DROIT_LECTURE);

        lister(direct, compte).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(TOUS)));
        lister(direct, sansDroit).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // ------------------------------------------------------------------ 3. ordre des refus du PDF

    // T3 : DIA inconnue → 404 avant code et droit (code inconnu, compte sans droit) ; témoin 403 sur la DIA visible.
    @Test
    void t3_diaInconnue_404_avantCodeEtDroit() throws Exception {
        AdmUser sansDroit = compteDe("IDIARI", DROIT_LECTURE);
        UUID inconnue = UUID.randomUUID();

        MockHttpServletResponse temoin = imprimer(direct, FICHE, sansDroit);
        MockHttpServletResponse refuse = imprimer(inconnue, FICHE, compte);
        MockHttpServletResponse refuseCodeEtDroit = imprimer(inconnue, "inconnu", sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(refuseCodeEtDroit.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuseCodeEtDroit)).doesNotContain(ROUTE_ABSENTE),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
    }

    // T3 : code inconnu sur une DIA Direct → 404 ; témoin 200 « fiche ».
    @Test
    void t3_codeInconnu_404() throws Exception {
        MockHttpServletResponse temoin = imprimer(direct, FICHE, compte);
        MockHttpServletResponse refuse = imprimer(direct, "inconnu", compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(corps(temoin)).isEqualTo(200),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // T3 : état non proposé (entité liée sans statut) → 404 sur les 4 codes ; témoin 200 « fiche » sur la DIA Direct.
    @Test
    void t3_entiteLieeSansStatut_404SurLesQuatreCodes() throws Exception {
        UUID liee = diaEntiteLieeSansStatut("B");

        MockHttpServletResponse temoin = imprimer(direct, FICHE, compte);
        assertThat(temoin.getStatus()).as(corps(temoin)).isEqualTo(200);
        for (String code : List.of(FICHE, COMPARAISON, OUVERTURE, CHOIX)) {
            MockHttpServletResponse refuse = imprimer(liee, code, compte);
            assertAll(code,
                    () -> assertThat(refuse.getStatus()).isEqualTo(404),
                    () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE),
                    () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
        }
    }

    // T3 : 404 code non proposé avant 403 droit — entité liée sans statut, compte sans toolPrint → 404 ; témoin 403 sur la DIA Direct.
    @Test
    void t3_codeNonProposeSansDroit_404_avant403() throws Exception {
        AdmUser sansDroit = compteDe("IDIASC", DROIT_LECTURE);
        UUID liee = diaEntiteLieeSansStatut("C");

        MockHttpServletResponse temoin = imprimer(direct, FICHE, sansDroit);
        MockHttpServletResponse refuse = imprimer(liee, FICHE, sansDroit);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(TEMOIN).isEqualTo(403),
                () -> assertThat(refuse.getStatus()).isEqualTo(404),
                () -> assertThat(corps(refuse)).doesNotContain(ROUTE_ABSENTE));
    }

    // T3 : sans toolPrint → 403 sans PDF sur les 4 codes ; témoin 200 « fiche » pour le compte au droit.
    @Test
    void t3_sansDroitImpression_403() throws Exception {
        AdmUser sansDroit = compteDe("IDIA43", DROIT_LECTURE);

        MockHttpServletResponse temoin = imprimer(direct, FICHE, compte);
        assertThat(temoin.getStatus()).as(corps(temoin)).isEqualTo(200);
        for (String code : List.of(FICHE, COMPARAISON, OUVERTURE, CHOIX)) {
            MockHttpServletResponse refuse = imprimer(direct, code, sansDroit);
            assertAll(code,
                    () -> assertThat(refuse.getStatus()).isEqualTo(403),
                    () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
        }
    }

    // ------------------------------------------------------------------ 4. confidentialité

    // T4 / décision 2 : procédure confidentielle, compte sans IsConfidential → liste [] ; témoin : avec le droit → 4 états.
    @Test
    void t4_confidentielleSansDroit_listeVide() throws Exception {
        demandes.confidentielle(c.procedure());
        AdmUser habilite = compteDe("IDIACF", DROIT_LECTURE, DROIT_IMPRESSION, DROIT_CONFIDENTIEL);

        lister(direct, habilite).andExpect(status().isOk())
                .andExpect(jsonPath(CODES, contains(TOUS)));
        lister(direct, compte).andExpect(status().isOk()).andExpect(jsonPath(VIDE, hasSize(0)));
    }

    // T4 / décision 2 : procédure confidentielle, compte sans IsConfidential → 403 sans PDF ; témoin 200 avec le droit.
    @Test
    void t4_confidentielleSansDroit_403() throws Exception {
        demandes.confidentielle(c.procedure());
        AdmUser habilite = compteDe("IDIACP", DROIT_LECTURE, DROIT_IMPRESSION, DROIT_CONFIDENTIEL);

        MockHttpServletResponse temoin = imprimer(direct, FICHE, habilite);
        MockHttpServletResponse refuse = imprimer(direct, FICHE, compte);
        MockHttpServletResponse refuseComparaison = imprimer(direct, COMPARAISON, compte);

        assertAll(
                () -> assertThat(temoin.getStatus()).as(corps(temoin)).isEqualTo(200),
                () -> assertThat(estPdf(temoin.getContentAsByteArray())).isTrue(),
                () -> assertThat(refuse.getStatus()).isEqualTo(403),
                () -> assertThat(refuseComparaison.getStatus()).isEqualTo(403),
                () -> assertThat(estPdf(refuse.getContentAsByteArray())).isFalse());
    }
}
