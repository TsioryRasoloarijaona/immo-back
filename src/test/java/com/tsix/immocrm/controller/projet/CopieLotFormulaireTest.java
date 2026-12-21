package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.controller.projet.AppelsProjet.Reponse;
import com.tsix.immocrm.controller.projet.LotsPariteSupport.Creation;
import com.tsix.immocrm.fixtures.CorpsJson;
import com.tsix.immocrm.fixtures.FixtureLotFiche;
import com.tsix.immocrm.fixtures.FixtureLotsParite;
import com.tsix.immocrm.fixtures.FixtureProjetConfig;
import com.tsix.immocrm.fixtures.FixtureProjetLots;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.tsix.immocrm.fixtures.CorpsJson.corps;
import static com.tsix.immocrm.fixtures.FixtureDossierVente.connecte;
import static com.tsix.immocrm.fixtures.FixtureLotsParite.ENTREPRENEURS;
import static com.tsix.immocrm.fixtures.FixturePatrimoine.guid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * FEATURE-ld5-copie-lot-formulaire.md : {@code POST /api/projet/lots/{id}/copie} accepte un corps facultatif
 * {@code CopierLotRequest} (description, categorieId, typeId, fournisseurId), validé avant toute écriture.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CopieLotFormulaireTest {

    private static final String LOT_PAR_ID = "SELECT * FROM PrjMarket WHERE PKey = ?";
    private static final String LOTS_DU_PROJET = "SELECT COUNT(*) FROM PrjMarket WHERE PrjProjectId = ?";
    private static final String DESCRIPTION = "Description";
    private static final String CATEGORIE = "StlCategoryId";
    private static final String TYPE = "PrjMarketTypeId";
    private static final String FOURNISSEUR = "CfgSupplierId";
    private static final String PROJET = "PrjProjectId";
    private static final String CHAMP_DESCRIPTION = "description";
    private static final String CHAMP_CATEGORIE = "categorieId";
    private static final String CHAMP_TYPE = "typeId";
    private static final String CHAMP_FOURNISSEUR = "fournisseurId";

    @Autowired private MockMvc mockMvc;
    @Autowired private FixtureLotsParite parite;
    @Autowired private FixtureLotFiche fiche;
    @Autowired private FixtureProjetLots lots;
    @Autowired private FixtureProjetConfig config;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager em;

    private LotFicheSupport appels;
    private String jeton;
    private UUID projet;
    private UUID lot;
    private UUID categorieSource;
    private UUID typeSource;
    private RequestPostProcessor admin;

    @BeforeEach
    void setUp() {
        appels = new LotFicheSupport(mockMvc);
        jeton = FixtureProjetLots.jeton();
        parite.genresDeLot();
        parite.statutsDepart(jeton);
        parite.sequenceMarche(ThreadLocalRandom.current().nextInt(50_000, 90_000));
        projet = parite.projet("CFP-" + jeton, parite.entiteJuridique("CFE-" + jeton));
        lot = parite.lot(projet, "CFL-" + jeton, ENTREPRENEURS, parite.statut(ENTREPRENEURS, "CFS-" + jeton));
        categorieSource = config.categorie("CFC-" + jeton, false);
        typeSource = config.typeLot("CFT-" + jeton);
        fiche.fournisseurEtType(lot, lots.fournisseur("CFF-" + jeton), typeSource);
        maj("UPDATE PrjMarket SET StlCategoryId = ? WHERE PKey = ?", categorieSource.toString(), lot.toString());
        admin = connecte(parite.administrateur("lots.cf." + jeton, projet), "Administrateur");
    }

    // (a) R2 : corps complet → description, catégorie, type et fournisseur demandés ; R4 source inchangée ; R5 même projet.
    @Test
    void a_r2_corpsComplet_copiePorteLesValeursDemandees_sourceInchangee() throws Exception {
        Map<String, Object> avant = enBase(lot);
        UUID categorie = config.categorie("CFC2-" + jeton, false);
        UUID type = config.typeLot("CFT2-" + jeton);
        UUID fournisseur = lots.fournisseur("CFF2-" + jeton);
        String description = "Lot copie CF-" + jeton;

        Creation c = copier(corps().avec(CHAMP_DESCRIPTION, description).avec(CHAMP_CATEGORIE, categorie)
                .avec(CHAMP_TYPE, type).avec(CHAMP_FOURNISSEUR, fournisseur));

        assertThat(c.statut()).as(c.reponse().corps()).isEqualTo(201);
        Map<String, Object> copie = enBase(c.id());
        Map<String, Object> apres = enBase(lot);
        SoftAssertions.assertSoftly(s -> {
            s.assertThat(copie).containsEntry(DESCRIPTION, description);
            s.assertThat(guid(copie.get(CATEGORIE))).isEqualTo(guid(categorie));
            s.assertThat(guid(copie.get(TYPE))).isEqualTo(guid(type));
            s.assertThat(guid(copie.get(FOURNISSEUR))).as("posé après le vidage hors multi").isEqualTo(guid(fournisseur));
            s.assertThat(guid(copie.get(PROJET))).as("R5").isEqualTo(guid(projet));
            s.assertThat(apres.get(DESCRIPTION)).as("R4").isEqualTo(avant.get(DESCRIPTION));
            s.assertThat(guid(apres.get(CATEGORIE))).as("R4").isEqualTo(guid(categorieSource));
            s.assertThat(guid(apres.get(TYPE))).as("R4").isEqualTo(guid(typeSource));
            s.assertThat(guid(apres.get(FOURNISSEUR))).as("R4").isEqualTo(guid(avant.get(FOURNISSEUR)));
        });
    }

    // (b) R1 : sans corps → « … (Copie) », catégorie et type de la source, fournisseur vidé (lot non multi). Non-régression.
    @Test
    void b_r1_sansCorps_comportementActuel() throws Exception {
        Creation c = appels.copier(admin, lot);

        assertThat(c.statut()).as(c.reponse().corps()).isEqualTo(201);
        verifierCopieParDefaut(c.id());
    }

    // R1 : un corps {} vaut l'absence de corps.
    @Test
    void r1_corpsVide_commeSansCorps() throws Exception {
        Creation c = copier(corps());

        assertThat(c.statut()).as(c.reponse().corps()).isEqualTo(201);
        verifierCopieParDefaut(c.id());
    }

    // R2 : les champs absents gardent le défaut de R1.
    @Test
    void r2_corpsPartiel_descriptionSeule_autresChampsParDefaut() throws Exception {
        String description = "Seule description CF-" + jeton;

        Creation c = copier(corps().avec(CHAMP_DESCRIPTION, description));

        assertThat(c.statut()).as(c.reponse().corps()).isEqualTo(201);
        Map<String, Object> copie = enBase(c.id());
        SoftAssertions.assertSoftly(s -> {
            s.assertThat(copie).containsEntry(DESCRIPTION, description);
            s.assertThat(guid(copie.get(CATEGORIE))).isEqualTo(guid(categorieSource));
            s.assertThat(guid(copie.get(TYPE))).isEqualTo(guid(typeSource));
            s.assertThat(copie.get(FOURNISSEUR)).isNull();
        });
    }

    // (c) R3 : description blanche → 400, aucun lot écrit.
    @Test
    void c_r3_descriptionBlanche_400_aucunLotEcrit() throws Exception {
        verifierRefus(corps().avec(CHAMP_DESCRIPTION, "  "));
    }

    // (d) R3 : catégorie inexistante → 400, aucun lot écrit.
    @Test
    void d_r3_categorieInexistante_400_aucunLotEcrit() throws Exception {
        verifierRefus(corps().avec(CHAMP_CATEGORIE, UUID.randomUUID()));
    }

    // (e) R3 : type inexistant → 400, aucun lot écrit.
    @Test
    void e_r3_typeInexistant_400_aucunLotEcrit() throws Exception {
        verifierRefus(corps().avec(CHAMP_TYPE, UUID.randomUUID()));
    }

    // Tableau des champs : fournisseur inexistant → 400, aucun lot écrit.
    @Test
    void r3_fournisseurInexistant_400_aucunLotEcrit() throws Exception {
        verifierRefus(corps().avec(CHAMP_FOURNISSEUR, UUID.randomUUID()));
    }

    // ------------------------------------------------------------------ outils

    private void verifierRefus(CorpsJson corps) throws Exception {
        int avant = lotsDuProjet();

        Creation c = copier(corps);

        assertThat(c.statut()).as(c.reponse().corps()).isEqualTo(400);
        assertThat(lotsDuProjet()).as("R3 : aucun PrjMarket écrit").isEqualTo(avant);
    }

    private void verifierCopieParDefaut(UUID id) {
        Map<String, Object> copie = enBase(id);
        Object descriptionSource = enBase(lot).get(DESCRIPTION);
        SoftAssertions.assertSoftly(s -> {
            s.assertThat(copie).containsEntry(DESCRIPTION, descriptionSource + " (Copie)");
            s.assertThat(guid(copie.get(CATEGORIE))).isEqualTo(guid(categorieSource));
            s.assertThat(guid(copie.get(TYPE))).isEqualTo(guid(typeSource));
            s.assertThat(copie.get(FOURNISSEUR)).isNull();
        });
    }

    private Creation copier(CorpsJson corps) throws Exception {
        MockHttpServletResponse r = mockMvc.perform(post(AppelsProjet.LOTS + "/" + lot + "/copie").with(admin)
                .contentType(MediaType.APPLICATION_JSON).content(corps.json())).andReturn().getResponse();
        return new Creation(new Reponse(r.getStatus(), r.getContentAsString(StandardCharsets.UTF_8)), r.getHeader("Location"));
    }

    private int lotsDuProjet() {
        em.flush();
        Integer n = jdbc.queryForObject(LOTS_DU_PROJET, Integer.class, projet.toString());
        return n == null ? 0 : n;
    }

    private Map<String, Object> enBase(UUID id) {
        List<Map<String, Object>> l = fiche.lignes(LOT_PAR_ID, id.toString());
        assertThat(l).hasSize(1);
        return l.get(0);
    }

    private void maj(String sql, Object... parametres) {
        em.flush();
        jdbc.update(sql, parametres);
        em.clear();
    }
}
