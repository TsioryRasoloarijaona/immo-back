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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.tsix.immocrm.fixtures.FixtureDemandesAchat.DROIT_LECTURE;
import static com.tsix.immocrm.fixtures.LectureExport.compact;
import static com.tsix.immocrm.fixtures.LectureExport.executer;
import static com.tsix.immocrm.fixtures.LectureExport.textePdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * IMP-5c, revue 2 : le « PU HT » du bordereau et de l'ESTIMATION du PONDERE est {@code BuySelectionLineView.UnitPriceHTNet}
 * = UnitPriceHT × (1 + FODECRatio) (modèle TreeLines, FEATURE-imp5c « BORDEREAU DES PRIX » et « COMPARAISON PONDERE »).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImpressionsDia5cRevue2Test {

    private static final String IMPRESSION = "/api/achat/demandes-achat/{id}/impressions/{code}.pdf";
    private static final String LIGNE = "BuySelectionLine";
    private static final String PU_NET = "110,00";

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
        c = b.cadre("IDR2");
        maj(TABLE_RAPPORTS);
        maj(TABLE_STR_REPORT);
        maj(TABLE_STR_STATUS_REPORT);
        AdmUser utilisateur = demandes.libre(c, "imp5cr2." + c.jeton(), List.of(DROIT_LECTURE, DROIT_LECTURE + ".toolPrint"));
        compte = FixtureDemandesAchat.qui(utilisateur);
    }

    private void maj(String sql) {
        em.flush();
        jdbc.update(sql);
        em.clear();
    }

    private String texte(UUID id, String etat) throws Exception {
        MockHttpServletResponse r = executer(mockMvc, get(IMPRESSION, id, etat).with(compte)).getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(200);
        return compact(textePdf(r.getContentAsByteArray()));
    }

    /** DIA d'une ligne L1 : quantité 2, PU HT 100, FODEC 10 % → PU HT net 110, Total HT 220. */
    private UUID diaAvecFodec(String suffixe) {
        UUID dia = demandes.demande(c, c.code(suffixe), c.prep());
        UUID ligne = b.ligne(dia, null, 1, "L1", "100", achat.categorie("CAT" + suffixe + "-" + c.jeton()));
        demandes.poser(LIGNE, ligne, "FODECRatio", new BigDecimal("0.1"));
        return dia;
    }

    // Modèle : PU HT = UnitPriceHTNet = 100 × 1,1 = 110 (le Total HT 220 l'inclut déjà) ; le code imprime 100.
    @Test
    void bordereau_puHtNetDeFodec_commeUnitPriceHTNet() throws Exception {
        UUID dia = diaAvecFodec("R2B");

        String texte = texte(dia, "bordereau-prix");

        assertThat(texte).contains(compact(PU_NET)).contains(compact("220,00"));
    }

    // Modèle : PU HT de l'ESTIMATION = UnitPriceHTNet (110), Total HT 220, moyenne (90 + 4 × 100 + 110) / 6 = 100.
    @Test
    void ponderee_estimationPuHtNetDeFodec_commeUnitPriceHTNet() throws Exception {
        UUID dia = diaAvecFodec("R2P");
        UUID offre = b.offre(dia, achat.fournisseur("TR2P-" + c.jeton(), "Fournisseur R2P " + c.jeton()),
                c.code("R2POA"), false);
        b.ligneOffre(offre, 1, "L1", "90", "0");

        String texte = texte(dia, "comparaison-ponderee");

        assertThat(texte).contains(compact(PU_NET + "220,00"));
    }
}
