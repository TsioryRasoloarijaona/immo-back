package com.tsix.immocrm.controller.achat;

import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.fixtures.FixtureAchat;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** IMP-5c, revue 1 : ouverture de la lettre mot pour mot, « — » de la COMPARAISON simple, code ESTIMATION du PONDERE. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDia5cRevueTest {

    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/{code}.pdf";
    private static final String ESTIMATION = "ESTIMATION";
    private static final String TIRET = "—";

    // Absentes de yesRemsTest et de la CI : créées dans la transaction du test (comme ImpressionsDiaPdf5cTest).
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
    @Autowired private FixtureDemandesAchatB b;
    @Autowired private FixtureAchat achat;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager em;

    private Cadre c;
    private RequestPostProcessor compte;

    @BeforeEach
    void setUp() {
        c = b.cadre("IDIR");
        maj(TABLE_RAPPORTS);
        maj(TABLE_STR_REPORT);
        maj(TABLE_STR_STATUS_REPORT);
        AdmUser utilisateur = demandes.libre(c, "imp5cr." + c.jeton(), List.of(DROIT_LECTURE, DROIT_LECTURE + ".toolPrint"));
        compte = FixtureDemandesAchat.qui(utilisateur);
    }

    private void maj(String sql) {
        em.flush();
        jdbc.update(sql);
        em.clear();
    }

    private UUID dia(String suffixe) {
        return demandes.demande(c, c.code(suffixe), c.prep());
    }

    private UUID tiers(String suffixe) {
        return achat.fournisseur("T" + suffixe + "-" + c.jeton(), "Fournisseur " + suffixe + " " + c.jeton());
    }

    private String texte(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(compte)).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    /** DIA et une offre de A sur la ligne L1 ; avec {@code bordereau}, L1 est aussi au bordereau (estimation non nulle). */
    private UUID diaAvecOffre(String suffixe, boolean bordereau) {
        UUID dia = dia(suffixe);
        if (bordereau) {
            b.ligne(dia, null, 1, "L1", "100", achat.categorie("CATL1-" + c.jeton()));
        }
        UUID offre = b.offre(dia, tiers("A"), c.code(suffixe + "OA"), false);
        b.ligneOffre(offre, 1, "L1", "90", "0");
        return dia;
    }

    // Modèle OMRAN (Text50) : « Honneur de vous informez… », sans « Nous avons l' » ajouté.
    @Test
    void lettre_ouvertureMotPourMot_sansNousAvons() throws Exception {
        UUID dia = dia("RLT");
        b.preselection(dia, tiers("A"), LocalDate.of(2026, 3, 20));

        String texte = texte(dia, "lettres-consultation");

        assertThat(texte).contains(compact("Honneur de vous informez que vous avez été présélectionnés"))
                .doesNotContain(compact("Nous avons l'Honneur"));
    }

    // COMPARAISON simple : ESTIMATION sans bordereau ni prix estimé → code, HT et TTC « — » (TVA blanche) ; pas de blanc.
    @Test
    void comparaison_estimationSansTotal_tiretPourCodeHtEtTtc() throws Exception {
        UUID dia = diaAvecOffre("RCS", false);

        String texte = texte(dia, "comparaison");

        assertThat(texte).contains(ESTIMATION + TIRET + TIRET + TIRET).doesNotContain(ESTIMATION + ESTIMATION);
    }

    // COMPARAISON PONDERE : la ligne ESTIMATION du tableau 1 porte « ESTIMATION » en code (modèle OMRAN).
    @Test
    void ponderee_estimation_codeEstimation() throws Exception {
        UUID dia = diaAvecOffre("RPE", true);

        String texte = texte(dia, "comparaison-ponderee");

        assertThat(texte).contains(ESTIMATION + ESTIMATION);
    }
}
